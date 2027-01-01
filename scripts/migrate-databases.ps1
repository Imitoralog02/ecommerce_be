param(
    [ValidateRange(1024, 64990)][int]$PortBase = 8180,
    [ValidateSet('auth', 'catalog', 'order', 'notification', 'customer', 'inventory', 'payment')]
    [string[]]$ServiceNames = @('auth', 'catalog', 'order', 'notification', 'customer', 'inventory', 'payment'),
    [ValidatePattern('^ecommerce_[a-z0-9_]*$')][string]$PostgresPrefix='ecommerce_',
    [string]$BackupDirectory
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$started = New-Object System.Collections.Generic.List[object]
$run = Get-Date -Format 'yyyyMMddHHmmss'
$logDirectory = Join-Path $root ".local-runtime\migration-$run"
$serviceOffsets = @{ auth = 1; catalog = 2; order = 4; notification = 5; customer = 6; inventory = 7; payment = 8 }
$services = [ordered]@{}
foreach ($serviceName in $ServiceNames) { $services[$serviceName] = $serviceOffsets[$serviceName] }
$savedEnvironment = @{}

function Set-TemporaryEnvironment([string]$Name, [string]$Value) {
    if (-not $savedEnvironment.ContainsKey($Name)) { $savedEnvironment[$Name] = [Environment]::GetEnvironmentVariable($Name, 'Process') }
    [Environment]::SetEnvironmentVariable($Name, $Value, 'Process')
}

Push-Location $root
try {
    . (Join-Path $PSScriptRoot 'postgres-tools.ps1')
    if ($BackupDirectory) {
        & (Join-Path $PSScriptRoot 'database.ps1') -Action Backup -Directory $BackupDirectory -PostgresPrefix $PostgresPrefix
    }
    if (Test-Path -LiteralPath .env) {
        foreach ($line in Get-Content -LiteralPath .env) {
            if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$' -and
                $null -eq [Environment]::GetEnvironmentVariable($matches[1], 'Process')) {
                Set-TemporaryEnvironment $matches[1] $matches[2].Trim()
            }
        }
    }
    $java = Join-Path $env:JAVA_HOME 'bin\java.exe'
    if (-not (Test-Path -LiteralPath $java)) { throw 'Set JAVA_HOME to the Java 21 installation.' }
    $catalogDb=$PostgresPrefix+'catalog'
    if(Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$catalogDb'") {
        if((Invoke-PostgresSql $catalogDb "SELECT to_regclass('inventory.inventory_variants') IS NOT NULL") -eq 't' -and
           (Invoke-PostgresSql $catalogDb 'SELECT count(*) FROM inventory.inventory_variants') -ne '0') {
            throw 'Existing stock requires scripts/split-inventory-payment.ps1 with a verified backup; no new database was initialized'
        }
    }
    & (Join-Path $PSScriptRoot 'database.ps1') -Action Initialize -PostgresPrefix $PostgresPrefix
    foreach ($service in $services.Keys) {
        $port = $PortBase + $services[$service]
        if (Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) { throw "Port $port is already in use." }
        $jar = Join-Path $root "$service-service\build\libs\$service-service-0.1.0-SNAPSHOT.jar"
        if (-not (Test-Path -LiteralPath $jar)) { throw 'Build service JARs before preparing schemas.' }
    }
    New-Item -ItemType Directory -Path $logDirectory -Force | Out-Null
    Set-TemporaryEnvironment 'INVENTORY_DEMO_SEED_QUANTITY' '0'
    Set-TemporaryEnvironment 'APP_WORKERS_ENABLED' 'false'
    foreach ($service in @('auth','catalog','order','notification','customer','inventory','payment')) {
        Set-TemporaryEnvironment ($service.ToUpperInvariant()+'_DB_URL') "jdbc:postgresql://127.0.0.1:5433/$PostgresPrefix$service"
    }
    Set-TemporaryEnvironment 'FLASH_SALE_DEMO_SEED' 'false'
    Set-TemporaryEnvironment 'PROMOTION_DEMO_SEED' 'false'
    Set-TemporaryEnvironment 'CATALOG_DEMO_SEED' 'false'
    Set-TemporaryEnvironment 'SEPAY_SANDBOX_ENABLED' 'false'
    Set-TemporaryEnvironment 'AUTH_CLEANUP_ENABLED' 'false'
    Set-TemporaryEnvironment 'ADMIN_BOOTSTRAP_EMAIL' ''
    Set-TemporaryEnvironment 'ADMIN_BOOTSTRAP_PASSWORD' ''
    Set-TemporaryEnvironment 'ORDER_INVENTORY_POLL_MS' '86400000'
    Set-TemporaryEnvironment 'ORDER_OUTBOX_POLL_MS' '86400000'
    Set-TemporaryEnvironment 'PROMOTION_RECONCILE_MS' '86400000'
    # Apply schema changes without consuming events or starting background data work.
    Set-TemporaryEnvironment 'SPRING_KAFKA_LISTENER_AUTO_STARTUP' 'false'
    foreach ($service in $services.Keys) {
        Set-TemporaryEnvironment 'PORT' ([string]($PortBase + $services[$service]))
        $jar = Join-Path $root "$service-service\build\libs\$service-service-0.1.0-SNAPSHOT.jar"
        $process = Start-Process -FilePath $java -ArgumentList @('-jar', $jar) -WorkingDirectory $root `
            -RedirectStandardOutput (Join-Path $logDirectory "$service.out.log") `
            -RedirectStandardError (Join-Path $logDirectory "$service.err.log") -WindowStyle Hidden -PassThru
        $started.Add($process)
    }
    $deadline = (Get-Date).AddSeconds(120)
    do {
        $ready = 0
        foreach ($service in $services.Keys) {
            try {
                $health = Invoke-RestMethod -Uri "http://127.0.0.1:$($PortBase + $services[$service])/actuator/health" -TimeoutSec 2
                if ($health.status -eq 'UP') { $ready++ }
            } catch { }
        }
        if ($ready -eq $services.Count) { break }
        foreach ($process in $started) {
            $process.Refresh()
            if ($process.HasExited) { throw "Schema preparation process exited. Logs: $logDirectory" }
        }
        Start-Sleep -Seconds 1
    } while ((Get-Date) -lt $deadline)
    if ($ready -ne $services.Count) { throw "Schema preparation timed out. Logs: $logDirectory" }
    Write-Output "POSTGRESQL SCHEMAS READY (Flyway); temporary processes will stop. Logs: $logDirectory"
} finally {
    foreach ($process in $started) {
        $process.Refresh()
        if (-not $process.HasExited) { Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue }
    }
    foreach ($name in $savedEnvironment.Keys) {
        if($null -eq $savedEnvironment[$name]) { Remove-Item -LiteralPath "Env:$name" -ErrorAction SilentlyContinue }
        else { [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process') }
    }
    Pop-Location
}
