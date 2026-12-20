param(
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*$')][string]$Database = 'ecommerce_order',
    [switch]$ExerciseIndex
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'postgres-tools.ps1')
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $report = Invoke-PostgresSql $Database @'
SELECT json_build_object(
    'indexPresent', EXISTS (SELECT 1 FROM pg_indexes WHERE schemaname = 'ordering' AND indexname = 'active_cart_item_once'),
    'duplicateGroups', (SELECT COUNT(*) FROM (
        SELECT user_id, cart_item_id,cart_item_revision FROM ordering.order_items WHERE active AND cart_item_id IS NOT NULL
        GROUP BY user_id, cart_item_id,cart_item_revision HAVING COUNT(DISTINCT order_id) > 1
    ) duplicates)
);
'@
    $audit = $report | ConvertFrom-Json
    Write-Output "Database: $Database"
    Write-Output "Index active_cart_item_once: $($audit.indexPresent)"
    Write-Output "Duplicate active cart groups: $($audit.duplicateGroups)"
    if ($audit.duplicateGroups -gt 0) { throw 'Duplicate active cart items need reconciliation.' }
    if ($ExerciseIndex) {
        if ($Database -notmatch '^ecommerce_it_[A-Za-z0-9_]+_order$') { throw 'Index write probe requires an integration database.' }
        if (-not $audit.indexPresent) { throw 'Unique index is missing.' }
        $null = Invoke-PostgresSql $Database @'
BEGIN;
INSERT INTO ordering.orders (id, user_id, status, subtotal, shipping_fee, discount, total, created_at, updated_at)
VALUES ('index_probe_first','index_probe_user','PENDING',0,0,0,0,NOW(),NOW()),
       ('index_probe_second','index_probe_user','PENDING',0,0,0,0,NOW(),NOW());
INSERT INTO ordering.order_items (order_id, position, cart_item_id, product_id, quantity, unit_price, subtotal)
VALUES ('index_probe_first',0,'index_probe_cart','probe_product',1,0,0);
DO $probe$
DECLARE blocked BOOLEAN := FALSE;
BEGIN
    BEGIN
        INSERT INTO ordering.order_items (order_id, position, cart_item_id, product_id, quantity, unit_price, subtotal)
        VALUES ('index_probe_second',0,'index_probe_cart','probe_product',1,0,0);
    EXCEPTION WHEN unique_violation THEN blocked := TRUE;
    END;
    IF NOT blocked THEN RAISE EXCEPTION 'Unique index did not reject duplicate checkout'; END IF;
    UPDATE ordering.orders SET status = 'CANCELLED' WHERE id = 'index_probe_first';
    INSERT INTO ordering.order_items (order_id, position, cart_item_id, product_id, quantity, unit_price, subtotal)
    VALUES ('index_probe_second',0,'index_probe_cart','probe_product',1,0,0);
END;
$probe$;
ROLLBACK;
'@
        Write-Output 'PASS unique index: second active order rejected; cancellation releases claim'
    }
} finally { Pop-Location }
