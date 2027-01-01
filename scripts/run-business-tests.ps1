param()

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$bootstrap=$null;$bootstrapOid=$null
$gradleExit=$null
$saved=@{}
foreach($name in @('BUSINESS_TEST_DB_URL','BUSINESS_TEST_DB_USERNAME','BUSINESS_TEST_DB_PASSWORD','AUTH_TEST_DB_URL','AUTH_TEST_DB_USERNAME','AUTH_TEST_DB_PASSWORD')){$saved[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
Push-Location $root
try {
    $password=$env:POSTGRES_PASSWORD
    if ([string]::IsNullOrWhiteSpace($password)) {
        $envFile = Join-Path $root '.env'
        if (Test-Path -LiteralPath $envFile) {
            foreach ($line in Get-Content -LiteralPath $envFile) {
                if ($line -match '^\s*POSTGRES_PASSWORD\s*=(.*)$') { $password = $matches[1].Trim() }
            }
        }
    }
    if ([string]::IsNullOrWhiteSpace($password)) { throw 'Can POSTGRES_PASSWORD trong .env hoac terminal.' }
    . (Join-Path $PSScriptRoot 'postgres-tools.ps1')
    $bootstrap='ecommerce_testbootstrap_'+[Guid]::NewGuid().ToString('N')
    $null=Invoke-PostgresSql postgres "CREATE DATABASE $bootstrap TEMPLATE template0 OWNER ecommerce"
    $bootstrapOid=Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$bootstrap'"
    $env:BUSINESS_TEST_DB_URL = "jdbc:postgresql://127.0.0.1:5433/$bootstrap"
    $env:BUSINESS_TEST_DB_USERNAME = 'ecommerce'
    $env:BUSINESS_TEST_DB_PASSWORD = $password
    $env:AUTH_TEST_DB_URL = $env:BUSINESS_TEST_DB_URL
    $env:AUTH_TEST_DB_USERNAME = $env:BUSINESS_TEST_DB_USERNAME
    $env:AUTH_TEST_DB_PASSWORD = $env:BUSINESS_TEST_DB_PASSWORD
    & .\gradlew.bat test bootJar --continue --console=plain
    $gradleExit=$LASTEXITCODE
    if ($LASTEXITCODE -ne 0) { throw 'Business test/build failed.' }
} finally {
    if($bootstrapOid){
        if($bootstrap -cnotmatch '^ecommerce_testbootstrap_[a-f0-9]{32}$'){throw 'Unsafe bootstrap database name'}
        $actual=Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$bootstrap'"
        if($actual -ne $bootstrapOid){throw 'Test bootstrap identity changed; do not delete'}
        $null=Invoke-PostgresSql postgres "DROP DATABASE $bootstrap"
    }
    foreach($name in $saved.Keys){[Environment]::SetEnvironmentVariable($name,$saved[$name],'Process')}
    $password=$null
    Pop-Location
    if($null -ne $gradleExit){$global:LASTEXITCODE=$gradleExit}
}
