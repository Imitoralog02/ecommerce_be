param(
    [Parameter(Mandatory)][string]$BaseUrl,
    [Parameter(Mandatory)][ValidatePattern('^ecommerce_it_[a-z0-9]+_order$')][string]$OrderDatabase,
    [Parameter(Mandatory)][ValidatePattern('^ecommerce_it_[a-z0-9]+_payment$')][string]$PaymentDatabase
)
$ErrorActionPreference='Stop'
$uri=[Uri]$BaseUrl
if($uri.Scheme -ne 'http' -or $uri.Host -notin @('127.0.0.1','localhost') -or -not $env:SEPAY_IPN_SECRET){throw 'Only the owned local sandbox fixture is supported'}
. (Join-Path $PSScriptRoot 'postgres-tools.ps1')
$BaseUrl=$BaseUrl.TrimEnd('/')
function Api([string]$Method,[string]$Path,$Body,$Headers=@{}){
    $request=@{Method=$Method;Uri="$BaseUrl$Path";Headers=$Headers;TimeoutSec=20}
    if($null -ne $Body){$request.ContentType='application/json';$request.Body=ConvertTo-Json -InputObject $Body -Depth 12 -Compress}
    return Invoke-RestMethod @request
}
function Check([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
function Wait-State([string]$Id,[string]$Status,[string]$Stock){
    $deadline=[DateTime]::UtcNow.AddSeconds(50)
    do{
        $order=Api GET "/orders/$Id" $null $auth
        if($order.status -eq $Status -and $order.inventoryState -eq $Stock){return $order}
        Start-Sleep -Milliseconds 400
    }while([DateTime]::UtcNow -lt $deadline)
    throw "Online order did not reach $Status/$Stock"
}
$suffix=[Guid]::NewGuid().ToString('N')
$account=Api POST '/auth/register' @{fullName='Sandbox fixture';email="online+$suffix@example.test";password='SandboxFixture123!'}
$auth=@{Authorization="Bearer $($account.accessToken)"}
$methods=Api GET '/payments/methods' $null
Check ($methods.cod -and $methods.sepaySandbox) 'Fixture methods not enabled'
$products=Api GET '/products?page=0&size=20' $null
$product=@($products.content|Where-Object {-not $_.flashSaleId})[0]
if(-not $product){$product=$products.content[0]}
$size=$product.availableSizes[0];$color=$product.colorNames[0]
$availability="/products/$($product.id)/availability?size=$([Uri]::EscapeDataString($size))&color=$([Uri]::EscapeDataString($color))"
$stockBefore=(Api GET $availability $null).available
function New-OnlineOrder {
    $cart=Api POST '/cart/items' @{productId=$product.id;selectedSize=$size;selectedColor=$color;quantity=1} $auth
    $quote=Api POST '/orders/quote' @{shippingType='STANDARD'} $auth
    $body=@{shippingType='STANDARD';paymentType='SEPAY_SANDBOX';recipientName='Fixture';phone='0901234567';addressLine='Fixture street';quoteFingerprint=$quote.quoteFingerprint;expectedCartItems=@($cart.items|ForEach-Object {@{id=$_.id;quantity=$_.quantity;revision=$_.revision}})}
    $headers=@{Authorization=$auth.Authorization;'Idempotency-Key'=[Guid]::NewGuid().ToString()}
    $order=Api POST '/orders' $body $headers
    return Wait-State $order.id 'PENDING' 'RESERVED'
}
$order=New-OnlineOrder
$cart=Api GET '/cart' $null $auth
Check (@($cart.items).Count -gt 0) 'Unpaid online cart was consumed'
$headers=@{Authorization=$auth.Authorization;'Idempotency-Key'=[Guid]::NewGuid().ToString()}
$checkout=Api POST "/payments/orders/$($order.id)/checkout" @{} $headers
$replay=Api POST "/payments/orders/$($order.id)/checkout" @{} $headers
Check ($checkout.attemptId -eq $replay.attemptId) 'Checkout replay created another attempt'
$localForm="$($uri.Scheme)://$($uri.Authority)$(([Uri]$checkout.checkoutUrl).AbsolutePath)"
$form=Invoke-WebRequest -Uri $localForm
Check ($form.Content.Contains('https://pay-sandbox.sepay.vn/v1/checkout/init') -and $form.Content.Contains('name="signature"')) 'Sandbox form is not valid'
Check (-not $form.Content.Contains('spsk_test_') -and -not $form.Content.Contains($env:SEPAY_IPN_SECRET)) 'Secret exposed in checkout form'
$payload=@{notification_type='ORDER_PAID';order=@{id="provider-$suffix";order_invoice_number=$checkout.invoice;order_status='CAPTURED';order_amount=[string]$order.total;order_currency='VND'};transaction=@{id="txn-$suffix";transaction_type='PAYMENT';transaction_status='APPROVED';transaction_amount=[string]$order.total;transaction_currency='VND'}}
$bad=Invoke-WebRequest -Method POST -Uri "$BaseUrl/payments/sepay/ipn" -ContentType application/json -Body ($payload|ConvertTo-Json -Depth 8) -Headers @{'X-Secret-Key'='wrong-fixture-key'} -SkipHttpErrorCheck
Check ([int]$bad.StatusCode -eq 401) 'Unauthenticated IPN was accepted'
$ipnHeaders=@{'X-Secret-Key'=$env:SEPAY_IPN_SECRET}
Api POST '/payments/sepay/ipn' $payload $ipnHeaders|Out-Null
Api POST '/payments/sepay/ipn' $payload $ipnHeaders|Out-Null
$null=Wait-State $order.id 'CONFIRMED' 'RESERVED'
$receipts=Invoke-PostgresSql $PaymentDatabase "SELECT count(*) FROM payment.webhook_receipts WHERE attempt_id='$($checkout.attemptId)'::uuid"
Check ($receipts -eq '1') 'Duplicate IPN created duplicate receipt'
Check ((Api GET $availability $null).available -eq ($stockBefore-1)) 'Paid event reserved stock twice'
Write-Output 'PASS online fixture: reserve first, signed form, authenticated duplicate IPN, Kafka confirmation'
Api PATCH "/orders/$($order.id)/cancel" @{} $auth|Out-Null
$null=Wait-State $order.id 'CANCELLED' 'RELEASED'
$deadline=[DateTime]::UtcNow.AddSeconds(30)
do{
    $reviews=Invoke-PostgresSql $PaymentDatabase "SELECT count(*) FROM payment.refunds WHERE order_id='$($order.id)' AND status='REVIEW_REQUIRED'"
    if($reviews -eq '1'){break};Start-Sleep -Milliseconds 400
}while([DateTime]::UtcNow -lt $deadline)
Check ($reviews -eq '1') 'Paid cancellation did not request refund review'
Check ((Api GET $availability $null).available -eq $stockBefore) 'Cancellation did not release held stock'
Api DELETE '/cart' $null $auth|Out-Null
$expired=New-OnlineOrder
$null=Invoke-PostgresSql $OrderDatabase "UPDATE ordering.orders SET payment_expires_at=CURRENT_TIMESTAMP-interval '1 second' WHERE id='$($expired.id)'"
$null=Wait-State $expired.id 'CANCELLED' 'RELEASED'
$cart=Api GET '/cart' $null $auth
Check (@($cart.items).Count -gt 0) 'Payment expiry removed unpaid cart'
Check ((Api GET $availability $null).available -eq $stockBefore) 'Payment expiry leaked held stock'
Write-Output 'PASS online fixture: paid cancellation requests review; unpaid expiry releases stock and preserves cart'
