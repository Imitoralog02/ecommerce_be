Set-StrictMode -Version Latest
Import-Module (Join-Path $PSScriptRoot 'Backup.Core.psm1') -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'Backup.Transport.psm1') -DisableNameChecking

function Add-BackupNotice($Root,$State,$Delivery,[string]$Code) {
    if(@($State.queue|Where-Object {-not $_.sentAt -and $_.code -ceq $Code}).Count){return}
    if(@($State.queue|Where-Object {-not $_.sentAt}).Count -ge 100){throw 'Notification queue is full; inspect unsent alerts'}
    $target=$Delivery.email.host+'|'+$Delivery.email.from+'|'+$Delivery.email.to
    $targetHash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($target)))
    $State.queue+=@{id=[Guid]::NewGuid().ToString('N');code=$Code;owner=$Root.owner.id.Substring(0,12);at=[DateTime]::UtcNow.ToString('o');targetHash=$targetHash;sentAt=$null;attempts=0;nextAttemptAt=$null;lastCode=$null}
}
function Set-BackupIncident($Root,$State,$Delivery,[string]$Name,[bool]$Active,[string]$Failure,[string]$Recovery) {
    $now=[DateTime]::UtcNow
    if(-not $State.incidents.ContainsKey($Name)){$State.incidents[$Name]=@{active=$false;lastQueuedAt=$null}}
    $incident=$State.incidents[$Name]
    if($Active){
        $repeat=$incident.lastQueuedAt -and ($now-([DateTime]$incident.lastQueuedAt).ToUniversalTime()).TotalHours -ge $Delivery.monitor.repeatAfterHours
        if(-not $incident.active -or $repeat){Add-BackupNotice $Root $State $Delivery $Failure;$incident.lastQueuedAt=$now.ToString('o')}
    }elseif($incident.active){Add-BackupNotice $Root $State $Delivery $Recovery;$incident.lastQueuedAt=$now.ToString('o')}
    $incident.active=$Active
}
function Invoke-BackupNotifications($Root,$Config,$Delivery,[switch]$TestNotice,[switch]$Force) {
    if(-not $Delivery -or -not $Delivery.email.enabled){
        if($TestNotice){throw 'Configure a real SMTP recipient before testing email'}
        return @{enabled=$false;accepted=0;pending=0;needsConfiguration=$true}
    }
    $lockPath=Assert-BackupChild $Root.path (Join-Path $Root.path 'notification.lock')
    try{$lock=[IO.File]::Open($lockPath,[IO.FileMode]::OpenOrCreate,[IO.FileAccess]::ReadWrite,[IO.FileShare]::None)}catch{throw 'Notification worker is busy; retry later'}
    try{
        $path=Assert-BackupChild $Root.path (Join-Path $Root.path 'notifications.json')
        $state=Read-BackupJson $path
        if(-not $state){$state=@{schema=1;owner=$Root.owner.id;incidents=@{};queue=@()}}
        if($state.schema -ne 1 -or $state.owner -cne $Root.owner.id){throw 'Notification state ownership differs'}
        $local=Read-BackupJson (Join-Path $Root.path 'status.json')
        $alert=Read-BackupJson (Join-Path $Root.path 'alert.json')
        $remote=Read-BackupJson (Join-Path $Root.path 'offsite.json')
        $localFailed=[bool]($alert -and -not $alert.resolved)
        $localOverdue=[bool](-not $local -or -not $local.lastSuccess -or ([DateTime]::UtcNow-([DateTime]$local.lastSuccess.completedAt).ToUniversalTime()).TotalHours -gt $Delivery.monitor.localMaxAgeHours)
        Set-BackupIncident $Root $state $Delivery 'local-failure' $localFailed 'LOCAL_BACKUP_FAILED' 'LOCAL_BACKUP_RECOVERED'
        Set-BackupIncident $Root $state $Delivery 'local-overdue' $localOverdue 'BACKUP_OVERDUE' 'BACKUP_FRESH_AGAIN'
        if($Delivery.offsite.enabled){
            $remoteFailed=[bool]($remote -and $remote.lastAttempt -and $remote.lastAttempt.outcome -ceq 'failed')
            $remoteOverdue=[bool](-not $remote -or -not $remote.lastSuccess -or ([DateTime]::UtcNow-([DateTime]$remote.lastSuccess.completedAt).ToUniversalTime()).TotalHours -gt $Delivery.monitor.remoteMaxAgeHours)
            Set-BackupIncident $Root $state $Delivery 'offsite-failure' $remoteFailed 'OFFSITE_BACKUP_FAILED' 'OFFSITE_BACKUP_RECOVERED'
            Set-BackupIncident $Root $state $Delivery 'offsite-overdue' $remoteOverdue 'OFFSITE_OVERDUE' 'OFFSITE_FRESH_AGAIN'
        }
        if($TestNotice){Add-BackupNotice $Root $state $Delivery 'TEST_ALERT'}
        Write-BackupJson $path $state
        $accepted=0;$failed=0
        foreach($notice in @($state.queue|Where-Object {-not $_.sentAt}|Select-Object -First 10)){
            if(-not $Force -and $notice.nextAttemptAt -and [DateTime]::UtcNow -lt ([DateTime]$notice.nextAttemptAt).ToUniversalTime()){continue}
            $notice.attempts++
            try{
                $target=$Delivery.email.host+'|'+$Delivery.email.from+'|'+$Delivery.email.to
                $hash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($target)))
                if($hash -cne $notice.targetHash){throw 'SMTP_RECIPIENT_CHANGED'}
                if(-not [IO.Path]::IsPathFullyQualified($Delivery.nodeExecutable) -or -not (Test-Path -LiteralPath $Delivery.nodeExecutable)){throw 'SMTP_NODE_NOT_INSTALLED'}
                $smtp=$Delivery.email.Clone()
                $smtp.password=if($smtp.user){Get-BackupSecret $Root 'SMTP_PASSWORD'}else{''}
                $payload=@{config=$smtp;notice=@{id=$notice.id;code=$notice.code;owner=$notice.owner;at=$notice.at};testMode=[bool]$Config.testMode}|ConvertTo-Json -Depth 8 -Compress
                $worker=Join-Path $PSScriptRoot '../backup-delivery/send.mjs'
                $result=Invoke-BackupTool $Delivery.nodeExecutable @($worker) -InputJson $payload -TimeoutSeconds 45
                $answer=$result.output|ConvertFrom-Json -AsHashtable
                if($result.exitCode -ne 0 -or -not $answer.accepted){
                    if($answer.ContainsKey('code') -and $answer.code -cmatch '^SMTP_[A-Z_]+$'){throw $answer.code}
                    throw 'SMTP_SEND_FAILED'
                }
                $notice.sentAt=[DateTime]::UtcNow.ToString('o');$notice.lastCode=$null;$notice.nextAttemptAt=$null;$accepted++
                Write-BackupEvent $Root 'email-accepted' $notice.id $notice.code
            }catch{
                $notice.lastCode=if($_.Exception.Message -cmatch '^SMTP_[A-Z_]+$'){$_.Exception.Message}else{'SMTP_TOOL_FAILED'}
                $delay=[Math]::Min(900,60*[Math]::Pow(2,[Math]::Min(4,$notice.attempts-1)))
                $notice.nextAttemptAt=[DateTime]::UtcNow.AddSeconds($delay).ToString('o');$failed++
                Write-BackupEvent $Root 'email-pending' $notice.id $notice.lastCode
            }finally{$smtp=$null;$payload=$null;Write-BackupJson $path $state}
        }
        $unsent=@($state.queue|Where-Object {-not $_.sentAt})
        $history=@($state.queue|Where-Object {$_.sentAt}|Sort-Object sentAt -Descending|Select-Object -First 100)
        $state.queue=@($unsent)+@($history);Write-BackupJson $path $state
        return @{enabled=$true;accepted=$accepted;pending=$unsent.Count;failed=$failed;acceptedMeans='SMTP accepted the intended recipient, not inbox delivery confirmation'}
    }finally{$lock.Dispose()}
}
Export-ModuleMember -Function Invoke-BackupNotifications
