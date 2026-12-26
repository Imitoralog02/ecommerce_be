param()
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$names = @('GUARD_REDIS_TEST_PORT', 'AUTH_TEST_DB_URL', 'AUTH_TEST_DB_USERNAME', 'AUTH_TEST_DB_PASSWORD',
    'BUSINESS_TEST_DB_URL', 'BUSINESS_TEST_DB_USERNAME', 'BUSINESS_TEST_DB_PASSWORD')
$saved = @{}
foreach ($name in $names) { $saved[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
$containerId = $null
$containerName = 'neora-http-qa-' + [guid]::NewGuid().ToString('N')
Push-Location $root
try {
    if ($env:SPRING_PROFILES_ACTIVE -match '(^|,)(production|prod|staging)(,|$)') {
        throw 'Run security tests from a dev/test terminal, without production credentials/profile.'
    }
    if (-not $env:AUTH_TEST_DB_URL) {
        $env:AUTH_TEST_DB_URL = 'jdbc:postgresql://127.0.0.1:5433/ecommerce_auth'
        $env:AUTH_TEST_DB_USERNAME = 'ecommerce'
        $password = $env:POSTGRES_PASSWORD
        if (-not $password -and (Test-Path -LiteralPath .env)) {
            foreach ($line in Get-Content -LiteralPath .env) {
                if ($line -match '^\s*POSTGRES_PASSWORD\s*=(.*)$') { $password = $matches[1].Trim() }
            }
        }
        if (-not $password) { throw 'Provide AUTH_TEST_DB_* credentials or a local POSTGRES_PASSWORD. Values are never printed.' }
        $env:AUTH_TEST_DB_PASSWORD = $password
        $password = $null
    }
    if (-not $env:AUTH_TEST_DB_USERNAME -or -not $env:AUTH_TEST_DB_PASSWORD) { throw 'AUTH_TEST_DB_USERNAME/PASSWORD are required.' }
    if (-not $env:BUSINESS_TEST_DB_URL) {
        $env:BUSINESS_TEST_DB_URL = $env:AUTH_TEST_DB_URL
        $env:BUSINESS_TEST_DB_USERNAME = $env:AUTH_TEST_DB_USERNAME
        $env:BUSINESS_TEST_DB_PASSWORD = $env:AUTH_TEST_DB_PASSWORD
    }
    if (-not $env:BUSINESS_TEST_DB_USERNAME -or -not $env:BUSINESS_TEST_DB_PASSWORD) { throw 'BUSINESS_TEST_DB_USERNAME/PASSWORD are required.' }
    $null = docker image inspect redis:7.4-alpine
    if ($LASTEXITCODE -ne 0) { throw 'Redis test image missing. Run docker pull redis:7.4-alpine first.' }
    $containerId = (docker run -d --rm --name $containerName --label neora.task=http-security-tests -p 127.0.0.1::6379 redis:7.4-alpine redis-server --appendonly no --save '')
    if ($LASTEXITCODE -ne 0 -or $containerId -notmatch '^[a-f0-9]{64}$') { throw 'Cannot create isolated test Redis.' }
    $mapping = docker port $containerId 6379/tcp
    if ($LASTEXITCODE -ne 0 -or $mapping -notmatch '^127\.0\.0\.1:(\d+)$') { throw 'Test Redis must bind loopback only.' }
    $env:GUARD_REDIS_TEST_PORT = $matches[1]
    $ready = $false
    for ($attempt = 0; $attempt -lt 20; $attempt++) {
        $pong = docker exec $containerId redis-cli ping
        if ($LASTEXITCODE -eq 0 -and $pong -eq 'PONG') { $ready = $true; break }
        Start-Sleep -Milliseconds 100
    }
    if (-not $ready) { throw 'Test Redis is not ready.' }
    # Always execute against this fresh Redis and new disposable databases,
    # even if Gradle has cached reports from a previous successful run.
    & .\gradlew.bat :http-guard:test :gateway-service:test :auth-service:test --rerun-tasks --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'HTTP security tests failed.' }
    $tests = 0
    foreach ($module in @('http-guard', 'gateway-service', 'auth-service')) {
        foreach ($file in Get-ChildItem -LiteralPath "$module/build/test-results/test" -Filter 'TEST-*.xml') {
            [xml]$report = Get-Content -LiteralPath $file.FullName
            if ([int]$report.testsuite.skipped -or [int]$report.testsuite.failures -or [int]$report.testsuite.errors) {
                throw "Skipped/failed security tests: $($report.testsuite.name)"
            }
            $tests += [int]$report.testsuite.tests
        }
    }
    Write-Output "PASS: $tests tests; zero skipped/failed. Only disposable databases and Redis were used."
} finally {
    try {
        if ($containerId -match '^[a-f0-9]{64}$') {
            $label = docker inspect --format '{{index .Config.Labels "neora.task"}}' $containerId
            $actualName = docker inspect --format '{{.Name}}' $containerId
            if ($LASTEXITCODE -ne 0 -or $label -ne 'http-security-tests' -or $actualName -ne "/$containerName") {
                throw 'Container identity changed; refusing cleanup.'
            }
            $null = docker stop --time 2 $containerId
            if ($LASTEXITCODE -ne 0) { throw 'Could not stop the isolated Redis; inspect its exact ID.' }
        }
    } finally {
        foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $saved[$name], 'Process') }
        Pop-Location
    }
}
