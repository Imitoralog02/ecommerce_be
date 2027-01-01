function Invoke-PostgresSql {
    param(
        [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*$')][string]$Database,
        [string]$Sql
    )
    $OutputEncoding = [Text.UTF8Encoding]::new($false)
    $previousConsoleEncoding = [Console]::OutputEncoding
    try {
        [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
        $output = @($Sql | docker compose exec -T postgres psql -X -q -w -v ON_ERROR_STOP=1 -U ecommerce -d $Database -At)
        if ($LASTEXITCODE -ne 0) { throw "PostgreSQL query failed: $Database" }
        return ($output -join "`n")
    } finally {
        [Console]::OutputEncoding = $previousConsoleEncoding
    }
}

function Read-PostgresRows {
    param([string]$Database, [string]$Select)
    $json = Invoke-PostgresSql $Database "SELECT COALESCE(json_agg(result), '[]'::json) FROM ($Select) result;"
    $rows = ConvertFrom-Json -InputObject $json
    return ,@($rows)
}

function Get-BusinessSnapshot {
    param(
        [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*_$')][string]$PostgresPrefix = 'ecommerce_',
        [ValidatePattern('^([A-Za-z][A-Za-z0-9_]*)?$')][string]$CatalogDatabase,
        [ValidatePattern('^([A-Za-z][A-Za-z0-9_]*)?$')][string]$NotificationDatabase
    )
    if (-not $CatalogDatabase) { $CatalogDatabase = "${PostgresPrefix}catalog" }
    if (-not $NotificationDatabase) { $NotificationDatabase = "${PostgresPrefix}notification" }
    $inventoryDatabase="${PostgresPrefix}inventory"
    if(-not(Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$inventoryDatabase'")){$inventoryDatabase=$CatalogDatabase}
    $snapshot = @{
        users = Read-PostgresRows "${PostgresPrefix}auth" 'SELECT id FROM account.users'
        products = Read-PostgresRows $CatalogDatabase 'SELECT id, title, category, active FROM product.products'
        sessions = Read-PostgresRows "${PostgresPrefix}auth" 'SELECT user_id AS "userId" FROM session.refresh_sessions'
        variants = Read-PostgresRows $inventoryDatabase 'SELECT id, product_id AS "productId", size, color, available FROM inventory.inventory_variants'
        inventoryReservations = Read-PostgresRows $inventoryDatabase 'SELECT variant_id AS "variantId", order_id AS "orderId", quantity FROM inventory.inventory_reservations'
        allocations = Read-PostgresRows $inventoryDatabase 'SELECT id, campaign_id AS "campaignId", product_id AS "productId", capacity, available FROM flash_sale.flash_sale_allocations'
        saleReservations = Read-PostgresRows $inventoryDatabase 'SELECT allocation_id AS "allocationId", order_id AS "orderId", quantity FROM flash_sale.flash_sale_reservations'
        orders = Read-PostgresRows "${PostgresPrefix}order" 'SELECT id, user_id AS "userId", status, inventory_state AS "inventoryState" FROM ordering.orders'
        orderItems = Read-PostgresRows "${PostgresPrefix}order" 'SELECT order_id AS "orderId", product_id AS "productId", selected_size AS size, selected_color AS color, quantity FROM ordering.order_items'
        promotions = Read-PostgresRows "${PostgresPrefix}order" 'SELECT code, total_uses AS "totalUses", max_total_uses AS "maxTotalUses", max_uses_per_user AS "maxUsesPerUser" FROM promotion.promotions'
        promotionClaims = Read-PostgresRows "${PostgresPrefix}order" 'SELECT code, order_id AS "orderId", user_id AS "userId" FROM promotion.promotion_claims'
        addresses = Read-PostgresRows "${PostgresPrefix}customer" 'SELECT user_id AS "userId", is_default AS "isDefault" FROM address.shipping_addresses'
        wishlistItems = Read-PostgresRows "${PostgresPrefix}customer" 'SELECT user_id AS "userId", product_id AS "productId" FROM wishlist.wishlist_items'
        campaigns = Read-PostgresRows $CatalogDatabase 'SELECT id FROM flash_sale.flash_sales'
        offers = Read-PostgresRows $CatalogDatabase 'SELECT campaign_id AS "campaignId", product_id AS "productId" FROM flash_sale.flash_sale_offers'
        notifications = Read-PostgresRows $NotificationDatabase 'SELECT id, user_id AS "userId", reference_id AS "referenceId", is_read AS "read" FROM inbox.notifications'
    }
    return $snapshot
}


function Test-DatabaseIntegrity {
    param([string]$PostgresPrefix='ecommerce_', [string]$CatalogDatabase, [string]$NotificationDatabase)
    $data = Get-BusinessSnapshot $PostgresPrefix -CatalogDatabase $CatalogDatabase -NotificationDatabase $NotificationDatabase
    $issues = [ordered]@{
        orphanSessions = 0; orphanAddresses = 0; invalidDefaultAddresses = 0; addressLimitExceeded = 0
        orphanWishlistItems = 0; unknownWishlistProducts = 0; wishlistLimitExceeded = 0
        orphanOrders = 0; unknownOrderProducts = 0; orphanNotifications = 0; unknownNotificationOrders = 0
        orphanInventoryProducts = 0; negativeAvailability = 0; badReservations = 0; missingReservations = 0
        badSaleAllocations = 0; badSaleReservations = 0; badPromotionCounters = 0; unknownOfferProducts = 0
    }
    $users = @{}; foreach ($item in $data.users) { $users[[string]$item.id] = $true }
    $products = @{}; foreach ($item in $data.products) { $products[[string]$item.id] = $true }
    $campaigns = @{}; foreach ($item in $data.campaigns) { $campaigns[[string]$item.id] = $true }
    foreach ($item in $data.offers) {
        if (-not $products.ContainsKey([string]$item.productId)) { $issues.unknownOfferProducts++ }
    }
    $orders = @{}; foreach ($item in $data.orders) { $orders[[string]$item.id] = $item }
    $variants = @{}; $variantKeys = @{}
    foreach ($item in $data.variants) {
        $variants[[string]$item.id] = $item
        $variantKeys[($item.productId + [char]0 + $item.size + [char]0 + $item.color)] = $item.id
        if (-not $products.ContainsKey([string]$item.productId)) { $issues.orphanInventoryProducts++ }
        if ($item.available -lt 0) { $issues.negativeAvailability++ }
    }
    foreach ($item in $data.sessions) { if (-not $users.ContainsKey([string]$item.userId)) { $issues.orphanSessions++ } }
    foreach ($item in $data.addresses) { if (-not $users.ContainsKey([string]$item.userId)) { $issues.orphanAddresses++ } }
    foreach ($group in ($data.addresses | Group-Object userId)) {
        if (@($group.Group | Where-Object isDefault).Count -ne 1) { $issues.invalidDefaultAddresses++ }
        if ($group.Count -gt 10) { $issues.addressLimitExceeded++ }
    }
    foreach ($item in $data.wishlistItems) {
        if (-not $users.ContainsKey([string]$item.userId)) { $issues.orphanWishlistItems++ }
        if (-not $products.ContainsKey([string]$item.productId)) { $issues.unknownWishlistProducts++ }
    }
    foreach ($group in ($data.wishlistItems | Group-Object userId)) { if ($group.Count -gt 100) { $issues.wishlistLimitExceeded++ } }
    foreach ($item in $data.orders) { if (-not $users.ContainsKey([string]$item.userId)) { $issues.orphanOrders++ } }
    foreach ($item in $data.orderItems) { if (-not $products.ContainsKey([string]$item.productId)) { $issues.unknownOrderProducts++ } }
    foreach ($item in $data.notifications) {
        if (-not $users.ContainsKey([string]$item.userId)) { $issues.orphanNotifications++ }
        if ($item.referenceId -and -not $orders.ContainsKey([string]$item.referenceId)) { $issues.unknownNotificationOrders++ }
    }
    $holds = @{}
    foreach ($item in $data.inventoryReservations) {
        $order = $orders[[string]$item.orderId]
        if (-not $variants.ContainsKey([string]$item.variantId) -or $null -eq $order -or $item.quantity -le 0 -or
            $order.inventoryState -ne 'RESERVED' -or $order.status -notin @('CONFIRMED','PROCESSING','SHIPPED','DELIVERED')) {
            $issues.badReservations++
        }
        $holds[($item.orderId + ':' + $item.variantId)] = $item.quantity
    }
    $expectedHolds = @{}
    foreach ($item in $data.orderItems) {
        $order = $orders[[string]$item.orderId]
        if ($null -eq $order -or $order.inventoryState -ne 'RESERVED') { continue }
        $variantId = $variantKeys[($item.productId + [char]0 + $item.size + [char]0 + $item.color)]
        $key = $item.orderId + ':' + $variantId
        $expectedHolds[$key] = [int]$expectedHolds[$key] + [int]$item.quantity
    }
    foreach ($key in $expectedHolds.Keys) {
        if (-not $holds.ContainsKey($key) -or $holds[$key] -ne $expectedHolds[$key]) { $issues.missingReservations++ }
    }
    $allocations = @{}
    foreach ($item in $data.allocations) {
        $allocations[[string]$item.id] = $item
        if (-not $products.ContainsKey([string]$item.productId) -or -not $campaigns.ContainsKey([string]$item.campaignId) -or
            $item.available -lt 0 -or $item.available -gt $item.capacity) { $issues.badSaleAllocations++ }
    }
    foreach ($item in $data.saleReservations) {
        $order = $orders[[string]$item.orderId]
        if (-not $allocations.ContainsKey([string]$item.allocationId) -or $null -eq $order -or
            $order.inventoryState -ne 'RESERVED' -or $item.quantity -le 0) { $issues.badSaleReservations++ }
    }
    foreach ($promotion in $data.promotions) {
        $claims = @($data.promotionClaims | Where-Object { $_.code -eq $promotion.code })
        if ($promotion.totalUses -ne $claims.Count -or
            ($null -ne $promotion.maxTotalUses -and $claims.Count -gt $promotion.maxTotalUses)) { $issues.badPromotionCounters++ }
        if ($null -ne $promotion.maxUsesPerUser) {
            foreach ($group in ($claims | Group-Object userId)) {
                if ($group.Count -gt $promotion.maxUsesPerUser) { $issues.badPromotionCounters++ }
            }
        }
    }
    Write-Output ('database_integrity: ' + ($issues | ConvertTo-Json -Compress))
    if (@($issues.Values | Where-Object { $_ -gt 0 }).Count -gt 0) { throw 'Database integrity check failed.' }
    Write-Output 'DATABASE INTEGRITY PASSED'
    $inventoryDatabase="${PostgresPrefix}inventory"
    if(-not(Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$inventoryDatabase'")){$inventoryDatabase="${PostgresPrefix}catalog"}
    if (Invoke-PostgresSql $inventoryDatabase "SELECT to_regclass('inventory.stock_movements');") {
        $ledger = Invoke-PostgresSql $inventoryDatabase @'
SELECT count(*) FROM inventory.inventory_variants v WHERE v.available <>
    COALESCE((SELECT sum(m.delta_available) FROM inventory.stock_movements m WHERE m.variant_id=v.id),0);
'@
        $batchHolds = Invoke-PostgresSql $inventoryDatabase @'
SELECT count(*) FROM (
 SELECT order_id FROM inventory.inventory_reservations UNION ALL SELECT order_id FROM flash_sale.flash_sale_reservations
) h JOIN inventory.reservation_batches b ON b.order_id=h.order_id WHERE b.state<>'RESERVED';
'@
        $payments = Invoke-PostgresSql "${PostgresPrefix}order" @'
SELECT count(*) FROM ordering.orders o LEFT JOIN payment.cod_collections p ON p.order_id=o.id
WHERE o.status<>'ABANDONED' AND o.payment_type NOT IN ('SEPAY','SEPAY_SANDBOX') AND (p.order_id IS NULL OR p.amount_due<>o.total OR
 (o.status='CANCELLED' AND p.status<>'VOID') OR
 (o.status='DELIVERED' AND NOT p.legacy_unverified AND p.status<>'COLLECTED'));
'@
        Write-Output "hardening_integrity: ledger=$ledger closedBatchHolds=$batchHolds payments=$payments"
        if ([long]$ledger -ne 0 -or [long]$batchHolds -ne 0 -or [long]$payments -ne 0) { throw 'Hardening integrity check failed.' }
    }
}

# Compare complete old-column contents before/after an additive migration. New
# columns/tables are inspected separately; moved fulfillment rows retain their ID.
function Get-DatabasePreservationSnapshot {
    param([string]$PostgresPrefix='ecommerce_', [object[]]$Baseline)
    $definitions=@()
    if ($Baseline) { $definitions=$Baseline }
    else {
        . (Join-Path $PSScriptRoot 'service-layout.ps1')
        foreach ($service in (Get-DatabaseServiceNames)) {
            if(-not(Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$PostgresPrefix$service'")){continue}
            $tables=Read-PostgresRows "$PostgresPrefix$service" @'
SELECT table_schema AS schema_name,table_name,array_agg(column_name ORDER BY ordinal_position) AS columns
FROM information_schema.columns WHERE table_schema NOT IN ('information_schema','pg_catalog')
AND table_name<>'flyway_schema_history' AND (table_schema,table_name) IN
 (SELECT schemaname,tablename FROM pg_tables WHERE schemaname NOT LIKE 'pg_%')
GROUP BY table_schema,table_name ORDER BY table_schema,table_name
'@
            foreach($table in $tables) {
                $definitions+= [PSCustomObject]@{service=$service;schema_name=$table.schema_name;table_name=$table.table_name;columns=@($table.columns)}
            }
        }
    }
    foreach($entry in $definitions) {
        $database="$PostgresPrefix$($entry.service)"
        if($entry.service -eq 'catalog' -and ($entry.schema_name -eq 'inventory' -or ($entry.schema_name -eq 'flash_sale' -and $entry.table_name -in @('flash_sale_allocations','flash_sale_reservations'))) -and
           (Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$($PostgresPrefix)inventory'")) {
            $database=$PostgresPrefix+'inventory'
        }
        $source='"'+$entry.schema_name.Replace('"','""')+'"."'+$entry.table_name.Replace('"','""')+'"'
        $columns=@($entry.columns | ForEach-Object { '"'+$_.Replace('"','""')+'"' })
        $state=Invoke-PostgresSql $database @"
SELECT json_build_object('rows',count(*),'digest',md5(COALESCE(string_agg(md5(to_jsonb(t)::text),'' ORDER BY md5(to_jsonb(t)::text)),'')))
FROM (SELECT $($columns -join ',') FROM $source) t;
"@ | ConvertFrom-Json
        [PSCustomObject]@{service=$entry.service;schema_name=$entry.schema_name;table_name=$entry.table_name;
            columns=@($entry.columns);rows=$state.rows;digest=$state.digest}
    }
}

function Assert-DatabasePreservation {
    param([object[]]$Before,[object[]]$After)
    if($Before.Count -ne $After.Count) { throw 'Preservation table count changed.' }
    foreach($old in $Before) {
        $current=@($After | Where-Object { $_.service -eq $old.service -and $_.schema_name -eq $old.schema_name -and $_.table_name -eq $old.table_name })
        if($current.Count -ne 1 -or $current[0].rows -ne $old.rows -or $current[0].digest -ne $old.digest) {
            throw "Old rows differ: $($old.service).$($old.schema_name).$($old.table_name)"
        }
    }
    Write-Output "DATA PRESERVATION PASSED: $($Before.Count) tables, all original-column rows match."
}
