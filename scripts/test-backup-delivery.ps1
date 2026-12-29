#requires -Version 7.2
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$repository=Split-Path $PSScriptRoot -Parent
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Core.psm1') -Force -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Transport.psm1') -Force -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Offsite.psm1') -Force -DisableNameChecking
. (Join-Path $PSScriptRoot 'postgres-tools.ps1')
$token=[Guid]::NewGuid().ToString('N');$prefix='ecommerce_bktest_'+$token.Substring(0,8)+'_'
$directory=Join-Path $repository ('.local-runtime/backup-delivery-tests/'+$token)
$null=New-Item -ItemType Directory -Path $directory -Force
Write-BackupJson (Join-Path $directory 'test-owner.json') @{token=$token}
$rootPath=Join-Path $directory 'backup store';$remotePath=Join-Path $directory 'encrypted repository'
$pwsh=(Get-Process -Id $PID).Path;$cli=Join-Path $PSScriptRoot 'backup.ps1'
$databases=@();$redis=$null;$smtp=$null;$fixtureRoot=$null;$passed=0;$completed=$false
function Check([bool]$Condition,[string]$Message){if(-not $Condition){throw $Message}}
function Pass([string]$Name){$script:passed++;Write-Output ('PASS '+$Name)}
function Client([string]$Action,[string[]]$Extra=@(),[switch]$Failure){
    $output=& $pwsh -NoProfile -File $cli -Action $Action -BackupRoot $rootPath -Json @Extra 2> (Join-Path $directory 'client-error.log')
    if($Failure){Check ($LASTEXITCODE -ne 0) 'Expected delivery refusal';return}
    if($LASTEXITCODE -ne 0){throw ('Delivery CLI '+$Action+' failed: '+(Get-Content (Join-Path $directory 'client-error.log') -Raw))}
    return ($output -join "`n"|ConvertFrom-Json -AsHashtable)
}
function Secret([string]$Name,[string]$Value){$secure=ConvertTo-SecureString $Value -AsPlainText -Force;try{$null=Set-BackupSecret $fixtureRoot $Name $secure}finally{$secure.Dispose()}}
function MailCount(){(Read-BackupJson (Join-Path $directory 'smtp-state.json')).messages.Count}
function Restic([string[]]$Arguments){
    $r=Invoke-BackupTool $script:resticExe (@('-r',$remotePath)+$Arguments) -Environment @{RESTIC_PASSWORD=$script:password;RESTIC_CACHE_DIR=(Join-Path $directory 'fixture-cache')} -TimeoutSeconds 120
    Check ($r.exitCode -eq 0) 'Fixture restic command failed';return $r.output
}
Push-Location $repository
try{
    $script:resticExe=Join-Path $repository '.local-runtime/backup-tools/restic-0.20.0/restic.exe'
    Check (Test-Path -LiteralPath $resticExe) 'Run install-backup-tools.ps1 -IncludeTestTools first'
    foreach($service in @('auth','catalog','customer','order','notification')){
        $name=$prefix+$service;Check (-not (Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$name'")) 'Fixture DB collision'
        docker compose exec -T postgres createdb -w -U ecommerce --template=template0 $name
        Check ($LASTEXITCODE -eq 0) 'Fixture DB creation failed'
        $entry=@{name=$name;oid=(Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$name'")};$databases+=,$entry
        $null=Invoke-PostgresSql postgres "COMMENT ON DATABASE $name IS 'neora-delivery-test:$token'"
        $null=Invoke-PostgresSql $name "CREATE SCHEMA app; CREATE TABLE app.records(id bigserial PRIMARY KEY,note text NOT NULL,payload bytea); INSERT INTO app.records(note,payload) VALUES ('Dữ liệu kiểm thử ngoài máy $token',decode('00ff0102','hex'));"
    }
    $image=(docker inspect --format '{{.Image}}' ecommerce-redis).Trim();Check ($LASTEXITCODE -eq 0) 'Main Redis image unavailable'
    $redisName='neora-delivery-test-'+$token.Substring(0,12)
    $redisId=(docker create --name $redisName --label "neora.delivery.test=$token" --network none --read-only --tmpfs /tmp:rw,size=64m --tmpfs /data:rw,size=64m $image redis-server --appendonly no --save '').Trim()
    Check ($LASTEXITCODE -eq 0) 'Redis fixture create failed';$redis=@{id=$redisId;name=$redisName}
    docker start $redisId|Out-Null;docker exec $redisId redis-cli SET cart:user:fixture fixture-only|Out-Null
    Check ($LASTEXITCODE -eq 0) 'Redis fixture start failed'
    $node=(Get-Command node.exe -CommandType Application|Select-Object -First 1).Source
    $start=[Diagnostics.ProcessStartInfo]::new($node);$start.UseShellExecute=$false;$start.CreateNoWindow=$true;$start.RedirectStandardInput=$true
    $start.ArgumentList.Add((Join-Path $PSScriptRoot 'backup-delivery/smtp-fixture.mjs'));$start.ArgumentList.Add($directory)
    $smtp=[Diagnostics.Process]::new();$smtp.StartInfo=$start;$null=$smtp.Start()
    $smtpState=Join-Path $directory 'smtp-state.json'
    for($i=0;$i -lt 100 -and -not (Test-Path -LiteralPath $smtpState);$i++){Start-Sleep -Milliseconds 50}
    Check (Test-Path -LiteralPath $smtpState) 'SMTP fixture did not start'
    Check ((Read-BackupJson $smtpState).pid -eq $smtp.Id) 'SMTP fixture identity differs'
    $null=Client 'Initialize' @('-PostgresPrefix',$prefix,'-RedisContainer',$redisName,'-KeepVersions','2','-TestMode')
    $fixtureRoot=Open-BackupRoot $rootPath;$localConfig=Read-BackupJson (Join-Path $rootPath 'config.json')
    $null=Client 'ConfigureDelivery';$settings=Get-BackupDeliveryConfig $fixtureRoot
    Check (-not $settings.offsite.enabled -and -not $settings.email.enabled) 'New settings must not enable outbound delivery'
    Pass 'new templates are disabled and do not invent a real recipient'
    $settings.offsite.enabled=$true;$settings.offsite.repository=$remotePath;$settings.offsite.keepVersions=2
    $settings.email.enabled=$true;$settings.email.host='127.0.0.1';$settings.email.port=(Read-BackupJson $smtpState).port;$settings.email.secure=$false
    $settings.email.from='backup@example.test';$settings.email.to='operator@example.test'
    Write-BackupJson (Join-Path $rootPath 'delivery.json') $settings
    $script:password='fixture-only-'+[Guid]::NewGuid().ToString('N');Secret 'RESTIC_PASSWORD' $password
    Check (-not (Get-Content (Join-Path $rootPath 'delivery.secrets.json') -Raw).Contains($password)) 'Repository password stored as plaintext'
    $production=$localConfig.Clone();$production.testMode=$false
    $refused=$false;try{Assert-BackupRemoteConfig $fixtureRoot $production $settings -Initializing}catch{$refused=$true}
    Check $refused 'Production accepted local fixture as off-machine backup'
    Pass 'DPAPI hides repository password and production rejects local simulation'
    $null=Client 'InitializeRemote';$settings=Get-BackupDeliveryConfig $fixtureRoot
    Check ($settings.offsite.repositoryId -cmatch '^[a-f0-9]{64}$') 'Repository ID not pinned'
    $null=Client 'TestAlert';Check ((MailCount) -eq 3) 'Test/initial overdue messages not accepted by fixture'
    Pass 'SMTP fixture receives intended test-recipient alerts without real email'
    $one=Client 'Run'
    Check ($one.offsite.fiveDatabasesRestored -and $one.offsite.redisRestored) 'Offsite restore verification missing'
    Check (@(Get-BackupRemoteSnapshots $fixtureRoot $localConfig $settings -VerifiedOnly).Count -eq 1) 'Verified snapshot not published'
    Pass 'local version encrypted, downloaded, and five databases plus Redis independently restored'
    $set=Assert-BackupSet $fixtureRoot $one.version;$park=Join-Path $directory 'parked-local-version'
    Move-Item -LiteralPath $set.path -Destination $park
    try{$v=Client 'VerifyRemote' @('-Version',$one.version);Check $v.fiveDatabasesRestored 'Remote verify fell back to local set'}finally{Move-Item -LiteralPath $park -Destination $set.path}
    Pass 'remote recovery works while the original local version is absent'
    $good=(Read-BackupJson (Join-Path $rootPath 'offsite.json')).lastSuccess.snapshot
    Secret 'RESTIC_PASSWORD' ('wrong-fixture-'+[Guid]::NewGuid().ToString('N'))
    try{Client 'VerifyRemote' -Failure}finally{Secret 'RESTIC_PASSWORD' $password}
    Check ((Read-BackupJson (Join-Path $rootPath 'offsite.json')).lastSuccess.snapshot -ceq $good) 'Wrong password replaced last-good snapshot'
    $mail=(MailCount);$null=Client 'Check';Check ((MailCount) -eq $mail) 'Unresolved incident flooded duplicate alerts'
    $null=Client 'VerifyRemote';Check ((MailCount) -eq $mail+1) 'Recovery notice not sent exactly once'
    Pass 'wrong password keeps last-good data; incident deduplication and recovery email work'
    Write-BackupJson (Join-Path $directory 'smtp-control.json') @{reject=$true}
    Client 'TestAlert' -Failure
    $notices=Read-BackupJson (Join-Path $rootPath 'notifications.json');$pending=@($notices.queue|Where-Object {-not $_.sentAt})
    Check ($pending.Count -eq 1 -and $pending[0].attempts -eq 1) 'Rejected mail not retained for retry'
    $mail=(MailCount);$null=Client 'Check' -Failure;Check ((MailCount) -eq $mail) 'Backoff did not suppress immediate retry'
    Write-BackupJson (Join-Path $directory 'smtp-control.json') @{reject=$false}
    $null=Client 'TestAlert';Check ((MailCount) -eq $mail+1) 'Pending mail was lost or duplicated'
    $null=Client 'Check';Check ((MailCount) -eq $mail+1) 'Accepted mail sent twice'
    Pass 'SMTP rejection persists outbox with backoff; retry sends same notice once'
    $local=Read-BackupJson (Join-Path $rootPath 'status.json');$remote=Read-BackupJson (Join-Path $rootPath 'offsite.json')
    $savedLocal=$local.lastSuccess.completedAt;$savedRemote=$remote.lastSuccess.completedAt
    $local.lastSuccess.completedAt=[DateTime]::UtcNow.AddHours(-40).ToString('o');$remote.lastSuccess.completedAt=$local.lastSuccess.completedAt
    Write-BackupJson (Join-Path $rootPath 'status.json') $local;Write-BackupJson (Join-Path $rootPath 'offsite.json') $remote
    $mail=(MailCount);$null=Client 'Check';Check ((MailCount) -eq $mail+2) 'Overdue local/remote notices missing'
    $null=Client 'Check';Check ((MailCount) -eq $mail+2) 'Overdue monitor sent duplicates'
    $local.lastSuccess.completedAt=$savedLocal;$remote.lastSuccess.completedAt=$savedRemote
    Write-BackupJson (Join-Path $rootPath 'status.json') $local;Write-BackupJson (Join-Path $rootPath 'offsite.json') $remote
    $null=Client 'Check'
    Pass 'watchdog detects stale local and remote backups without Docker access'
    $monitor=Client 'InstallMonitor';$task=Get-ScheduledTask -TaskName $monitor.installed
    Check ([int]$task.Settings.MultipleInstances -eq 2 -and $task.Actions[0].Arguments -like '*-Action Check*') 'Monitor task safeguards differ'
    $null=Client 'RemoveMonitor';Check (-not(Get-ScheduledTask -TaskName $monitor.installed -ErrorAction SilentlyContinue)) 'Monitor fixture not removed'
    Pass 'independent Windows monitor schedule installs and removes by exact owner'
    $foreign=Join-Path $directory 'foreign';$null=New-Item -ItemType Directory -Path $foreign;Set-Content (Join-Path $foreign 'sentinel.txt') 'foreign snapshot remains'
    $null=Restic @('backup',$foreign,'--quiet','--host','foreign','--tag','foreign')
    $null=Client 'Run';$null=Client 'Run'
    $owned=@(Get-BackupRemoteSnapshots $fixtureRoot $localConfig $settings -VerifiedOnly)
    $all=@((Restic @('snapshots','--json'))|ConvertFrom-Json -AsHashtable)
    Check ($owned.Count -eq 2 -and @($all|Where-Object {$_.tags -contains 'foreign'}).Count -eq 1) 'Retention deleted foreign or wrong number of snapshots'
    Check (@(Get-BackupVersions $fixtureRoot).Count -eq 2) 'Local retention not applied after verified remote success'
    Pass 'retention keeps newest two owned versions and preserves foreign snapshot during prune'
    $packs=@(Get-ChildItem -LiteralPath (Join-Path $remotePath 'data') -Recurse -File)
    $saved=@();foreach($pack in $packs){$saved+=@{path=$pack.FullName;bytes=[IO.File]::ReadAllBytes($pack.FullName)}}
    try{foreach($pack in $saved){[IO.File]::WriteAllBytes($pack.path,[byte[]]::new($pack.bytes.Length))};Client 'VerifyRemote' -Failure}
    finally{foreach($pack in $saved){[IO.File]::WriteAllBytes($pack.path,$pack.bytes)}}
    $null=Client 'VerifyRemote'
    Pass 'damaged encrypted remote data is rejected and recovers only after correct data restored'
    $bad=$settings.Clone();$bad.offsite=$settings.offsite.Clone();$bad.offsite.repositoryId='0'*64
    Write-BackupJson (Join-Path $rootPath 'delivery.json') $bad
    try{Client 'Publish' -Failure}finally{Write-BackupJson (Join-Path $rootPath 'delivery.json') $settings}
    $null=Client 'VerifyRemote'
    Pass 'wrong repository identity refused before publication'
    Check (@(Get-ChildItem (Join-Path $rootPath 'pending') -Directory).Count -eq 0) 'Pending restore resources leaked'
    foreach($message in (Read-BackupJson $smtpState).messages){Check ($message -match 'To: operator@example.test' -and -not $message.Contains($token)) 'Email leaked fixture data or recipient differed'}
    $completed=$true
}finally{
    $errors=@()
    if($fixtureRoot){try{$null=Client 'RemoveMonitor';$null=Client 'Cleanup'}catch{$errors+=$_.Exception.Message}}
    if($smtp){try{if(-not $smtp.HasExited){$smtp.StandardInput.WriteLine('quit');$smtp.StandardInput.Close();if(-not $smtp.WaitForExit(5000)){$smtp.Kill($true);$smtp.WaitForExit()}};$smtp.Dispose()}catch{$errors+=$_.Exception.Message}}
    foreach($db in $databases){try{
        $oid=Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$($db.name)'"
        $tag=Invoke-PostgresSql postgres "SELECT shobj_description(oid,'pg_database') FROM pg_database WHERE datname='$($db.name)'"
        Check ($db.name.StartsWith($prefix) -and $oid -eq $db.oid -and $tag -ceq "neora-delivery-test:$token") 'Fixture DB cleanup identity differs'
        docker compose exec -T postgres dropdb -w -U ecommerce $db.name;Check ($LASTEXITCODE -eq 0) 'Fixture database drop failed'
    }catch{$errors+=$_.Exception.Message}}
    if($redis){try{$label=(docker inspect --format '{{index .Config.Labels "neora.delivery.test"}}' $redis.id).Trim();Check ($LASTEXITCODE -eq 0 -and $label -ceq $token) 'Redis fixture ownership differs';docker rm -f -v $redis.id|Out-Null;Check ($LASTEXITCODE -eq 0) 'Redis fixture cleanup failed'}catch{$errors+=$_.Exception.Message}}
    if(-not $errors.Count){
        $marker=Read-BackupJson (Join-Path $directory 'test-owner.json');Check ($marker.token -ceq $token -and (Split-Path $directory -Leaf) -ceq $token) 'Fixture directory ownership differs'
        $null=Assert-BackupChild (Join-Path $repository '.local-runtime/backup-delivery-tests') $directory
        foreach($child in Get-ChildItem -LiteralPath $directory -Recurse -Force){$null=Assert-BackupChild $directory $child.FullName}
        if(-not $completed){$debug=Join-Path $repository '.local-runtime/offsite-acceptance/last-error.log';foreach($log in Get-ChildItem (Join-Path $rootPath 'logs') -Filter *.log -ErrorAction SilentlyContinue){Get-Content $log.FullName -Tail 25|Add-Content $debug};Get-Content (Join-Path $directory 'client-error.log') -ErrorAction SilentlyContinue|Add-Content $debug}
        Remove-Item -LiteralPath $directory -Recurse -Force
    }
    Pop-Location
    if($errors.Count){throw ('Delivery test cleanup incomplete: '+($errors -join '; '))}
}
$receipt=@{at=[DateTime]::UtcNow.ToString('o');passed=$passed;success=$completed;fixturesRemoved=$true;actualOffMachineStorage=$false;actualRecipientDelivery=$false}
$out=Join-Path $repository '.local-runtime/offsite-acceptance/test-receipt.json';Write-BackupJson $out $receipt
Write-Output "BACKUP DELIVERY TESTS PASSED: $passed scenarios; DBs/Redis/SMTP/task/files removed."
