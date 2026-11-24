param(
    [ValidateRange(1024, 64992)][int]$PortBase = 8280,
    [switch]$MultiInstance,
    [switch]$FailureRecovery,
    [switch]$LeaseOverrun
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$runId = (Get-Date -Format 'yyyyMMddHHmmss') + [guid]::NewGuid().ToString('N').Substring(0, 6)
$prefix = "ecommerce_it_$runId"
$logDirectory = Join-Path $root ".local-runtime\integration-$runId"
$serviceNames = @('gateway', 'auth', 'catalog', 'cart', 'order', 'notification', 'customer')
$lastOffset = if ($MultiInstance -or $LeaseOverrun) { 7 } else { 6 }
$lastPortOffset = if ($LeaseOverrun) { 8 } else { $lastOffset }
$started = New-Object System.Collections.Generic.List[object]

if (($MultiInstance -and $FailureRecovery) -or ($LeaseOverrun -and ($MultiInstance -or $FailureRecovery))) {
    throw 'Chạy MultiInstance, FailureRecovery và LeaseOverrun trong các lần riêng.'
}

Push-Location $root
try {
    foreach ($service in @('mongodb', 'redis', 'kafka', 'mailpit')) {
        $health = docker compose ps --format json $service | ConvertFrom-Json
        if ($LASTEXITCODE -ne 0 -or $health.Health -ne 'healthy') {
            throw "Docker service $service chua healthy."
        }
    }
    foreach ($port in $PortBase..($PortBase + $lastPortOffset)) {
        if (Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) {
            throw "Cong $port da duoc process khac su dung."
        }
    }
    foreach ($service in $serviceNames) {
        $jar = Join-Path $root "$service-service\build\libs\$service-service-0.1.0-SNAPSHOT.jar"
        if (-not (Test-Path -LiteralPath $jar)) { throw "Chua build $jar. Chay .\gradlew.bat bootJar." }
    }
    New-Item -ItemType Directory -Path $logDirectory -Force | Out-Null

    $env:JWT_SECRET = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
    $env:INTERNAL_API_KEY = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
    $env:AUTH_MONGODB_URI = "mongodb://127.0.0.1:27018/${prefix}_auth"
    $env:CATALOG_MONGODB_URI = "mongodb://127.0.0.1:27018/${prefix}_catalog"
    $env:ORDER_MONGODB_URI = "mongodb://127.0.0.1:27018/${prefix}_order"
    $env:NOTIFICATION_MONGODB_URI = "mongodb://127.0.0.1:27018/${prefix}_notification"
    $env:CUSTOMER_MONGODB_URI = "mongodb://127.0.0.1:27018/${prefix}_customer"
    $env:REDIS_HOST = '127.0.0.1'
    $env:REDIS_PORT = '6379'
    $env:KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:9092'
    $env:ORDER_TOPIC = "order.lifecycle.it.$runId"
    $env:ORDER_INVENTORY_POLL_MS = '1000'
    $env:ORDER_OUTBOX_POLL_MS = '1000'
    if ($LeaseOverrun) { $env:APP_HTTP_READ_TIMEOUT = '45s' }
    $env:INVENTORY_DEMO_SEED_QUANTITY = '10'
    $env:CATALOG_SYNC_LEGACY_DEMO = 'false'
    $env:AUTH_URL = "http://127.0.0.1:$($PortBase + 1)"
    $env:CATALOG_URL = "http://127.0.0.1:$($PortBase + 2)"
    $env:CART_URL = "http://127.0.0.1:$($PortBase + 3)"
    $env:ORDER_URL = "http://127.0.0.1:$($PortBase + 4)"
    $env:NOTIFICATION_URL = "http://127.0.0.1:$($PortBase + 5)"
    $env:CUSTOMER_URL = "http://127.0.0.1:$($PortBase + 6)"

    if ($LeaseOverrun) {
        $proxySource = Join-Path $root 'scripts\LeaseProxy.java'
        $proxy = Start-Process -FilePath 'java' `
            -ArgumentList @($proxySource, [string]($PortBase + 8), [string]($PortBase + 2), '40000') `
            -WorkingDirectory $root `
            -RedirectStandardOutput (Join-Path $logDirectory 'lease-proxy.out.log') `
            -RedirectStandardError (Join-Path $logDirectory 'lease-proxy.err.log') `
            -WindowStyle Hidden -PassThru
        $started.Add($proxy)
    }

    foreach ($offset in @(1, 2, 3, 4, 5, 6, 0)) {
        $service = $serviceNames[$offset]
        $env:PORT = [string]($PortBase + $offset)
        if ($FailureRecovery -and $service -eq 'order') {
            $env:CATALOG_URL = 'http://127.0.0.1:1'
            $env:KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:1'
        }
        if ($LeaseOverrun -and $service -eq 'order') {
            $env:CATALOG_URL = "http://127.0.0.1:$($PortBase + 8)"
        }
        $jar = Join-Path $root "$service-service\build\libs\$service-service-0.1.0-SNAPSHOT.jar"
        $stdout = Join-Path $logDirectory "$service.out.log"
        $stderr = Join-Path $logDirectory "$service.err.log"
        $process = Start-Process -FilePath 'java' -ArgumentList @('-jar', $jar) -WorkingDirectory $root `
            -RedirectStandardOutput $stdout -RedirectStandardError $stderr -WindowStyle Hidden -PassThru
        $started.Add($process)
        if ($FailureRecovery -and $service -eq 'order') {
            $env:CATALOG_URL = "http://127.0.0.1:$($PortBase + 2)"
            $env:KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:9092'
        }
        if ($LeaseOverrun -and $service -eq 'order') {
            $env:CATALOG_URL = "http://127.0.0.1:$($PortBase + 2)"
        }
    }
    if ($MultiInstance -or $LeaseOverrun) {
        $env:PORT = [string]($PortBase + 7)
        if ($LeaseOverrun) { $env:CATALOG_URL = "http://127.0.0.1:$($PortBase + 8)" }
        $jar = Join-Path $root 'order-service\build\libs\order-service-0.1.0-SNAPSHOT.jar'
        $process = Start-Process -FilePath 'java' -ArgumentList @('-jar', $jar) -WorkingDirectory $root `
            -RedirectStandardOutput (Join-Path $logDirectory 'order-second.out.log') `
            -RedirectStandardError (Join-Path $logDirectory 'order-second.err.log') `
            -WindowStyle Hidden -PassThru
        $started.Add($process)
        if ($LeaseOverrun) { $env:CATALOG_URL = "http://127.0.0.1:$($PortBase + 2)" }
    }

    $deadline = (Get-Date).AddSeconds(180)
    do {
        $up = 0
        foreach ($port in $PortBase..($PortBase + $lastOffset)) {
            try {
                $health = Invoke-RestMethod -Uri "http://127.0.0.1:$port/actuator/health" -TimeoutSec 2
                if ($health.status -eq 'UP') { $up++ }
            } catch { }
        }
        if ($up -eq ($lastOffset + 1)) { break }
        foreach ($process in $started) {
            $process.Refresh()
            if ($process.HasExited) { throw "Service kiem thu PID $($process.Id) da thoat. Xem log tai $logDirectory." }
        }
        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)
    if ($up -ne ($lastOffset + 1)) {
        throw "Chi co $up/$($lastOffset + 1) service UP. Xem log tai $logDirectory."
    }
    Write-Output "INTEGRATION START run=$runId ports=$PortBase..$($PortBase + $lastOffset)"
    & (Join-Path $PSScriptRoot 'check-order-cart-index.ps1') `
        -Database "${prefix}_order" -ExerciseIndex
    & (Join-Path $PSScriptRoot 'smoke-flash-sale-quota.ps1') `
        -BaseUrl "http://127.0.0.1:$PortBase/api/v1" `
        -CatalogPort ($PortBase + 2) -CatalogDatabase "${prefix}_catalog" -InternalKey $env:INTERNAL_API_KEY
    if ($LeaseOverrun) {
        $proxyHealth = Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:$($PortBase + 8)/health" -TimeoutSec 5
        if ([int]$proxyHealth.StatusCode -ne 204) { throw 'Proxy lease chưa sẵn sàng.' }
        & (Join-Path $PSScriptRoot 'smoke-lease-overrun.ps1') `
            -BaseUrl "http://127.0.0.1:$PortBase/api/v1" `
            -CatalogDatabase "${prefix}_catalog" `
            -ProxyLog (Join-Path $logDirectory 'lease-proxy.out.log')
    }
    if ($FailureRecovery) {
        $recovery = & (Join-Path $PSScriptRoot 'smoke-worker-recovery.ps1') `
            -BaseUrl "http://127.0.0.1:$PortBase/api/v1" -Stage Create `
            -CatalogDatabase "${prefix}_catalog"
        $oldOrder = $started[3]
        Stop-Process -Id $oldOrder.Id -Force -ErrorAction SilentlyContinue
        $jar = Join-Path $root 'order-service\build\libs\order-service-0.1.0-SNAPSHOT.jar'
        $owners = @(Get-NetTCPConnection -State Listen -LocalPort ($PortBase + 4) -ErrorAction SilentlyContinue |
            Select-Object -ExpandProperty OwningProcess -Unique)
        foreach ($ownerPid in $owners) {
            $processInfo = Get-CimInstance Win32_Process -Filter "ProcessId = $ownerPid"
            if ($null -ne $processInfo -and $processInfo.CommandLine -like "*$jar*") {
                Stop-Process -Id $ownerPid -Force -ErrorAction Stop
            }
        }
        $env:PORT = [string]($PortBase + 4)
        $restarted = Start-Process -FilePath 'java' -ArgumentList @('-jar', $jar) -WorkingDirectory $root `
            -RedirectStandardOutput (Join-Path $logDirectory 'order-restarted.out.log') `
            -RedirectStandardError (Join-Path $logDirectory 'order-restarted.err.log') `
            -WindowStyle Hidden -PassThru
        $started.Add($restarted)
        $restartDeadline = (Get-Date).AddSeconds(60)
        $health = $null
        do {
            try {
                $health = Invoke-RestMethod -Uri "http://127.0.0.1:$($PortBase + 4)/actuator/health" -TimeoutSec 2
                if ($health.status -eq 'UP') { break }
            } catch { }
            Start-Sleep -Seconds 1
        } while ((Get-Date) -lt $restartDeadline)
        if ($health.status -ne 'UP') { throw 'Order Service không khởi động lại sau lỗi kết nối.' }
        & (Join-Path $PSScriptRoot 'smoke-worker-recovery.ps1') `
            -BaseUrl "http://127.0.0.1:$PortBase/api/v1" -Stage Verify `
            -OrderId $recovery.orderId -AccessToken $recovery.accessToken
    }
    & (Join-Path $PSScriptRoot 'smoke-api.ps1') -BaseUrl "http://127.0.0.1:$PortBase/api/v1" -CheckDemoPromotion -CheckDemoFlashSale
    & (Join-Path $PSScriptRoot 'smoke-password-reset.ps1') -BaseUrl "http://127.0.0.1:$PortBase/api/v1"
    & (Join-Path $PSScriptRoot 'smoke-delivery.ps1') `
        -BaseUrl "http://127.0.0.1:$PortBase/api/v1" `
        -AuthDatabase "${prefix}_auth" -CatalogDatabase "${prefix}_catalog" -CatalogPort ($PortBase + 2)
    Write-Output "INTEGRATION PASSED databases=${prefix}_{auth,catalog,order,notification,customer} logs=$logDirectory"
} finally {
    foreach ($process in $started) {
        $process.Refresh()
        if (-not $process.HasExited) {
            Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
        }
    }
    if ($started.Count -gt 0) {
        foreach ($offset in 0..$lastOffset) {
            $port = $PortBase + $offset
            $service = if ($offset -eq 7) { 'order' } else { $serviceNames[$offset] }
            $jar = Join-Path $root "$service-service\build\libs\$service-service-0.1.0-SNAPSHOT.jar"
            $owners = @(Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue |
                Select-Object -ExpandProperty OwningProcess -Unique)
            foreach ($ownerPid in $owners) {
                $processInfo = Get-CimInstance Win32_Process -Filter "ProcessId = $ownerPid"
                if ($null -ne $processInfo -and $processInfo.CommandLine -like "*$jar*") {
                    Stop-Process -Id $ownerPid -Force -ErrorAction Stop
                }
            }
        }
        if ($LeaseOverrun) {
            $owners = @(Get-NetTCPConnection -State Listen -LocalPort ($PortBase + 8) -ErrorAction SilentlyContinue |
                Select-Object -ExpandProperty OwningProcess -Unique)
            foreach ($ownerPid in $owners) {
                $processInfo = Get-CimInstance Win32_Process -Filter "ProcessId = $ownerPid"
                if ($null -ne $processInfo -and $processInfo.CommandLine -like '*LeaseProxy.java*') {
                    Stop-Process -Id $ownerPid -Force -ErrorAction Stop
                }
            }
        }
    }
    Pop-Location
}
