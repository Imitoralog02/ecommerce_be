#requires -Version 7.2
[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$repository=Split-Path $PSScriptRoot -Parent
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Core.psm1') -Force -DisableNameChecking
. (Join-Path $PSScriptRoot 'postgres-tools.ps1')
$token=[Guid]::NewGuid().ToString('N')
$testDirectory=Join-Path $repository ".local-runtime/backup-tests/$token"
$null=New-Item -ItemType Directory -Path $testDirectory
Write-BackupJson (Join-Path $testDirectory 'test-owner.json') @{token=$token;repository=$repository}
$pwsh=(Get-Process -Id $PID).Path
$cli=Join-Path $PSScriptRoot 'backup.ps1'
$rootPath=Join-Path $testDirectory 'backup root with spaces'
$prefix='ecommerce_bktest_'+$token.Substring(0,8)+'_'
$databases=@();$redis=$null;$fixtureRoot=$null;$passed=0;$cleanupComplete=$false;$suiteCompleted=$false
function Check([bool]$Condition,[string]$Message){if(-not $Condition){throw $Message}}
function Pass([string]$Name){$script:passed++;Write-Output "PASS $Name"}
function Reject([scriptblock]$Body){$rejected=$false;try{& $Body|Out-Null}catch{$rejected=$true};Check $rejected 'Expected refusal'}
function Client([string]$Action,[string[]]$Extra=@(),[switch]$Failure){
    $output=& $pwsh -NoProfile -File $cli -Action $Action -BackupRoot $rootPath -Json @Extra 2> (Join-Path $testDirectory 'client-error.log')
    if($Failure){Check ($LASTEXITCODE -ne 0) 'Expected nonzero CLI result';return}
    if($LASTEXITCODE -ne 0){throw ('Fixture CLI failed: '+$Action+' '+(Get-Content (Join-Path $testDirectory 'client-error.log') -Raw))}
    return ($output -join "`n"|ConvertFrom-Json -AsHashtable)
}
Push-Location $repository
try{
    $unitPath=Join-Path $testDirectory 'unit'
    $unit=Open-BackupRoot $unitPath -Initialize
    Reject {Assert-BackupChild $unit.path (Join-Path $unit.path '../escape')}
    Reject {Open-BackupRoot $testDirectory -Initialize}
    Pass 'path traversal and unowned nonempty root refused'
    $lock=Enter-BackupLock $unit.path
    try{Reject {Enter-BackupLock $unit.path}}finally{$lock.Dispose()}
    Pass 'exclusive operation lock prevents concurrent writers'
    $outside=Join-Path $testDirectory 'sentinel';$null=New-Item -ItemType Directory -Path $outside
    $link=Join-Path $unit.path 'junction';$null=New-Item -ItemType Junction -Path $link -Target $outside
    try{Reject {Assert-BackupChild $unit.path (Join-Path $link 'file')}}finally{Remove-Item -LiteralPath $link -Force}
    Pass 'junction escape rejected before recursive cleanup'
    $config=@{schema=1;prefix='ecommerce_';keepVersions=2;dailyAt='02:00';redisContainer='fixture';dockerExecutable=(Get-Command docker.exe -CommandType Application|Select-Object -First 1).Source;testMode=$false}
    Assert-BackupConfig $config
    $config.keepVersions=1;Reject {Assert-BackupConfig $config};$config.keepVersions=2
    $config.testMode=$true;Reject {Assert-BackupConfig $config}
    Pass 'retention minimum and main-database test-mode guards'

    foreach($service in @('auth','catalog','customer','order','notification','inventory','payment')){
        $name=$prefix+$service
        Check (-not(Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$name'")) 'Fixture database collision'
        docker compose exec -T postgres createdb -w -U ecommerce --template=template0 $name
        Check ($LASTEXITCODE -eq 0) 'Cannot create isolated database'
        $entry=@{name=$name;oid=(Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$name'")}
        $databases+=@($entry)
        $null=Invoke-PostgresSql postgres @"
COMMENT ON DATABASE $name IS 'neora-backup-test:$token';
"@
        $null=Invoke-PostgresSql $name @'
CREATE SCHEMA app;
CREATE TABLE app.records(id bigserial PRIMARY KEY,description text NOT NULL,payload bytea NOT NULL);
INSERT INTO app.records(description,payload) VALUES ('Tiếng Việt, quote '' and newline'||chr(10)||'line2',decode('00ff0102','hex'));
CREATE TABLE app.references_record(id integer PRIMARY KEY,parent_id bigint REFERENCES app.records(id));
INSERT INTO app.references_record VALUES (1,1);
CREATE FUNCTION app.guard_record() RETURNS trigger LANGUAGE plpgsql AS $$BEGIN IF NEW.description='' THEN RAISE EXCEPTION 'empty'; END IF; RETURN NEW; END$$;
CREATE TRIGGER guard_record BEFORE INSERT OR UPDATE ON app.records FOR EACH ROW EXECUTE FUNCTION app.guard_record();
CREATE VIEW app.visible_records AS SELECT id,description FROM app.records;
'@
    }
    $redisName='neora-backup-test-'+$token.Substring(0,12)
    $image=(docker inspect --format '{{.Image}}' ecommerce-redis).Trim();Check ($LASTEXITCODE -eq 0) 'Redis fixture image unavailable'
    $redisId=(docker create --name $redisName --label "neora.backup.test=$token" --network none --read-only --tmpfs /tmp:rw,size=64m --tmpfs /data:rw,size=64m $image redis-server --appendonly no --save '').Trim()
    Check ($LASTEXITCODE -eq 0) 'Cannot create isolated Redis fixture'
    $redis=@{id=$redisId;name=$redisName}
    docker start $redisId|Out-Null;Check ($LASTEXITCODE -eq 0) 'Redis fixture start failed'
    docker exec $redisId redis-cli SET cart:user:fixture fixture-cart EX 3600|Out-Null;Check ($LASTEXITCODE -eq 0) 'Fixture cart failed'
    $null=Client 'Initialize' @('-PostgresPrefix',$prefix,'-RedisContainer',$redisName,'-KeepVersions','2','-TestMode')
    $fixtureRoot=Open-BackupRoot $rootPath
    $one=Client 'Run';$two=Client 'Run'
    Check (@(Get-BackupVersions $fixtureRoot).Count -eq 2) 'Two distinct versions not retained'
    Pass 'two independently restored seven-DB and Redis versions published'
    $null=Client 'Verify' @('-Version',$one.version)
    Pass 'older version restored again with rows/schema/sequence hashes and Redis integrity'
    $set=Assert-BackupSet $fixtureRoot $one.version
    $file=Join-Path $set.path ($prefix+'auth.sql')
    $original=[IO.File]::ReadAllBytes($file)
    [IO.File]::AppendAllText($file,'tamper')
    try{
        Client 'Verify' @('-Version',$one.version) -Failure
        $status=Client 'Status'
        Check ($status.alert.resolved -eq $false -and $status.status.lastSuccess.id -eq $two.version) 'Corruption was not reported or last good pointer lost'
        Check (@(Get-ChildItem (Join-Path $rootPath 'pending') -Directory).Count -eq 0) 'Failed verification leaked work'
    }finally{[IO.File]::WriteAllBytes($file,$original)}
    Pass 'corrupt snapshot rejected, persistent alert raised, last good version preserved'
    $databaseManifestPath=Join-Path $set.path 'database-manifest.json'
    $manifestPath=Join-Path $set.path 'manifest.json'
    $savedDatabaseManifest=[IO.File]::ReadAllBytes($databaseManifestPath)
    $savedManifest=[IO.File]::ReadAllBytes($manifestPath)
    try{
        [IO.File]::AppendAllText($file,"`nSELECT nonexistent_backup_fixture_function();`n")
        $databaseManifest=Read-BackupJson $databaseManifestPath
        $databaseManifest.databases[$prefix+'auth'].sha256=(Get-FileHash $file).Hash
        Write-BackupJson $databaseManifestPath $databaseManifest
        $manifest=Read-BackupJson $manifestPath
        foreach($name in @(($prefix+'auth.sql'),'database-manifest.json')){
            $member=Join-Path $set.path $name
            $manifest.files[$name]=@{sha256=(Get-FileHash $member).Hash;bytes=(Get-Item $member).Length}
        }
        Write-BackupJson $manifestPath $manifest
        Client 'Verify' @('-Version',$one.version) -Failure
        Check ((Invoke-PostgresSql postgres "SELECT count(*) FROM pg_database WHERE shobj_description(oid,'pg_database') LIKE 'neora-backup:$($fixtureRoot.owner.id):%' ") -eq '0') 'Failed SQL restore leaked its temporary database'
        Check (@(Get-ChildItem (Join-Path $rootPath 'pending') -Directory).Count -eq 0) 'Failed SQL restore leaked files'
    }finally{
        [IO.File]::WriteAllBytes($file,$original)
        [IO.File]::WriteAllBytes($databaseManifestPath,$savedDatabaseManifest)
        [IO.File]::WriteAllBytes($manifestPath,$savedManifest)
    }
    Pass 'SQL restore failure rolls back and removes only owned temporary database/files'
    $configuration=Read-BackupJson (Join-Path $rootPath 'config.json')
    $originalDocker=$configuration.dockerExecutable
    $configuration.dockerExecutable='C:\neora-nonexistent-fixture\docker.exe';Write-BackupJson (Join-Path $rootPath 'config.json') $configuration
    try{Client 'Run' -Failure}finally{$configuration.dockerExecutable=$originalDocker;Write-BackupJson (Join-Path $rootPath 'config.json') $configuration}
    $status=Client 'Status'
    Check ($status.alert.operation -eq 'Run' -and $status.alert.resolved -eq $false -and $status.status.lastSuccess.id -eq $two.version) 'Failed backup did not preserve last success'
    $null=Client 'Verify' @('-Version',$two.version)
    Check ((Client 'Status').alert.resolved -eq $false) 'Verification incorrectly hid failed scheduled backup'
    Pass 'backup failure exits nonzero; verification cannot clear unresolved backup failure'
    $three=Client 'Run'
    Check (@(Get-BackupVersions $fixtureRoot).Count -eq 2) 'Retention count differs'
    Check (-not(Test-Path -LiteralPath $set.path)) 'Oldest owned version was not pruned'
    Check ((Client 'Status').alert.resolved -eq $true) 'Successful backup did not resolve failure'
    Pass 'retention keeps newest two complete sets and recovery resolves alert'
    $hold=Enter-BackupLock $rootPath
    try{Client 'Run' -Failure}finally{$hold.Dispose()}
    Pass 'second CLI operation rejected while lock is held'
    $schedule=Client 'InstallSchedule'
    $task=Get-ScheduledTask -TaskName $schedule.schedule.name
    Check ([int]$task.Settings.MultipleInstances -eq 2 -and $task.Settings.StartWhenAvailable -and $task.Settings.RestartCount -eq 3 -and @($task.Triggers).Count -eq 2) 'Task scheduler safeguards differ'
    $stablePowerShell=Join-Path $env:ProgramFiles 'PowerShell/7/pwsh.exe'
    if(Test-Path -LiteralPath $stablePowerShell){Check ($task.Actions[0].Execute -ieq $stablePowerShell) 'Schedule did not pin installed PowerShell7'}
    $null=Client 'InstallSchedule'
    $originalAction=$task.Actions[0]
    $foreignAction=New-ScheduledTaskAction -Execute $originalAction.Execute -Argument ($originalAction.Arguments+' -UnexpectedFixtureArgument') -WorkingDirectory $originalAction.WorkingDirectory
    $null=Set-ScheduledTask -TaskName $schedule.schedule.name -Action $foreignAction
    try{Client 'InstallSchedule' -Failure}finally{$null=Set-ScheduledTask -TaskName $schedule.schedule.name -Action $originalAction}
    $null=Client 'RemoveSchedule'
    Check (-not(Get-ScheduledTask -TaskName $schedule.schedule.name -ErrorAction SilentlyContinue)) 'Fixture schedule not removed'
    Pass 'real Windows daily schedule registered with retry/no overlap and removed'
    Check (@(Get-ChildItem -LiteralPath (Join-Path $rootPath 'pending') -Directory).Count -eq 0) 'Pending test resources remain'
    $suiteCompleted=$true
}finally{
    if(-not $suiteCompleted -and (Test-Path -LiteralPath (Join-Path $rootPath 'logs'))){
        $diagnostics=Join-Path $repository '.local-runtime/backup-acceptance/debug-last.log'
        foreach($log in Get-ChildItem -LiteralPath (Join-Path $rootPath 'logs') -Filter *.log){
            "--- $($log.Name) ---"|Add-Content -LiteralPath $diagnostics
            Get-Content -LiteralPath $log.FullName -Tail 120|Add-Content -LiteralPath $diagnostics
        }
    }
    $cleanupErrors=@()
    try{
        if($fixtureRoot){$null=Client 'RemoveSchedule';$null=Client 'Cleanup'}
    }catch{$cleanupErrors+=$_.Exception.Message}
    foreach($db in $databases){
        try{
            $oid=Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$($db.name)'"
            $tag=Invoke-PostgresSql postgres "SELECT shobj_description(oid,'pg_database') FROM pg_database WHERE datname='$($db.name)'"
            Check ($db.name.StartsWith($prefix) -and $oid -eq $db.oid -and $tag -eq "neora-backup-test:$token") 'Test database cleanup identity differs'
            docker compose exec -T postgres dropdb -w -U ecommerce $db.name
            Check ($LASTEXITCODE -eq 0) 'Test database drop failed'
        }catch{$cleanupErrors+=$_.Exception.Message}
    }
    if($redis){
        try{
            $tag=(docker inspect --format '{{index .Config.Labels "neora.backup.test"}}' $redis.id).Trim()
            Check ($LASTEXITCODE -eq 0 -and $tag -ceq $token) 'Test Redis cleanup identity differs'
            docker rm -f -v $redis.id|Out-Null;Check ($LASTEXITCODE -eq 0) 'Test Redis removal failed'
        }catch{$cleanupErrors+=$_.Exception.Message}
    }
    if(-not $cleanupErrors.Count){
        $resolved=[IO.Path]::GetFullPath($testDirectory)
        $boundary=[IO.Path]::GetFullPath((Join-Path $repository '.local-runtime/backup-tests'))
        $marker=Read-BackupJson (Join-Path $resolved 'test-owner.json')
        $null=Assert-BackupChild $boundary $resolved
        Check ($marker.token -ceq $token -and (Split-Path $resolved -Leaf) -ceq $token) 'Test filesystem cleanup ownership differs'
        foreach($child in Get-ChildItem -LiteralPath $resolved -Recurse -Force){$null=Assert-BackupChild $resolved $child.FullName}
        Remove-Item -LiteralPath $resolved -Recurse -Force
        $cleanupComplete=$true
    }
    Pop-Location
    if($cleanupErrors.Count){throw ('Test cleanup incomplete: '+($cleanupErrors -join '; '))}
}
$receipt=@{at=[DateTime]::UtcNow.ToString('o');passed=$passed;allPassed=$true;fixtureDataRemoved=$cleanupComplete;fixturePrefix=$prefix;fixtureTaskRemoved=$true;fixtureRedisRemoved=$true}
$receiptDirectory=Join-Path $repository '.local-runtime/backup-acceptance'
$null=New-Item -ItemType Directory -Path $receiptDirectory -Force
Write-BackupJson (Join-Path $receiptDirectory 'test-receipt.json') $receipt
Write-Output "BACKUP TESTS PASSED: $passed scenarios; fixture databases/container/task/files removed."
