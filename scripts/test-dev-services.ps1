#requires -Version 7.2
param([ValidateRange(1024,64990)][int]$PortBase=8380)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
Push-Location $root
$savedPort=$env:NEORA_DEV_TEST_PORT_BASE
try{
    & node --test scripts/dev-services/core.test.mjs
    if($LASTEXITCODE -ne 0){throw 'Dev manager unit tests failed'}
    $env:NEORA_DEV_TEST_PORT_BASE=[string]$PortBase
    & node --test scripts/dev-services/lifecycle.test.mjs
    if($LASTEXITCODE -ne 0){throw 'Dev manager lifecycle tests failed'}
}finally{$env:NEORA_DEV_TEST_PORT_BASE=$savedPort;Pop-Location}
