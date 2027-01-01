param(
    [ValidateRange(1024, 64992)][int]$PortBase = 8280,
    [switch]$MultiInstance,
    [switch]$FailureRecovery,
    [switch]$LeaseOverrun,
    [switch]$KeepData
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$runId = (Get-Date -Format 'yyyyMMddHHmmss') + [guid]::NewGuid().ToString('N').Substring(0, 6)
$prefix = "ecommerce_it_$runId"
$logDirectory = Join-Path $root ".local-runtime\integration-$runId"
. (Join-Path $PSScriptRoot 'service-layout.ps1')
$serviceNames = @((Get-ServiceLayout)|ForEach-Object name)
$lastOffset = if ($MultiInstance -or $LeaseOverrun) { 9 } else { 8 }
$lastPortOffset = if ($LeaseOverrun) { 10 } else { $lastOffset }
$started = New-Object System.Collections.Generic.List[object]
$createdDatabases = [Collections.Generic.List[object]]::new()
$fixtureContainers=[Collections.Generic.List[object]]::new()
$originalTestEnvironment=[Environment]::GetEnvironmentVariables('Process')
$java=Join-Path $env:JAVA_HOME 'bin/java.exe'
if(-not(Test-Path -LiteralPath $java)){throw 'JAVA_HOME must select JDK21'}

if (($MultiInstance -and $FailureRecovery) -or ($LeaseOverrun -and ($MultiInstance -or $FailureRecovery))) {
    throw 'Chạy MultiInstance, FailureRecovery và LeaseOverrun trong các lần riêng.'
}

Push-Location $root
try {
    foreach ($service in @('postgres', 'redis', 'kafka', 'mailpit')) {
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
    if ([string]::IsNullOrWhiteSpace($env:POSTGRES_PASSWORD)) {
        $envFile = Join-Path $root '.env'
        if (Test-Path -LiteralPath $envFile) {
            foreach ($line in Get-Content -LiteralPath $envFile) {
                if ($line -match '^\s*POSTGRES_PASSWORD\s*=(.*)$') {
                    $env:POSTGRES_PASSWORD = $matches[1].Trim()
                }
            }
        }
    }
    if ([string]::IsNullOrWhiteSpace($env:POSTGRES_PASSWORD)) { throw 'Can POSTGRES_PASSWORD trong .env hoac terminal.' }
    foreach ($databaseService in @('auth', 'catalog', 'order', 'customer', 'notification', 'inventory', 'payment')) {
        docker compose exec -T postgres createdb -U ecommerce "${prefix}_$databaseService"
        if ($LASTEXITCODE -ne 0) { throw "Khong tao duoc PostgreSQL database kiem thu $databaseService." }
        $name = "${prefix}_$databaseService"
        $oid = docker compose exec -T postgres psql -X -q -w -U ecommerce -d postgres -Atc "SELECT oid FROM pg_database WHERE datname='$name';"
        if ($LASTEXITCODE -ne 0 -or -not $oid) { throw 'Cannot track test database identity.' }
        $createdDatabases.Add([PSCustomObject]@{Name=$name; Oid=[string]$oid; Service=$databaseService})
    }
    $env:AUTH_DB_URL = "jdbc:postgresql://127.0.0.1:5433/${prefix}_auth"
    $env:AUTH_DB_USERNAME = 'ecommerce'
    $env:CATALOG_DB_URL = "jdbc:postgresql://127.0.0.1:5433/${prefix}_catalog"
    $env:CATALOG_DB_USERNAME = 'ecommerce'
    $env:ORDER_DB_URL = "jdbc:postgresql://127.0.0.1:5433/${prefix}_order"
    $env:ORDER_DB_USERNAME = 'ecommerce'
    $env:CUSTOMER_DB_URL = "jdbc:postgresql://127.0.0.1:5433/${prefix}_customer"
    $env:CUSTOMER_DB_USERNAME = 'ecommerce'
    $env:INVENTORY_DB_URL="jdbc:postgresql://127.0.0.1:5433/${prefix}_inventory"
    $env:PAYMENT_DB_URL="jdbc:postgresql://127.0.0.1:5433/${prefix}_payment"
    $env:INVENTORY_URL="http://127.0.0.1:$($PortBase+7)"
    $env:PAYMENT_URL="http://127.0.0.1:$($PortBase+8)"
    $env:PAYMENT_TOPIC="payment.lifecycle.it.$runId"
    $env:PAYMENT_GROUP="order-payment.it.$runId"
    $env:PAYMENT_ORDER_GROUP="payment-order.it.$runId"
    $env:SEPAY_SANDBOX_ENABLED='true'
    $env:SEPAY_ENABLED='true'
    $env:SEPAY_ENVIRONMENT='sandbox'
    $env:SEPAY_PRODUCTION_MERCHANT_ID=''
    $env:SEPAY_PRODUCTION_SECRET_KEY=''
    $env:SEPAY_PRODUCTION_IPN_SECRET=''
    $env:SEPAY_MERCHANT_ID='TEST_FIXTURE'
    $env:SEPAY_SECRET_KEY='spsk_test_isolated-fixture-not-a-real-merchant'
    $env:SEPAY_IPN_SECRET=[guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N')
    $env:SEPAY_PUBLIC_BASE_URL='https://fixture.example.invalid'
    $env:SEPAY_RECONCILIATION_ENABLED='false'
    $env:CATALOG_DEMO_SEED = 'true'
    $env:FLASH_SALE_DEMO_SEED = 'true'
    $env:PROMOTION_DEMO_SEED = 'true'
    $env:NOTIFICATION_DB_URL = "jdbc:postgresql://127.0.0.1:5433/${prefix}_notification"
    $env:NOTIFICATION_DB_USERNAME = 'ecommerce'
    # These services own disposable fixture databases; HTTP limiter acceptance
    # has a separate Redis-backed suite. Strict production profiles reject false.
    $env:AUTH_RATE_LIMIT_ENABLED = 'false'
    $env:REDIS_HOST = '127.0.0.1'
    foreach($fixture in @(@{kind='redis';image='redis:7.4-alpine';ports=@('6379')},@{kind='mailpit';image='axllent/mailpit:v1.27.4';ports=@('1025','8025')})){
        $name="neora-it-$($fixture.kind)-$runId"
        $arguments=@('run','-d','--name',$name,'--label',"neora.integration.run=$runId")
        foreach($port in $fixture.ports){$arguments+=@('-p',"127.0.0.1::$port")}
        $arguments+=$fixture.image
        $cid=(& docker @arguments).Trim()
        if($LASTEXITCODE -ne 0 -or $cid -notmatch '^[a-f0-9]{64}$'){throw 'Cannot create owned integration container'}
        $fixtureContainers.Add(@{id=$cid;name=$name;kind=$fixture.kind})
        foreach($port in $fixture.ports){
            $binding=(& docker port $cid "$port/tcp").Trim()
            if($LASTEXITCODE -ne 0 -or $binding -notmatch '^127\.0\.0\.1:(\d+)$'){throw 'Fixture port must bind loopback'}
            if($port -eq '6379'){$env:REDIS_PORT=$matches[1]}
            if($port -eq '1025'){$env:MAIL_HOST='127.0.0.1';$env:MAIL_PORT=$matches[1]}
            if($port -eq '8025'){$fixtureMailpitUrl="http://127.0.0.1:$($matches[1])"}
        }
    }
    $env:KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:9092'
    $env:ORDER_TOPIC = "order.lifecycle.it.$runId"
    $env:NOTIFICATION_GROUP = "notification.it.$runId"
    $env:ORDER_INVENTORY_POLL_MS = '1000'
    $env:ORDER_OUTBOX_POLL_MS = '1000'
    if ($LeaseOverrun) { $env:APP_HTTP_READ_TIMEOUT = '45s' }
    $env:INVENTORY_DEMO_SEED_QUANTITY = '10'
    $env:AUTH_URL = "http://127.0.0.1:$($PortBase + 1)"
    $env:CATALOG_URL = "http://127.0.0.1:$($PortBase + 2)"
    $env:CART_URL = "http://127.0.0.1:$($PortBase + 3)"
    $env:ORDER_URL = "http://127.0.0.1:$($PortBase + 4)"
    $env:NOTIFICATION_URL = "http://127.0.0.1:$($PortBase + 5)"
    $env:CUSTOMER_URL = "http://127.0.0.1:$($PortBase + 6)"

    if ($LeaseOverrun) {
        $proxySource = Join-Path $root 'scripts\LeaseProxy.java'
        $proxy = Start-Process -FilePath $java `
            -ArgumentList @($proxySource, [string]($PortBase + 10), [string]($PortBase + 7), '40000') `
            -WorkingDirectory $root `
            -RedirectStandardOutput (Join-Path $logDirectory 'lease-proxy.out.log') `
            -RedirectStandardError (Join-Path $logDirectory 'lease-proxy.err.log') `
            -WindowStyle Hidden -PassThru
        $started.Add($proxy)
    }

    foreach ($offset in @(1, 2, 7, 3, 4, 8, 5, 6, 0)) {
        $service = $serviceNames[$offset]
        $env:PORT = [string]($PortBase + $offset)
        if ($FailureRecovery -and $service -eq 'order') {
            $env:INVENTORY_URL = 'http://127.0.0.1:1'
            $env:KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:1'
        }
        if ($LeaseOverrun -and $service -eq 'order') {
            $env:INVENTORY_URL = "http://127.0.0.1:$($PortBase + 10)"
        }
        $jar = Join-Path $root "$service-service\build\libs\$service-service-0.1.0-SNAPSHOT.jar"
        $stdout = Join-Path $logDirectory "$service.out.log"
        $stderr = Join-Path $logDirectory "$service.err.log"
        $process = Start-Process -FilePath $java -ArgumentList @('-jar', $jar) -WorkingDirectory $root `
            -RedirectStandardOutput $stdout -RedirectStandardError $stderr -WindowStyle Hidden -PassThru
        $started.Add($process)
        if ($FailureRecovery -and $service -eq 'order') {
            $env:INVENTORY_URL = "http://127.0.0.1:$($PortBase + 7)"
            $env:KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:9092'
        }
        if ($LeaseOverrun -and $service -eq 'order') {
            $env:INVENTORY_URL = "http://127.0.0.1:$($PortBase + 7)"
        }
    }
    if ($MultiInstance -or $LeaseOverrun) {
        $env:PORT = [string]($PortBase + 9)
        if ($LeaseOverrun) { $env:INVENTORY_URL = "http://127.0.0.1:$($PortBase + 10)" }
        $jar = Join-Path $root 'order-service\build\libs\order-service-0.1.0-SNAPSHOT.jar'
        $process = Start-Process -FilePath $java -ArgumentList @('-jar', $jar) -WorkingDirectory $root `
            -RedirectStandardOutput (Join-Path $logDirectory 'order-second.out.log') `
            -RedirectStandardError (Join-Path $logDirectory 'order-second.err.log') `
            -WindowStyle Hidden -PassThru
        $started.Add($process)
        if ($LeaseOverrun) { $env:INVENTORY_URL = "http://127.0.0.1:$($PortBase + 7)" }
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
    Invoke-RestMethod -Method POST -Uri "http://127.0.0.1:$($PortBase+7)/internal/inventory/demo-seed" -Headers @{'X-Internal-Api-Key'=$env:INTERNAL_API_KEY} | Out-Null
    Write-Output "INTEGRATION START run=$runId ports=$PortBase..$($PortBase + $lastOffset)"
    & (Join-Path $PSScriptRoot 'check-order-cart-index.ps1') `
        -Database "${prefix}_order" -ExerciseIndex
    & (Join-Path $PSScriptRoot 'smoke-flash-sale-quota.ps1') `
        -BaseUrl "http://127.0.0.1:$PortBase/api/v1" `
        -CatalogPort ($PortBase + 7) -CatalogDatabase "${prefix}_inventory" -InternalKey $env:INTERNAL_API_KEY
    if ($LeaseOverrun) {
        $proxyHealth = Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:$($PortBase + 10)/health" -TimeoutSec 5
        if ([int]$proxyHealth.StatusCode -ne 204) { throw 'Proxy lease chưa sẵn sàng.' }
        & (Join-Path $PSScriptRoot 'smoke-lease-overrun.ps1') `
            -BaseUrl "http://127.0.0.1:$PortBase/api/v1" `
            -CatalogDatabase "${prefix}_inventory" `
            -ProxyLog (Join-Path $logDirectory 'lease-proxy.out.log')
    }
    if ($FailureRecovery) {
        $recovery = & (Join-Path $PSScriptRoot 'smoke-worker-recovery.ps1') `
            -BaseUrl "http://127.0.0.1:$PortBase/api/v1" -Stage Create `
            -CatalogDatabase "${prefix}_inventory"
        $oldOrder = $started[4]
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
        $restarted = Start-Process -FilePath $java -ArgumentList @('-jar', $jar) -WorkingDirectory $root `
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
    & (Join-Path $PSScriptRoot 'smoke-password-reset.ps1') -BaseUrl "http://127.0.0.1:$PortBase/api/v1" -MailpitUrl $fixtureMailpitUrl
    & (Join-Path $PSScriptRoot 'smoke-online-payment.ps1') -BaseUrl "http://127.0.0.1:$PortBase/api/v1" -OrderDatabase "${prefix}_order" -PaymentDatabase "${prefix}_payment"
    & (Join-Path $PSScriptRoot 'smoke-delivery.ps1') `
        -BaseUrl "http://127.0.0.1:$PortBase/api/v1" `
        -AuthDatabase "${prefix}_auth" -CatalogDatabase "${prefix}_inventory" -CatalogPort ($PortBase + 7)
    & (Join-Path $PSScriptRoot 'database.ps1') -Action Check -PostgresPrefix "${prefix}_"
    Write-Output "INTEGRATION PASSED PostgreSQL=${prefix}_{auth,catalog,order,customer,notification,inventory,payment} logs=$logDirectory"
} catch {
    $integrationFailure=$_
    # Capture only owned fixture lifecycle metadata before cleanup for diagnosis.
    if($createdDatabases.Count -eq 7){
        try {
            $sql="SELECT order_id,event_type,publish_required,published_at IS NOT NULL AS published,attempts,claimed_until,next_attempt_at FROM ordering.order_events ORDER BY order_id,sequence"
            docker compose exec -T postgres psql -X -w -U ecommerce -d "${prefix}_order" -c $sql *> (Join-Path $logDirectory 'failure-outbox.log')
            docker compose exec -T postgres psql -X -w -U ecommerce -d "${prefix}_notification" -c 'SELECT reference_id,type,count(*) FROM inbox.notifications GROUP BY 1,2 ORDER BY 1,2' *> (Join-Path $logDirectory 'failure-notices.log')
        }catch{}
    }
    throw $integrationFailure
} finally {
    try {
    foreach ($process in $started) {
        $process.Refresh()
        if (-not $process.HasExited) {
            Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
        }
    }
    if ($started.Count -gt 0) {
        foreach ($offset in 0..$lastOffset) {
            $port = $PortBase + $offset
            $service = if ($offset -eq 9) { 'order' } else { $serviceNames[$offset] }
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
            $owners = @(Get-NetTCPConnection -State Listen -LocalPort ($PortBase + 10) -ErrorAction SilentlyContinue |
                Select-Object -ExpandProperty OwningProcess -Unique)
            foreach ($ownerPid in $owners) {
                $processInfo = Get-CimInstance Win32_Process -Filter "ProcessId = $ownerPid"
                if ($null -ne $processInfo -and $processInfo.CommandLine -like '*LeaseProxy.java*') {
                    Stop-Process -Id $ownerPid -Force -ErrorAction Stop
                }
            }
        }
    }
    if (-not $KeepData -and $createdDatabases.Count) {
        foreach ($target in $createdDatabases) {
            if ($target.Name -cne "${prefix}_$($target.Service)" -or $target.Name -notmatch '^ecommerce_it_[a-z0-9]+_(auth|catalog|order|customer|notification|inventory|payment)$') { throw 'Unrecognized cleanup target.' }
            $oid = docker compose exec -T postgres psql -X -q -w -U ecommerce -d postgres -Atc "SELECT oid FROM pg_database WHERE datname='$($target.Name)';"
            if ($LASTEXITCODE -ne 0 -or [string]$oid -cne $target.Oid) { throw 'Test database identity changed; cleanup stopped.' }
            docker compose exec -T postgres dropdb -w -U ecommerce --force $target.Name
            if ($LASTEXITCODE -ne 0) { throw 'Cannot remove test database.' }
        }
        Write-Output "CLEANED $($createdDatabases.Count) tracked integration databases and their test carts."
    }
    foreach($fixture in $fixtureContainers){
        $found=(& docker inspect $fixture.id|ConvertFrom-Json)[0]
        if($LASTEXITCODE -ne 0 -or $found.Id -cne $fixture.id -or $found.Config.Labels.'neora.integration.run' -cne $runId){throw 'Fixture container identity changed'}
        & docker rm -f -v $fixture.id | Out-Null
        if($LASTEXITCODE -ne 0){throw 'Cannot clean owned fixture container'}
    }
    } finally {
        foreach($name in @([Environment]::GetEnvironmentVariables('Process').Keys)){if(-not $originalTestEnvironment.Contains($name)){[Environment]::SetEnvironmentVariable($name,$null,'Process')}}
        foreach($name in $originalTestEnvironment.Keys){[Environment]::SetEnvironmentVariable($name,$originalTestEnvironment[$name],'Process')}
        Pop-Location
    }

}
