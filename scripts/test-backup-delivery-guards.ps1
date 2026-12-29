#requires -Version 7.2
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$repository=Split-Path $PSScriptRoot -Parent
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Core.psm1') -Force -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Transport.psm1') -Force -DisableNameChecking
$parent=Join-Path $repository '.local-runtime/backup-delivery-guards'
$path=Join-Path $parent ([Guid]::NewGuid().ToString('N'))
$root=Open-BackupRoot $path -Initialize
$pwsh=(Get-Process -Id $PID).Path;$cli=Join-Path $PSScriptRoot 'backup.ps1'
$config=@{schema=1;prefix='ecommerce_bktest_guards_';keepVersions=2;dailyAt='02:00';redisContainer='neora-unused-guard-fixture';dockerExecutable=(Get-Command docker.exe -CommandType Application).Source;dockerContext='desktop-linux';testMode=$false;windowsEventLog=$false}
$count=0
function Refused([scriptblock]$Operation){$refused=$false;try{& $Operation}catch{$refused=$true};if(-not $refused){throw 'Expected guard refusal'};$script:count++}
function Client([string]$Action){$output=& $pwsh -NoProfile -File $cli -Action $Action -BackupRoot $path -Json;if($LASTEXITCODE -ne 0){throw 'Monitor CLI failed'};return ($output -join "`n"|ConvertFrom-Json -AsHashtable)}
try{
    Write-BackupJson (Join-Path $path 'config.json') $config
    $null=Initialize-BackupDelivery $root;$delivery=Get-BackupDeliveryConfig $root
    foreach($target in @('C:\local-backup','s3:http://storage.neora.vn/bucket','s3:https://localhost/bucket','s3:https://user:password@storage.neora.vn/bucket','s3:https://storage.neora.vn/bucket?secret=value','\\.\share\neora','\\127.0.0.2\share\neora',('\\'+$env:COMPUTERNAME+'\share\neora'))){
        $delivery.offsite.repository=$target
        Refused {Assert-BackupRemoteConfig $root $config $delivery -Initializing}
    }
    $delivery.offsite.repository='s3:https://storage.neora.vn/bucket/neora'
    Assert-BackupRemoteConfig $root $config $delivery -Initializing;$count++
    Refused {Assert-BackupRemoteConfig $root $config $delivery}
    $delivery.offsite.repositoryId='a'*64
    Assert-BackupRemoteConfig $root $config $delivery;$count++
    $delivery.offsite.sha256='0'*64
    Refused {Assert-BackupRemoteConfig $root $config $delivery}
    $delivery.offsite.sha256=(Get-FileHash $delivery.offsite.executable).Hash
    $delivery.offsite.repository='\\BACKUP-SERVER\backups\neora'
    Assert-BackupRemoteConfig $root $config $delivery;$count++
    $delivery.email.enabled=$true;Write-BackupJson (Join-Path $path 'delivery.json') $delivery
    $task=Client 'InstallMonitor'
    $delivery.email.enabled=$false;Write-BackupJson (Join-Path $path 'delivery.json') $delivery
    $null=Client 'RemoveMonitor'
    if(Get-ScheduledTask -TaskName $task.installed -ErrorAction SilentlyContinue){throw 'Disabled monitor could not be removed'};$count++
}finally{
    $null=Client 'RemoveMonitor'
    $owner=Read-BackupJson (Join-Path $path 'owner.json')
    if($owner.id -cne $root.owner.id -or $owner.root -ine $path){throw 'Guard fixture cleanup owner differs'}
    $resolved=Assert-BackupChild $parent $path
    foreach($child in Get-ChildItem -LiteralPath $resolved -Recurse -Force){$null=Assert-BackupChild $resolved $child.FullName}
    Remove-Item -LiteralPath $resolved -Recurse -Force
}
Write-Output "BACKUP DELIVERY GUARDS PASSED: $count checks; no DB/container access; owned task/files removed."
