#requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Position=0)][ValidateSet('start','stop','status','restart','rollback','logs','release','adopt','shutdown')][string]$Action='status',
    [Parameter(Position=1)][ValidateSet('all','gateway','auth','catalog','cart','order','notification','customer','inventory','payment')][string]$Service='all',
    [string]$ReleaseDirectory,
    [string]$ReleaseId,
    [string]$AdoptManifest,
    [string]$EnvFile,
    [string]$StateDirectory,
    [ValidateRange(1024,64990)][int]$PortBase=8080,
    [ValidateSet('app','stderr','events')][string]$Stream='app',
    [ValidateRange(1,2000)][int]$Tail=80,
    [switch]$Follow,
    [switch]$Json
)
$ErrorActionPreference='Stop'
$Action=$Action.ToLowerInvariant();$Service=$Service.ToLowerInvariant();$Stream=$Stream.ToLowerInvariant()
$node=Get-Command node -ErrorAction Stop
$manager=Join-Path $PSScriptRoot 'dev-services/manager.mjs'
$argumentsForManager=@($manager,$Action,'--service',$Service,'--port-base',[string]$PortBase,'--stream',$Stream,'--tail',[string]$Tail)
foreach($item in @(@('release-directory',$ReleaseDirectory),@('release-id',$ReleaseId),@('adopt-manifest',$AdoptManifest),@('env-file',$EnvFile),@('state',$StateDirectory))){
    if($item[1]){$argumentsForManager+=@("--$($item[0])",[string]$item[1])}
}
if($Follow){$argumentsForManager+='--follow'}
if($Json){$argumentsForManager+='--json'}
& $node.Source @argumentsForManager
if($LASTEXITCODE -ne 0){throw "Dev service manager failed (exit $LASTEXITCODE). See status/logs; no database reset is performed."}
