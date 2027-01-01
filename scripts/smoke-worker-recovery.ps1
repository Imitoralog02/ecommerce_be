param(
    [ValidateSet('Create', 'Verify')][string]$Stage,
    [string]$BaseUrl,
    [string]$OrderId,
    [string]$AccessToken,
    [ValidatePattern('^ecommerce_it_[A-Za-z0-9_]+_(catalog|inventory)$')][string]$CatalogDatabase
)

$ErrorActionPreference = 'Stop'
if ($BaseUrl -notmatch '^http://(127\.0\.0\.1|localhost):\d+/api/v1/?$') {
    throw 'Recovery smoke test chỉ chạy qua Gateway trên máy local.'
}
$BaseUrl = $BaseUrl.TrimEnd('/')

function Invoke-Api {
    param([string]$Method, [string]$Path, [object]$Body, [hashtable]$Headers = @{})
    $request = @{ Method = $Method; Uri = "$BaseUrl$Path"; Headers = $Headers;
        TimeoutSec = 25; ErrorAction = 'Stop' }
    if ($null -ne $Body) {
        $request.ContentType = 'application/json'
        $request.Body = ConvertTo-Json -InputObject $Body -Depth 10 -Compress
    }
    Invoke-RestMethod @request
}

if ($Stage -eq 'Create') {
    $suffix = [guid]::NewGuid().ToString('N').Substring(0, 12)
    $session = Invoke-Api POST '/auth/register' @{
        email = "it.recovery.$suffix@example.test"
        password = 'Integration123!'
        fullName = 'Recovery Customer'
    }
    $auth = @{ Authorization = "Bearer $($session.accessToken)" }
    $catalog = Invoke-Api GET '/products?page=0&size=20' $null
    $product = @($catalog.content | Where-Object { $_.id -eq 'prod_dress_wrap' })[0]
    if ($null -eq $product) { throw 'Không tìm thấy sản phẩm để kiểm thử phục hồi.' }
    $size = $product.availableSizes[0]
    $color = @($product.colorNames | Where-Object { $_ -cmatch '^[\x00-\x7F]+$' })[0]
    if ($null -eq $color) { throw 'Không tìm thấy màu ASCII cho PowerShell kiểm thử.' }
    $variantId = $null
    $startingAvailable = $null
    if ($CatalogDatabase) {
        $variantKey = $product.id + [char]0 + $size + [char]0 + $color
        $sha = [System.Security.Cryptography.SHA256]::Create()
        try {
            $digest = $sha.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($variantKey))
        } finally {
            $sha.Dispose()
        }
        $variantId = [BitConverter]::ToString($digest).Replace('-', '').ToLowerInvariant()
        $root = Split-Path $PSScriptRoot -Parent
        $query = "SELECT available FROM inventory.inventory_variants WHERE id = '$variantId'"
        Push-Location $root
        try {
            $stock = docker compose exec -T postgres psql -X -v ON_ERROR_STOP=1 -U ecommerce -d $CatalogDatabase -Atc $query
            if ($LASTEXITCODE -ne 0) { throw 'Không đọc được tồn kho kiểm thử.' }
            $startingAvailable = [int]($stock | Select-Object -Last 1)
        } finally {
            Pop-Location
        }
        if ($startingAvailable -lt 2) { throw 'Không đủ tồn kho để kiểm thử phục hồi.' }
    }
    $cart = Invoke-Api POST '/cart/items' @{
        productId = $product.id
        selectedSize = $size
        selectedColor = $color
        quantity = 1
    } $auth
    $headers = @{ Authorization = $auth.Authorization; 'Idempotency-Key' = [guid]::NewGuid().ToString('N') }
    $order = Invoke-Api POST '/orders' @{
        shippingType = 'STANDARD'
        paymentType = 'CASH_ON_DELIVERY'
        recipientName = 'Recovery Customer'
        phone = '0901234567'
        addressLine = '1 Integration Street, Ho Chi Minh City'
        expectedCartItems = @(@{ id = $cart.items[0].id; quantity = 1 })
    } $headers
    Start-Sleep -Seconds 4
    $pending = Invoke-Api GET "/orders/$($order.id)" $null $auth
    if ($pending.status -ne 'PENDING' -or $pending.inventoryState -ne 'PENDING') {
        throw "Đơn không còn PENDING khi Catalog mất kết nối: $($pending.status)/$($pending.inventoryState)."
    }
    Write-Output ([pscustomobject]@{ orderId = $order.id; accessToken = $session.accessToken;
        productId = $product.id; size = $size; color = $color;
        variantId = $variantId; startingAvailable = $startingAvailable })
    return
}

if ([string]::IsNullOrWhiteSpace($OrderId) -or [string]::IsNullOrWhiteSpace($AccessToken)) {
    throw 'Verify cần OrderId và AccessToken.'
}
$auth = @{ Authorization = "Bearer $AccessToken" }
$deadline = (Get-Date).AddSeconds(60)
do {
    $order = Invoke-Api GET "/orders/$OrderId" $null $auth
    if ($order.status -eq 'CONFIRMED' -and $order.inventoryState -eq 'RESERVED') { break }
    Start-Sleep -Seconds 1
} while ((Get-Date) -lt $deadline)
if ($order.status -ne 'CONFIRMED' -or $order.inventoryState -ne 'RESERVED') {
    throw "Order Service không phục hồi giữ hàng: $($order.status)/$($order.inventoryState)."
}

$deadline = (Get-Date).AddSeconds(60)
do {
    [object[]]$notices = Invoke-Api GET '/notifications' $null $auth
    $created = @($notices | Where-Object { $_.referenceId -eq $OrderId -and $_.type -eq 'ORDER_CREATED' })
    if ($created.Count -gt 0) { break }
    Start-Sleep -Seconds 1
} while ((Get-Date) -lt $deadline)
if ($created.Count -ne 1) { throw 'Kafka không lưu đúng một thông báo sau khi Order Service khởi động lại.' }
Write-Output 'PASS recovery: pending order confirmed and Kafka event delivered after restart'
