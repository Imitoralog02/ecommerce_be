#requires -Version 7.2
[CmdletBinding()]
param([Parameter(Mandatory)][string]$FrontendRoot)
$ErrorActionPreference='Stop'
$repository=Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
Import-Module (Join-Path $repository 'scripts/backup/Backup.Core.psm1') -Force -DisableNameChecking
$frontend=(Resolve-Path -LiteralPath $FrontendRoot).Path
if(-not(Test-Path (Join-Path $frontend 'pubspec.yaml')) -or -not(Test-Path (Join-Path $frontend 'integration_test/checkout_resilience_test.dart'))){throw 'Choose the checkout frontend repository'}
$id=[Guid]::NewGuid().ToString('N')
$directory=Assert-BackupChild (Join-Path $repository '.local-runtime/checkout-resilience') (Join-Path $repository ('.local-runtime/checkout-resilience/'+$id))
$null=New-Item -ItemType Directory -Path $directory
Write-BackupJson (Join-Path $directory 'owner.json') @{id=$id;repository=$repository;created=[DateTime]::UtcNow.ToString('o')}
$null=& robocopy $frontend (Join-Path $directory 'frontend') /E /XJ /R:0 /W:0 /NFL /NDL /NJH /NJS /XD .git .dart_tool build .gradle .kotlin node_modules /XF '.env*' '*.private*' '*.log'
if($LASTEXITCODE -gt 7){throw 'Frontend QA snapshot failed'}
$null=& robocopy $repository (Join-Path $directory 'backend') /E /XJ /R:0 /W:0 /NFL /NDL /NJH /NJS /XD .git .local-runtime .local-db-backups .gradle .ci-build build artifacts .PROJECT_CONTEXT .admin-acceptance.local node_modules /XF '.env*' '*.private*' '*.log'
if($LASTEXITCODE -gt 7){throw 'Backend QA snapshot failed'}
Push-Location (Join-Path $directory 'backend')
try{
 & ./gradlew.bat --no-daemon --max-workers=2 -PloadLocalEnv=false :gateway-service:bootJar :auth-service:bootJar :catalog-service:bootJar :cart-service:bootJar :order-service:bootJar :notification-service:bootJar :customer-service:bootJar --console=plain *> (Join-Path $directory 'backend-build.private.log')
 if($LASTEXITCODE -ne 0){throw 'QA JAR build failed; inspect private log'}
}finally{Pop-Location}
Write-Output $directory
