Set-StrictMode -Version Latest
Import-Module (Join-Path $PSScriptRoot 'Backup.Core.psm1') -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'Backup.Runtime.psm1') -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'Backup.Transport.psm1') -DisableNameChecking

function Invoke-BackupRestic($Root,$Config,$Delivery,[string[]]$Arguments,[string]$BinaryFile,[switch]$Initializing) {
    Assert-BackupRemoteConfig $Root $Config $Delivery -Initializing:$Initializing
    $password=Get-BackupSecret $Root 'RESTIC_PASSWORD'
    if($password.Length -lt 16){throw 'Restic repository password must contain at least 16 characters'}
    $cache=Assert-BackupChild $Root.path (Join-Path $Root.path 'delivery-cache')
    $null=New-Item -ItemType Directory -Path $cache -Force
    $environment=@{RESTIC_REPOSITORY=$Delivery.offsite.repository;RESTIC_PASSWORD=$password;RESTIC_CACHE_DIR=$cache}
    if($Delivery.offsite.repository.StartsWith('s3:',[StringComparison]::Ordinal)){
        $environment.AWS_ACCESS_KEY_ID=Get-BackupSecret $Root 'AWS_ACCESS_KEY_ID'
        $environment.AWS_SECRET_ACCESS_KEY=Get-BackupSecret $Root 'AWS_SECRET_ACCESS_KEY'
        $environment.AWS_SESSION_TOKEN=Get-BackupSecret $Root 'AWS_SESSION_TOKEN' -Optional
        $environment.AWS_DEFAULT_REGION=$Delivery.offsite.region
    }
    try{
        $result=Invoke-BackupTool $Delivery.offsite.executable (@('--retry-lock','30s')+$Arguments) -Environment $environment -BinaryFile $BinaryFile -TimeoutSeconds $Delivery.offsite.timeoutSeconds
        if($result.exitCode -ne 0){throw "RESTIC_EXIT_$($result.exitCode)"}
        return $result.output
    }finally{$environment.Clear();$password=$null}
}
function Assert-BackupRepository($Root,$Config,$Delivery) {
    $metadata=Invoke-BackupRestic $Root $Config $Delivery @('cat','config')|ConvertFrom-Json -AsHashtable
    if($metadata.id -cne $Delivery.offsite.repositoryId){throw 'Offsite repository identity differs'}
}
function Initialize-BackupRepository($Root,$Config,$Delivery) {
    Assert-BackupRemoteConfig $Root $Config $Delivery -Initializing
    if($Delivery.offsite.repositoryId){throw 'Repository is already pinned; initialization refused'}
    $null=Invoke-BackupRestic $Root $Config $Delivery @('init','--json') -Initializing
    # init is explicit and refuses an existing repository. Never auto-unlock or
    # silently adopt a different repository using credentials found in the shell.
    $metadata=Invoke-BackupRestic $Root $Config $Delivery @('cat','config') -Initializing|ConvertFrom-Json -AsHashtable
    if($metadata.id -cnotmatch '^[a-f0-9]{64}$'){throw 'Unexpected repository identity'}
    $Delivery.offsite.repositoryId=$metadata.id
    Write-BackupJson (Join-Path $Root.path 'delivery.json') $Delivery
    return @{repositoryId=$metadata.id;initialized=$true;enabled=$Delivery.offsite.enabled}
}
function Get-BackupRemoteSnapshots($Root,$Config,$Delivery,[switch]$VerifiedOnly) {
    $tag='neora-owner:'+$Delivery.offsite.sourceOwner
    if($VerifiedOnly){$tag+=',neora-verified'}
    $raw=Invoke-BackupRestic $Root $Config $Delivery @('snapshots','--json','--tag',$tag)
    $snapshots=@($raw|ConvertFrom-Json -AsHashtable)
    $result=@()
    foreach($snapshot in $snapshots){
        if(-not $snapshot){continue}
        if($snapshot.id -cnotmatch '^[a-f0-9]{64}$' -or $snapshot.hostname -cne ('neora-'+$Delivery.offsite.sourceOwner) -or $snapshot.tags -cnotcontains ('neora-owner:'+$Delivery.offsite.sourceOwner)){throw 'Remote snapshot ownership differs'}
        $versions=@($snapshot.tags|Where-Object {$_ -cmatch '^neora-version:b\d{17}-[a-f0-9]{8}$'})
        if($versions.Count -ne 1){throw 'Remote snapshot has ambiguous version tags'}
        $snapshot.version=$versions[0].Substring(14)
        $result+=,$snapshot
    }
    return @($result|Sort-Object time -Descending)
}
function Receive-BackupRemoteSet($Root,$Config,$Delivery,$Snapshot,[string]$Work) {
    $entries=@()
    $lines=Invoke-BackupRestic $Root $Config $Delivery @('ls','--json',$Snapshot.id)
    foreach($line in $lines -split "`n"){
        if(-not $line.Trim()){continue}
        $item=$line|ConvertFrom-Json -AsHashtable
        if(-not $item.ContainsKey('type')){continue}
        if($item.type -eq 'dir'){continue}
        if($item.type -cne 'file' -or $item.path -match '(^|[\\/])\.\.([\\/]|$)'){throw 'Unexpected remote snapshot entry'}
        $entries+=,$item
    }
    if($entries.Count -ne 8 -or ($entries|Measure-Object -Property size -Sum).Sum -gt $Delivery.offsite.maxDownloadBytes){throw 'Unexpected remote backup member count or size'}
    $download=Assert-BackupChild $Work (Join-Path $Work 'download')
    $null=New-Item -ItemType Directory -Path $download
    $manifestEntry=@($entries|Where-Object name -ceq 'manifest.json')
    if($manifestEntry.Count -ne 1 -or $manifestEntry[0].size -gt 1MB){throw 'Remote manifest missing or oversized'}
    $null=Invoke-BackupRestic $Root $Config $Delivery @('dump',$Snapshot.id,$manifestEntry[0].path) -BinaryFile (Join-Path $download 'manifest.json')
    $manifest=Read-BackupJson (Join-Path $download 'manifest.json')
    if($manifest.owner -cne $Delivery.offsite.sourceOwner -or $manifest.id -cne $Snapshot.version -or $manifest.prefix -cne $Config.prefix){throw 'Remote backup manifest identity differs'}
    $expected=@('database-manifest.json','redis.rdb')+@('auth','catalog','customer','order','notification'|ForEach-Object {$Config.prefix+$_+'.sql'})
    $parent=($manifestEntry[0].path.Replace('\','/') -replace '/[^/]+$','')
    foreach($name in $expected){
        $entry=@($entries|Where-Object name -ceq $name)
        if($entry.Count -ne 1 -or ($entry[0].path.Replace('\','/') -replace '/[^/]+$','') -cne $parent -or $entry[0].size -lt 0){throw 'Remote backup member path differs'}
        $target=Assert-BackupChild $download (Join-Path $download $name)
        $null=Invoke-BackupRestic $Root $Config $Delivery @('dump',$Snapshot.id,$entry[0].path) -BinaryFile $target
    }
    return Assert-BackupSnapshot $Root $download $Snapshot.version $Delivery.offsite.sourceOwner
}
function Invoke-BackupOffsite($Root,$Config,$Delivery,[ValidateSet('Publish','VerifyRemote')][string]$Operation,[string]$Version) {
    if(-not $Delivery -or -not $Delivery.offsite.enabled){throw 'Offsite is disabled; configure the real repository first'}
    if($Operation -eq 'Publish' -and $Delivery.offsite.sourceOwner -cne $Root.owner.id){throw 'Recovery-only owner cannot publish into another backup owner namespace'}
    $id='b'+[DateTime]::UtcNow.ToString('yyyyMMddHHmmssfff')+'-'+[Guid]::NewGuid().ToString('N').Substring(0,8)
    $work=New-BackupWork $Root $id;$log=Join-Path $Root.path "logs/$id.log"
    $statePath=Join-Path $Root.path 'offsite.json'
    $state=Read-BackupJson $statePath
    if(-not $state){$state=@{schema=1;owner=$Root.owner.id;lastSuccess=$null;lastVerify=$null}}
    if($state.owner -cne $Root.owner.id){throw 'Offsite state ownership differs'}
    $state.lastAttempt=@{run=$id;operation=$Operation;startedAt=[DateTime]::UtcNow.ToString('o');outcome='running'}
    Write-BackupJson $statePath $state
    $success=$false;$cleanupFailed=$false;$snapshot=$null
    try{
        Assert-BackupRepository $Root $Config $Delivery
        $snapshots=@(Get-BackupRemoteSnapshots $Root $Config $Delivery)
        if($Operation -eq 'Publish'){
            if(-not $Version){$local=Read-BackupJson (Join-Path $Root.path 'status.json');$Version=$local.lastSuccess.id}
            $set=Assert-BackupSet $Root $Version
            $snapshot=@($snapshots|Where-Object version -ceq $Version|Select-Object -First 1)
            if($snapshot.Count){$snapshot=$snapshot[0]}else{
                $stage=Assert-BackupChild $work (Join-Path $work 'stage');$null=New-Item -ItemType Directory -Path $stage
                foreach($name in @('manifest.json')+@($set.manifest.files.Keys)){
                    Copy-Item -LiteralPath (Assert-BackupChild $set.path (Join-Path $set.path $name)) -Destination (Join-Path $stage $name)
                }
                $null=Invoke-BackupRestic $Root $Config $Delivery @('backup',$stage,'--json','--quiet','--host',('neora-'+$Root.owner.id),'--tag',('neora-owner:'+$Root.owner.id),'--tag',('neora-version:'+$Version))
                $snapshot=@(Get-BackupRemoteSnapshots $Root $Config $Delivery|Where-Object version -ceq $Version|Select-Object -First 1)
                if($snapshot.Count -ne 1){throw 'Uploaded snapshot not found'};$snapshot=$snapshot[0]
            }
        }else{
            $snapshots=@($snapshots|Where-Object {$_.tags -ccontains 'neora-verified'})
            if($Version){$snapshots=@($snapshots|Where-Object {$_.version -ceq $Version -or $_.id -ceq $Version})}
            if(-not $snapshots.Count){throw 'No verified owned remote snapshot found'};$snapshot=$snapshots[0];$Version=$snapshot.version
        }
        $downloaded=Receive-BackupRemoteSet $Root $Config $Delivery $snapshot $work
        if($Operation -eq 'Publish'){
            if((Get-FileHash (Join-Path $set.path 'manifest.json')).Hash -cne (Get-FileHash (Join-Path $downloaded.path 'manifest.json')).Hash){throw 'Remote/local manifests differ'}
        }
        Test-BackupRestoration $Root $Config $downloaded $work $log
        Clear-BackupResources $Root $Config $work $log
        if($snapshot.tags -cnotcontains 'neora-verified'){
            # Restic changes snapshot IDs when tags change. Resolve the new exact
            # owner/version identity after marking the fully restored payload.
            $null=Invoke-BackupRestic $Root $Config $Delivery @('tag','--add','neora-verified',$snapshot.id)
            $snapshot=@(Get-BackupRemoteSnapshots $Root $Config $Delivery -VerifiedOnly|Where-Object version -ceq $Version|Select-Object -First 1)
            if($snapshot.Count -ne 1){throw 'Verified snapshot tag was not published'};$snapshot=$snapshot[0]
        }
        $verified=@{version=$Version;snapshot=$snapshot.id;completedAt=[DateTime]::UtcNow.ToString('o');repositoryId=$Delivery.offsite.repositoryId;fiveDatabasesRestored=$true;redisRestored=$true}
        $state.lastVerify=$verified
        if($Operation -eq 'Publish'){$state.lastSuccess=$verified}
        $success=$true
    }catch{
        $state.lastAttempt.code='OFFSITE_OPERATION_FAILED'
        Write-BackupEvent $Root 'offsite-failed' $id $Operation
    }finally{
        try{Clear-BackupResources $Root $Config $work $log;Remove-BackupOwnedDirectory $Root $work 'run.json'}catch{$cleanupFailed=$true;$success=$false}
        $state.lastAttempt.outcome=if($success){'success'}else{'failed'}
        $state.lastAttempt.completedAt=[DateTime]::UtcNow.ToString('o');$state.lastAttempt.cleanupPending=$cleanupFailed
        Write-BackupJson $statePath $state
    }
    if(-not $success){throw 'Offsite transfer/restore verification failed; local backup and last verified remote version retained'}
    if($Operation -eq 'Publish'){
        # Only delete individually revalidated snapshots carrying our owner tag.
        # Never run a policy against all hosts, auto-unlock, or prune on failure.
        try{
            $owned=@(Get-BackupRemoteSnapshots $Root $Config $Delivery -VerifiedOnly)
            $remove=@($owned|Select-Object -Skip $Delivery.offsite.keepVersions)
            foreach($old in $remove){
                $current=@(Get-BackupRemoteSnapshots $Root $Config $Delivery -VerifiedOnly|Where-Object id -ceq $old.id)
                if($current.Count -ne 1){throw 'Remote retention snapshot identity changed'}
            }
            if($remove.Count){
                $null=Invoke-BackupRestic $Root $Config $Delivery (@('forget')+@($remove|ForEach-Object {$_.id}))
                $null=Invoke-BackupRestic $Root $Config $Delivery @('prune')
                $null=Invoke-BackupRestic $Root $Config $Delivery @('check')
            }
        }catch{
            $state.lastAttempt.outcome='failed';$state.lastAttempt.code='OFFSITE_RETENTION_FAILED';Write-BackupJson $statePath $state
            throw 'Offsite retention failed; verified backup remains available and local retention was deferred'
        }
    }
    Write-BackupEvent $Root 'offsite-verified' $id $Operation
    return @{operation=$Operation;outcome='success';version=$Version;snapshot=$snapshot.id;fiveDatabasesRestored=$true;redisRestored=$true}
}
Export-ModuleMember -Function Initialize-BackupRepository,Invoke-BackupOffsite,Get-BackupRemoteSnapshots
