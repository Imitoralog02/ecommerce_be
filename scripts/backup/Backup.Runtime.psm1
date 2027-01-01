Set-StrictMode -Version Latest
Import-Module (Join-Path $PSScriptRoot 'Backup.Core.psm1') -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'Postgres.psm1') -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'Backup.Readiness.psm1') -DisableNameChecking
. (Join-Path $PSScriptRoot '../postgres-tools.ps1')
$script:Repository=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
. (Join-Path $PSScriptRoot '../service-layout.ps1')
$script:Services=Get-DatabaseServiceNames

function Invoke-BackupDocker($Config,[string[]]$Arguments,[string]$Log) {
    $output=@(& $Config.dockerExecutable @Arguments 2>> $Log)
    if($LASTEXITCODE -ne 0){throw 'Docker operation failed; inspect private run log'}
    return ($output -join "`n")
}
function Get-BackupContainer($Config,[string]$Name,[string]$Log) {
    $value=Invoke-BackupDocker $Config @('inspect','--format','{{json .}}',$Name) $Log|ConvertFrom-Json -AsHashtable
    if($value.Id -notmatch '^[a-f0-9]{64}$'){throw 'Unexpected container identity'}
    return $value
}
function Copy-BackupRedisFile($Config,[string]$Container,[string]$Source,[string]$Target,[string]$Log) {
    # docker cp cannot reliably copy tmpfs files on Docker Desktop. Stream exact
    # binary bytes through exec, never through a PowerShell text pipeline.
    $start=[Diagnostics.ProcessStartInfo]::new($Config.dockerExecutable)
    $start.UseShellExecute=$false;$start.CreateNoWindow=$true
    $start.RedirectStandardOutput=$true;$start.RedirectStandardError=$true
    foreach($argument in @('exec',$Container,'cat',$Source)){$start.ArgumentList.Add($argument)}
    $process=[Diagnostics.Process]::new();$process.StartInfo=$start
    $file=[IO.File]::Open($Target,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
    try{
        $null=$process.Start()
        $errorText=$process.StandardError.ReadToEndAsync()
        $copy=$process.StandardOutput.BaseStream.CopyToAsync($file)
        if(-not $copy.Wait(60000) -or -not $process.WaitForExit(10000)){
            $process.Kill();throw 'Redis binary transfer timed out'
        }
        $errorText.GetAwaiter().GetResult()|Add-Content -LiteralPath $Log -Encoding utf8NoBOM
        if($process.ExitCode -ne 0){throw 'Redis binary transfer failed'}
    }finally{$file.Dispose();$process.Dispose()}
}
function Save-BackupResources([string]$Work,$Resources) {
    Write-BackupJson (Join-Path $Work 'resources.json') $Resources
}
function Clear-BackupResources($Root,$Config,[string]$Work,[string]$Log) {
    $resources=Read-BackupJson (Join-Path $Work 'resources.json')
    if(-not $resources){return}
    $marker=Read-BackupJson (Join-Path $Work 'run.json')
    if($marker.owner -cne $Root.owner.id -or $resources.owner -cne $Root.owner.id -or $resources.run -cne $marker.id){throw 'Resource cleanup owner mismatch'}
    foreach($db in $resources.databases){
        if($db.name -cnotmatch '^ecommerce_bkverify_[a-f0-9]{8}_(auth|catalog|customer|order|notification|inventory|payment)$'){throw 'Unsafe verification database name'}
        $actual=Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$($db.name)'"
        if($actual){
            $tag=Invoke-PostgresSql postgres "SELECT coalesce(shobj_description(oid,'pg_database'),'') FROM pg_database WHERE datname='$($db.name)'"
            if(-not $db.oid -or $actual -ne $db.oid -or $tag -cne $db.tag){throw 'Temporary database identity changed; refusing cleanup'}
            $null=Invoke-BackupDocker $Config @('compose','exec','-T','postgres','dropdb','-w','-U','ecommerce',$db.name) $Log
        }
    }
    if($resources.redis){
        $container=Get-BackupContainer $Config $resources.redis.id $Log
        if($container.Config.Labels['neora.backup.owner'] -cne $Root.owner.id -or $container.Config.Labels['neora.backup.run'] -cne $resources.run -or $container.Name -cne ('/'+$resources.redis.name)){throw 'Redis verification container identity changed'}
        $null=Invoke-BackupDocker $Config @('rm','-f','-v',$container.Id) $Log
    }
    Save-BackupResources $Work @{owner=$Root.owner.id;run=$resources.run;databases=@();redis=$null}
}
function Test-BackupRedis($Root,$Config,[string]$File,[string]$Work,[string]$Log) {
    $resources=Read-BackupJson (Join-Path $Work 'resources.json')
    $source=Get-BackupContainer $Config $Config.redisContainer $Log
    $name='neora-backup-verify-'+$Root.owner.id.Substring(0,8)+'-'+([Guid]::NewGuid().ToString('N').Substring(0,8))
    $id=Invoke-BackupDocker $Config @('create','--name',$name,'--label',('neora.backup.owner='+$Root.owner.id),'--label',('neora.backup.run='+$resources.run),
        '--network','none','--read-only','--tmpfs','/data:rw,size=64m','--mount',("type=bind,source=$File,target=/backup/redis.rdb,readonly"),
        $source.Image,'redis-server','--dir','/backup','--dbfilename','redis.rdb','--appendonly','no','--save','','--loglevel','warning') $Log
    $resources.redis=@{name=$name;id=$id.Trim()};Save-BackupResources $Work $resources
    $null=Invoke-BackupDocker $Config @('start',$id.Trim()) $Log
    $ready=$false
    for($attempt=0;$attempt -lt 30;$attempt++){
        try{if((Invoke-BackupDocker $Config @('exec',$id.Trim(),'redis-cli','ping') $Log) -eq 'PONG'){$ready=$true;break}}catch{}
        Start-Sleep -Milliseconds 200
    }
    if(-not $ready){throw 'Restored isolated Redis did not become ready'}
    $null=Invoke-BackupDocker $Config @('exec',$id.Trim(),'redis-check-rdb','/backup/redis.rdb') $Log
    # Record only aggregate counts, never dump cart contents or credentials.
    return Invoke-BackupDocker $Config @('exec',$id.Trim(),'redis-cli','--raw','INFO','keyspace') $Log
}
function New-BackupRedis($Root,$Config,[string]$Work,[string]$Log) {
    $container=Get-BackupContainer $Config $Config.redisContainer $Log
    $token=[Guid]::NewGuid().ToString('N')
    $temporary="/tmp/neora_backup_$token.rdb"
    try{
        $null=Invoke-BackupDocker $Config @('exec',$container.Id,'redis-cli','--rdb',$temporary) $Log
        $path=Join-Path $Work 'redis.rdb'
        Copy-BackupRedisFile $Config $container.Id $temporary $path $Log
        return Test-BackupRedis $Root $Config $path $Work $Log
    }finally{
        if($temporary -cnotmatch '^/tmp/neora_backup_[a-f0-9]{32}\.rdb$'){throw 'Unsafe Redis temporary file'}
        $null=Invoke-BackupDocker $Config @('exec',$container.Id,'rm','-f','--',$temporary) $Log
    }
}
function Assert-BackupDatabaseState($Expected,$Actual) {
    if(@($Expected).Count -ne @($Actual).Count){throw 'Restored database object count differs'}
    foreach($item in $Expected){
        $found=@($Actual|Where-Object {$_.kind -ceq $item.kind -and $_.name -ceq $item.name})
        if($found.Count -ne 1 -or $found[0].rows -ne $item.rows -or $found[0].digest -cne $item.digest){throw 'Restored table/sequence fingerprint differs'}
    }
}
function Test-BackupDatabases($Root,$Config,$Set,[string]$Work,[string]$Log) {
    $resources=Read-BackupJson (Join-Path $Work 'resources.json')
    $token=[Guid]::NewGuid().ToString('N').Substring(0,8)
    foreach($service in @($Set.databases.databases.Values|ForEach-Object service)){
        $name="ecommerce_bkverify_${token}_$service"
        if(Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$name'"){throw 'Verification database already exists'}
        $tag='neora-backup:'+$Root.owner.id+':'+$resources.run
        $entry=@{name=$name;oid=$null;tag=$tag};$resources.databases+=@($entry);Save-BackupResources $Work $resources
        $null=Invoke-BackupDocker $Config @('compose','exec','-T','postgres','createdb','-w','-U','ecommerce','--template=template0',$name) $Log
        $entry.oid=Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$name'"
        Save-BackupResources $Work $resources
        $null=Invoke-PostgresSql postgres "COMMENT ON DATABASE $name IS '$tag'"
        $null=& (Join-Path $PSScriptRoot '../database.ps1') -Action Restore -TargetDatabase $name -File (Join-Path $Set.path ($Set.manifest.prefix+$service+'.sql'))
        $expected=$Set.databases.databases[$Set.manifest.prefix+$service]
        Assert-BackupDatabaseState $expected.state (Read-DatabaseState $name|ConvertFrom-Json -AsHashtable)
        $schema=Read-DatabaseSchema $name $Log
        $digest=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.UTF8Encoding]::new($false).GetBytes($schema)))
        if($digest -ine $expected.schemaSha256){throw 'Restored database schema differs'}
    }
}
function New-BackupWork($Root,[string]$Id) {
    $path=Assert-BackupChild $Root.path (Join-Path $Root.path "pending/$Id")
    $null=New-Item -ItemType Directory -Path $path
    Write-BackupJson (Join-Path $path 'run.json') @{id=$Id;owner=$Root.owner.id;createdAt=[DateTime]::UtcNow.ToString('o')}
    Save-BackupResources $path @{owner=$Root.owner.id;run=$Id;databases=@();redis=$null}
    return $path
}
function Write-BackupFailure($Root,$Config,[string]$Id,[string]$Operation,[string]$Log) {
    $alert=@{at=[DateTime]::UtcNow.ToString('o');run=$Id;operation=$Operation;message='Backup operation failed; existing successful versions retained';log=$Log;resolved=$false}
    Write-BackupJson (Join-Path $Root.path 'alert.json') $alert
    Write-BackupEvent $Root 'failure' $Id $alert.message
    if($Config.windowsEventLog){
        try{[Diagnostics.EventLog]::WriteEntry('Windows PowerShell',("NEORA backup failed. Run $Id. Inspect $Log"),[Diagnostics.EventLogEntryType]::Error,48001)}
        catch{Write-BackupEvent $Root 'notification-warning' $Id 'Windows Event Log unavailable; persistent alert.json and nonzero task result remain available'}
    }
}
function Invoke-BackupOperation($Root,$Config,[ValidateSet('Run','Verify')][string]$Operation,[string]$Version,[switch]$DeferRetention) {
    $id='b'+[DateTime]::UtcNow.ToString('yyyyMMddHHmmssfff')+'-'+[Guid]::NewGuid().ToString('N').Substring(0,8)
    $work=New-BackupWork $Root $id
    $log=Join-Path $Root.path "logs/$id.log"
    $success=$false;$published=$false;$cleanupFailed=$false
    $status=Read-BackupJson (Join-Path $Root.path 'status.json')
    if(-not $status){$status=@{lastSuccess=$null;lastVerify=$null}}
    $status.lastAttempt=@{id=$id;operation=$Operation;startedAt=[DateTime]::UtcNow.ToString('o');outcome='running'}
    Write-BackupJson (Join-Path $Root.path 'status.json') $status
    Write-BackupEvent $Root 'started' $id $Operation
    try{
        # Establish Docker connectivity before accessing or changing any temp resource.
        Wait-BackupDocker $Config $log
        if($Operation -eq 'Run'){
            & (Join-Path $PSScriptRoot '../database.ps1') -Action Backup -Directory $work -PostgresPrefix $Config.prefix -CleanupFailure -FailureLog $log *>> $log
            $redisInfo=New-BackupRedis $Root $Config $work $log
            Clear-BackupResources $Root $Config $work $log
            $files=@{}
            foreach($file in Get-ChildItem -LiteralPath $work -File|Where-Object {$_.Name -eq 'database-manifest.json' -or $_.Extension -eq '.sql' -or $_.Name -eq 'redis.rdb'}){
                $files[$file.Name]=@{sha256=(Get-FileHash -LiteralPath $file.FullName).Hash;bytes=$file.Length}
            }
            $manifest=@{schema=1;id=$id;owner=$Root.owner.id;prefix=$Config.prefix;createdAt=[DateTime]::UtcNow.ToString('o');complete=$true;files=$files;redisRestored=$true;redisKeyspace=$redisInfo}
            Write-BackupJson (Join-Path $work 'manifest.json') $manifest
            # Publish on the same filesystem only after all restoration checks pass.
            $destination=Assert-BackupChild $Root.path (Join-Path $Root.path "versions/$id")
            Move-Item -LiteralPath $work -Destination $destination
            $published=$true
            $null=Assert-BackupSet $Root $id
            $status.lastSuccess=@{id=$id;completedAt=[DateTime]::UtcNow.ToString('o')}
            if(-not $DeferRetention){
                $removed=Invoke-BackupRetention $Root $Config.keepVersions
                Write-BackupEvent $Root 'retention' $id ("Removed owned versions: "+@($removed).Count)
            }
        }else{
            if(-not $Version){$versions=@(Get-BackupVersions $Root);if(-not $versions.Count){throw 'No successful backup version'};$Version=$versions[0].id}
            $set=Assert-BackupSet $Root $Version
            Test-BackupDatabases $Root $Config $set $work $log
            $null=Test-BackupRedis $Root $Config (Join-Path $set.path 'redis.rdb') $work $log
            $status.lastVerify=@{id=$Version;completedAt=[DateTime]::UtcNow.ToString('o');run=$id}
        }
        $success=$true
    }catch{
        $_.Exception.ToString()|Add-Content -LiteralPath $log -Encoding utf8NoBOM
    }finally{
        if(-not $published){
            try{
                Clear-BackupResources $Root $Config $work $log
                Remove-BackupOwnedDirectory $Root $work 'run.json'
            }catch{
                $cleanupFailed=$true;$success=$false
                $_.Exception.ToString()|Add-Content -LiteralPath $log -Encoding utf8NoBOM
            }
        }
        $status.lastAttempt.completedAt=[DateTime]::UtcNow.ToString('o')
        $status.lastAttempt.outcome=if($success){'success'}else{'failed'}
        $status.lastAttempt.cleanupPending=$cleanupFailed
        Write-BackupJson (Join-Path $Root.path 'status.json') $status
        if($success){
            $alert=Read-BackupJson (Join-Path $Root.path 'alert.json')
            # A verification success must not hide an unresolved backup failure.
            if($alert -and ($Operation -eq 'Run' -or $alert.operation -eq 'Verify')){$alert.resolved=$true;$alert.resolvedAt=[DateTime]::UtcNow.ToString('o');Write-BackupJson (Join-Path $Root.path 'alert.json') $alert}
            Write-BackupEvent $Root 'success' $id $Operation
        }else{Write-BackupFailure $Root $Config $id $Operation $log}
        # Keep bounded private run logs, separately from the 14 successful data sets.
        foreach($old in @(Get-ChildItem -LiteralPath (Join-Path $Root.path 'logs') -File -Filter 'b*.log'|Where-Object Name -cmatch '^b\d{17}-[a-f0-9]{8}\.log$'|Sort-Object Name -Descending|Select-Object -Skip 60)){
            $null=Assert-BackupChild $Root.path $old.FullName;Remove-Item -LiteralPath $old.FullName -Force
        }
    }
    if(-not $success){throw "Backup $Operation failed. Run=$id; inspect status/alert and private log: $log"}
    return @{operation=$Operation;outcome='success';run=$id;version=if($Operation -eq 'Run'){$id}else{$Version}}
}
function Test-BackupRestoration($Root,$Config,$Set,[string]$Work,[string]$Log) {
    Test-BackupDatabases $Root $Config $Set $Work $Log
    $null=Test-BackupRedis $Root $Config (Join-Path $Set.path 'redis.rdb') $Work $Log
}
Export-ModuleMember -Function Invoke-BackupOperation,Clear-BackupResources,Assert-BackupDatabaseState,New-BackupWork,Test-BackupRestoration
