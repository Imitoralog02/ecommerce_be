param(
    [string]$BaseUrl,
    [ValidatePattern('^ecommerce_it_[A-Za-z0-9_]+_(catalog|inventory)$')][string]$CatalogDatabase,
    [string]$ProxyLog
)

$ErrorActionPreference = 'Stop'
if ($BaseUrl -notmatch '^http://(127\.0\.0\.1|localhost):\d+/api/v1/?$') {
    throw 'Lease smoke test chỉ chạy qua Gateway trên máy local.'
}
$BaseUrl = $BaseUrl.TrimEnd('/')
$root = Split-Path $PSScriptRoot -Parent
$recovery = & (Join-Path $PSScriptRoot 'smoke-worker-recovery.ps1') `
    -BaseUrl $BaseUrl -Stage Create -CatalogDatabase $CatalogDatabase
$auth = @{ Authorization = "Bearer $($recovery.accessToken)" }
$orderId = $recovery.orderId

$deadline = (Get-Date).AddSeconds(60)
do {
    $order = Invoke-RestMethod -Uri "$BaseUrl/orders/$orderId" -Headers $auth -TimeoutSec 10
    if ($order.status -eq 'CONFIRMED' -and $order.inventoryState -eq 'RESERVED') { break }
    Start-Sleep -Seconds 1
} while ((Get-Date) -lt $deadline)
if ($order.status -ne 'CONFIRMED' -or $order.inventoryState -ne 'RESERVED') {
    throw "Instance thứ hai không xác nhận đơn sau khi lease hết hạn: $($order.status)/$($order.inventoryState)."
}
$proxyText = Get-Content -LiteralPath $ProxyLog -Raw -ErrorAction SilentlyContinue
if ($proxyText -notmatch 'LEASE_PROXY_FIRST_RESERVED' -or
    $proxyText -notmatch 'LEASE_PROXY_REPLAY_RESPONSE' -or
    $proxyText -match 'LEASE_PROXY_FIRST_RESPONSE') {
    throw 'Đơn chưa được xác nhận bởi worker thứ hai trước khi phản hồi đầu tiên trở về.'
}

$deadline = (Get-Date).AddSeconds(30)
do {
    $proxyText = Get-Content -LiteralPath $ProxyLog -Raw -ErrorAction SilentlyContinue
    if ($proxyText -match 'LEASE_PROXY_FIRST_RESPONSE' -and $proxyText -match 'LEASE_PROXY_REPLAY_RESPONSE') { break }
    Start-Sleep -Seconds 1
} while ((Get-Date) -lt $deadline)
if ($proxyText -notmatch 'LEASE_PROXY_FIRST_RESPONSE') {
    throw 'Proxy không ghi nhận đủ phản hồi trễ và lần giữ hàng thứ hai.'
}

$confirmed = Invoke-RestMethod -Uri "$BaseUrl/orders/$orderId" -Headers $auth -TimeoutSec 10
if ($confirmed.status -ne 'CONFIRMED' -or $confirmed.inventoryState -ne 'RESERVED') {
    throw 'Worker cũ đã ghi đè kết quả của worker mới.'
}
$stockQuery = "SELECT available FROM inventory.inventory_variants WHERE id = '$($recovery.variantId)'"
$query = "SELECT COUNT(*) FROM inventory.inventory_reservations WHERE order_id = '$orderId'"
Push-Location $root
try {
    $stock = docker compose exec -T postgres psql -X -v ON_ERROR_STOP=1 -U ecommerce -d $CatalogDatabase -Atc $stockQuery
    if ($LASTEXITCODE -ne 0 -or [int]($stock | Select-Object -Last 1) -ne ([int]$recovery.startingAvailable - 1)) {
        throw "Tồn kho sau khi lease hết hạn không đúng: $stock."
    }
    $reservationCount = docker compose exec -T postgres psql -X -v ON_ERROR_STOP=1 -U ecommerce -d $CatalogDatabase -Atc $query
    if ($LASTEXITCODE -ne 0 -or [int]($reservationCount | Select-Object -Last 1) -ne 1) {
        throw 'Catalog không giữ đúng một reservation cho đơn.'
    }
} finally {
    Pop-Location
}

$deadline = (Get-Date).AddSeconds(30)
do {
    [object[]]$notices = Invoke-RestMethod -Uri "$BaseUrl/notifications" -Headers $auth -TimeoutSec 10
    $created = @($notices | Where-Object { $_.referenceId -eq $orderId -and $_.type -eq 'ORDER_CREATED' })
    if ($created.Count -gt 0) { break }
    Start-Sleep -Seconds 1
} while ((Get-Date) -lt $deadline)
if ($created.Count -ne 1) { throw 'Đơn xử lý lại không có đúng một thông báo tạo đơn.' }
Write-Output 'PASS lease overrun: second worker confirmed, stale worker fenced, stock reserved once'
