param()

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Push-Location $root
try {
    if ([string]::IsNullOrWhiteSpace($env:POSTGRES_PASSWORD)) {
        $envFile = Join-Path $root '.env'
        if (Test-Path -LiteralPath $envFile) {
            foreach ($line in Get-Content -LiteralPath $envFile) {
                if ($line -match '^\s*POSTGRES_PASSWORD\s*=(.*)$') { $env:POSTGRES_PASSWORD = $matches[1].Trim() }
            }
        }
    }
    if ([string]::IsNullOrWhiteSpace($env:POSTGRES_PASSWORD)) { throw 'Can POSTGRES_PASSWORD trong .env hoac terminal.' }
    $env:BUSINESS_TEST_DB_URL = 'jdbc:postgresql://127.0.0.1:5433/ecommerce_auth'
    $env:BUSINESS_TEST_DB_USERNAME = 'ecommerce'
    $env:BUSINESS_TEST_DB_PASSWORD = $env:POSTGRES_PASSWORD
    $env:AUTH_TEST_DB_URL = $env:BUSINESS_TEST_DB_URL
    $env:AUTH_TEST_DB_USERNAME = $env:BUSINESS_TEST_DB_USERNAME
    $env:AUTH_TEST_DB_PASSWORD = $env:BUSINESS_TEST_DB_PASSWORD
    & .\gradlew.bat test bootJar --continue --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Business test/build failed.' }
} finally {
    Pop-Location
}
