#requires -Version 7.2
[CmdletBinding()]
param(
    [ValidateSet('Initialize','Run','Verify','Status','Prune','Cleanup','InstallSchedule','RemoveSchedule','ConfigureDelivery','SetSecret','InitializeRemote','Publish','VerifyRemote','Check','TestAlert','InstallMonitor','RemoveMonitor')][string]$Action='Status',
    [string]$BackupRoot=(Join-Path (Split-Path $PSScriptRoot -Parent) '.local-db-backups/automatic'),
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*_$')][string]$PostgresPrefix='ecommerce_',
    [ValidateRange(2,365)][int]$KeepVersions=14,
    [ValidatePattern('^(?:[01]\d|2[0-3]):[0-5]\d$')][string]$DailyAt='02:00',
    [string]$RedisContainer='ecommerce-redis',
    [string]$Version,
    [string]$SecretName,
    [switch]$TestMode,
    [switch]$IfDue,
    [switch]$Json
)
$ErrorActionPreference='Stop'
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Core.psm1') -Force -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Runtime.psm1') -Force -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Transport.psm1') -Force -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Notifications.psm1') -Force -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Offsite.psm1') -Force -DisableNameChecking
$repository=Split-Path $PSScriptRoot -Parent
$lock=$null;$root=$null;$config=$null;$delivery=$null;$oldContext=$env:DOCKER_CONTEXT;$oldPath=$env:PATH
Push-Location $repository
try{
    $root=Open-BackupRoot ([IO.Path]::GetFullPath($BackupRoot)) -Initialize:($Action -eq 'Initialize')
    $configPath=Join-Path $root.path 'config.json'
    if($Action -eq 'Initialize'){
        $lock=Enter-BackupLock $root.path
        if(Test-Path -LiteralPath $configPath){throw 'Configuration already exists; edit config.json deliberately, then reinstall schedule if changing its time'}
        $docker=(Get-Command docker.exe -CommandType Application|Select-Object -First 1).Source
        $context=(& $docker context show).Trim();if($LASTEXITCODE -ne 0){throw 'Cannot select Docker context'}
        $config=@{schema=1;prefix=$PostgresPrefix;keepVersions=$KeepVersions;dailyAt=$DailyAt;redisContainer=$RedisContainer;dockerExecutable=$docker;dockerContext=$context;dockerReadyTimeoutSeconds=300;testMode=[bool]$TestMode;windowsEventLog=(-not $TestMode)}
        Assert-BackupConfig $config
        Write-BackupJson $configPath $config
        $result=@{message='Backup root initialized';root=$root.path;dailyAt=$DailyAt;keepVersions=$KeepVersions}
    }else{
        $config=Read-BackupJson $configPath
        if(-not $config){throw 'Backup configuration missing; run Initialize first'}
        Assert-BackupConfig $config
        $delivery=Get-BackupDeliveryConfig $root
        if($config.dockerContext -notmatch '^[A-Za-z0-9_.-]+$'){throw 'Invalid pinned Docker context'}
        $env:DOCKER_CONTEXT=$config.dockerContext
        $env:PATH=(Split-Path $config.dockerExecutable -Parent)+[IO.Path]::PathSeparator+$env:PATH
        if($Action -eq 'Status'){
            $status=Read-BackupJson (Join-Path $root.path 'status.json')
            $ageHours=if($status -and $status.lastSuccess){[Math]::Round(([DateTime]::UtcNow-([DateTime]$status.lastSuccess.completedAt).ToUniversalTime()).TotalHours,2)}else{$null}
            $schedule=Read-BackupJson (Join-Path $root.path 'schedule.json')
            $taskInfo=$null
            if($schedule){
                $task=Get-ScheduledTask -TaskName $schedule.name -ErrorAction SilentlyContinue
                if($task -and $task.Description -ceq $schedule.description){
                    $info=Get-ScheduledTaskInfo -TaskName $schedule.name
                    $taskInfo=@{name=$schedule.name;state=[string]$task.State;nextRun=$info.NextRunTime;lastRun=$info.LastRunTime;lastResult=$info.LastTaskResult}
                }
            }
            $notices=Read-BackupJson (Join-Path $root.path 'notifications.json')
            $deliveryStatus=@{configured=[bool]$delivery;offsiteEnabled=[bool]($delivery -and $delivery.offsite.enabled);emailEnabled=[bool]($delivery -and $delivery.email.enabled);offsite=(Read-BackupJson (Join-Path $root.path 'offsite.json'));pendingEmails=if($notices){@($notices.queue|Where-Object {-not $_.sentAt}).Count}else{0}}
            $result=@{root=$root.path;dailyAt=$config.dailyAt;keepVersions=$config.keepVersions;versions=@(Get-BackupVersions $root|ForEach-Object {$_.id});status=$status;alert=(Read-BackupJson (Join-Path $root.path 'alert.json'));ageHours=$ageHours;overdue=($null -eq $ageHours -or $ageHours -gt 36);schedule=$taskInfo;delivery=$deliveryStatus}
        }else{
            # A separate notification lock lets the watchdog report overdue or
            # failed work even while a backup holds the main operation lock.
            if($Action -notin @('Check','TestAlert')){$lock=Enter-BackupLock $root.path}
            if($Action -in @('Run','Verify')){
                if(@(Get-ChildItem -LiteralPath (Join-Path $root.path 'pending') -Directory).Count){throw 'Interrupted operation pending; run Cleanup and inspect status before retrying'}
                $due=$true
                if($Action -eq 'Run' -and $IfDue){
                    $boundary=[DateTime]::Today.Add([TimeSpan]::Parse($config.dailyAt))
                    if($boundary -gt [DateTime]::Now){$boundary=$boundary.AddDays(-1)}
                    $previous=Read-BackupJson (Join-Path $root.path 'status.json')
                    if($previous -and $previous.lastSuccess -and ([DateTime]$previous.lastSuccess.completedAt).ToLocalTime() -ge $boundary){$due=$false}
                }
                $remoteEnabled=[bool]($delivery -and $delivery.offsite.enabled)
                $result=if($due){Invoke-BackupOperation $root $config $Action $Version -DeferRetention:($Action -eq 'Run' -and $remoteEnabled)}else{@{operation='Run';outcome='not-due';message='A successful backup already covers this daily interval'}}
                if($Action -eq 'Run' -and $remoteEnabled){
                    $latest=Read-BackupJson (Join-Path $root.path 'status.json')
                    $remote=Read-BackupJson (Join-Path $root.path 'offsite.json')
                    if(-not $remote -or -not $remote.lastSuccess -or $remote.lastSuccess.version -cne $latest.lastSuccess.id -or $remote.lastAttempt.outcome -ceq 'failed'){
                        $result.offsite=Invoke-BackupOffsite $root $config $delivery 'Publish' $latest.lastSuccess.id
                    }else{$result.offsite=@{outcome='already-verified';version=$remote.lastSuccess.version}}
                    $result.localVersionsRemoved=Invoke-BackupRetention $root $config.keepVersions
                }
                $result.notifications=Invoke-BackupNotifications $root $config $delivery
                if($result.notifications.pending -gt 0){throw 'Email notification pending; retry will keep the local/remote backups and retry the queue'}
            }elseif($Action -eq 'ConfigureDelivery'){
                $result=Initialize-BackupDelivery $root
            }elseif($Action -eq 'SetSecret'){
                $secret=Read-Host "Enter $SecretName (stored with Windows current-user DPAPI)" -AsSecureString
                try{$result=Set-BackupSecret $root $SecretName $secret}finally{$secret.Dispose()}
            }elseif($Action -eq 'InitializeRemote'){
                if(-not $delivery){throw 'Run ConfigureDelivery and configure the repository first'}
                $result=Initialize-BackupRepository $root $config $delivery
            }elseif($Action -in @('Publish','VerifyRemote')){
                $result=Invoke-BackupOffsite $root $config $delivery $Action $Version
                $result.notifications=Invoke-BackupNotifications $root $config $delivery
                if($result.notifications.pending -gt 0){throw 'Email notification pending; inspect delivery status'}
            }elseif($Action -in @('Check','TestAlert')){
                $result=Invoke-BackupNotifications $root $config $delivery -TestNotice:($Action -eq 'TestAlert') -Force:($Action -eq 'TestAlert')
                if($result.pending -gt 0){throw 'Email notification pending; inspect notifications.json and retry'}
            }elseif($Action -eq 'Prune'){
                $result=@{removed=(Invoke-BackupRetention $root $config.keepVersions)}
            }elseif($Action -eq 'Cleanup'){
                foreach($pending in Get-ChildItem -LiteralPath (Join-Path $root.path 'pending') -Directory){
                    $null=Assert-BackupChild $root.path $pending.FullName
                    Clear-BackupResources $root $config $pending.FullName (Join-Path $root.path 'logs/cleanup.log')
                    Remove-BackupOwnedDirectory $root $pending.FullName 'run.json'
                }
                $result=@{message='Owned temporary resources cleaned'}
            }elseif($Action -in @('InstallMonitor','RemoveMonitor')){
                if($Action -eq 'InstallMonitor' -and (-not $delivery -or -not $delivery.email.enabled)){throw 'Configure and enable SMTP before installing a monitor'}
                $name='NEORA-BackupMonitor-'+$root.owner.id.Substring(0,12)
                $description='NEORA_BACKUP_MONITOR_OWNER='+$root.owner.id+';ROOT='+$root.path
                $pwsh=(Get-Process -Id $PID).Path
                $arguments='-NoProfile -NonInteractive -WindowStyle Hidden -File "'+(Join-Path $PSScriptRoot 'backup.ps1')+'" -Action Check -BackupRoot "'+$root.path+'"'
                $existing=Get-ScheduledTask -TaskName $name -ErrorAction SilentlyContinue
                if($existing -and ($existing.Description -cne $description -or @($existing.Actions).Count -ne 1 -or $existing.Actions[0].Execute -ine $pwsh -or $existing.Actions[0].Arguments -cne $arguments)){throw 'Monitor schedule ownership/action differs'}
                if($Action -eq 'RemoveMonitor'){
                    if($existing){Unregister-ScheduledTask -TaskName $name -Confirm:$false}
                    $file=Join-Path $root.path 'monitor.json';if(Test-Path -LiteralPath $file){Remove-Item -LiteralPath $file -Force}
                    $result=@{removed=$name}
                }else{
                    $monitorAction=New-ScheduledTaskAction -Execute $pwsh -Argument $arguments -WorkingDirectory $repository
                    $trigger=New-ScheduledTaskTrigger -Once -At ([DateTime]::Now.AddMinutes(5)) -RepetitionInterval (New-TimeSpan -Minutes 30)
                    $principal=New-ScheduledTaskPrincipal -UserId ([Security.Principal.WindowsIdentity]::GetCurrent().Name) -LogonType Interactive -RunLevel Limited
                    $settings=New-ScheduledTaskSettingsSet -StartWhenAvailable -MultipleInstances IgnoreNew -ExecutionTimeLimit (New-TimeSpan -Minutes 5) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
                    $null=Register-ScheduledTask -TaskName $name -Action $monitorAction -Trigger $trigger -Principal $principal -Settings $settings -Description $description -Force
                    Write-BackupJson (Join-Path $root.path 'monitor.json') @{name=$name;description=$description;intervalMinutes=30}
                    $result=@{installed=$name;intervalMinutes=30;dockerRequired=$false}
                }
            }else{
                $name='NEORA-Backup-'+$root.owner.id.Substring(0,12)
                $description='NEORA_BACKUP_OWNER='+$root.owner.id+';ROOT='+$root.path
                $existing=Get-ScheduledTask -TaskName $name -ErrorAction SilentlyContinue
                $currentPowerShell=(Get-Process -Id $PID).Path
                $installedPowerShell=Join-Path $env:ProgramFiles 'PowerShell/7/pwsh.exe'
                $pwsh=if(Test-Path -LiteralPath $installedPowerShell -PathType Leaf){$installedPowerShell}else{$currentPowerShell}
                $arguments='-NoProfile -NonInteractive -WindowStyle Hidden -File "'+(Join-Path $PSScriptRoot 'backup.ps1')+'" -Action Run -IfDue -BackupRoot "'+$root.path+'"'
                $record=Read-BackupJson (Join-Path $root.path 'schedule.json')
                $allowedPowerShell=@($pwsh,$currentPowerShell)
                if($record -and $record.ContainsKey('executable') -and $record.name -ceq $name -and $record.description -ceq $description){$allowedPowerShell+=$record.executable}
                if($existing -and ($existing.Description -cne $description -or @($existing.Actions).Count -ne 1 -or $existing.Actions[0].Execute -notin $allowedPowerShell -or $existing.Actions[0].Arguments -cne $arguments -or $existing.Actions[0].WorkingDirectory -ine $repository)){throw 'Scheduled task ownership/action differs; refusing modification'}
                if($Action -eq 'RemoveSchedule'){
                    if($existing){Unregister-ScheduledTask -TaskName $name -Confirm:$false}
                    if(Test-Path -LiteralPath (Join-Path $root.path 'schedule.json')){Remove-Item -LiteralPath (Join-Path $root.path 'schedule.json') -Force}
                    $result=@{message='Owned schedule removed';name=$name}
                }else{
                    $taskAction=New-ScheduledTaskAction -Execute $pwsh -Argument $arguments -WorkingDirectory $repository
                    $trigger=New-ScheduledTaskTrigger -Daily -At ([DateTime]::Today.Add([TimeSpan]::Parse($config.dailyAt)))
                    $logon=New-ScheduledTaskTrigger -AtLogOn -User ([Security.Principal.WindowsIdentity]::GetCurrent().Name)
                    $logon.Delay='PT5M'
                    $principal=New-ScheduledTaskPrincipal -UserId ([Security.Principal.WindowsIdentity]::GetCurrent().Name) -LogonType Interactive -RunLevel Limited
                    $settings=New-ScheduledTaskSettingsSet -StartWhenAvailable -MultipleInstances IgnoreNew -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 15) -ExecutionTimeLimit (New-TimeSpan -Hours 2) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
                    $null=Register-ScheduledTask -TaskName $name -Action $taskAction -Trigger @($trigger,$logon) -Principal $principal -Settings $settings -Description $description -Force
                    $schedule=@{name=$name;description=$description;dailyAt=$config.dailyAt;user=$principal.UserId;executable=$pwsh;registeredAt=[DateTime]::UtcNow.ToString('o')}
                    Write-BackupJson (Join-Path $root.path 'schedule.json') $schedule
                    $result=@{message='Daily schedule installed; runs in current logged-in Windows user with Docker Desktop';schedule=$schedule}
                }
            }
        }
    }
    if($Json){$result|ConvertTo-Json -Depth 20}else{$result|ConvertTo-Json -Depth 20}
}catch{
    if($root -and $config -and $delivery -and $Action -in @('Run','Verify','Publish','VerifyRemote')){
        try{$null=Invoke-BackupNotifications $root $config $delivery}catch{[Console]::Error.WriteLine('Email delivery is pending; inspect backup delivery status')}
    }
    [Console]::Error.WriteLine($_.Exception.Message)
    exit 1
}finally{
    if($lock){$lock.Dispose()}
    $env:DOCKER_CONTEXT=$oldContext;$env:PATH=$oldPath
    Pop-Location
}
exit 0
