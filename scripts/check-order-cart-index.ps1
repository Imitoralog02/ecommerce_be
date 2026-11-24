param(
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*$')][string]$Database = 'ecommerce_order',
    [switch]$ExerciseIndex
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$query = @'
const result = db.orders.aggregate([
  {$match: {status: {$in: ['PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPED', 'DELIVERED']}}},
  {$unwind: '$items'},
  {$match: {'items.cartItemId': {$type: 'string', $ne: ''}}},
  {$group: {_id: {userId: '$userId', cartItemId: '$items.cartItemId'}, orderIds: {$addToSet: '$_id'}}},
  {$project: {orderIds: 1, count: {$size: '$orderIds'}}},
  {$match: {count: {$gt: 1}}},
  {$facet: {total: [{$count: 'value'}], examples: [{$limit: 20}]}}
]).toArray()[0];
print('CART_INDEX_AUDIT=' + JSON.stringify({
  duplicateGroups: result.total.length ? result.total[0].value : 0,
  examples: result.examples,
  indexPresent: db.orders.getIndexes().some(index => index.name === 'active_cart_item_once')
}));
'@

Push-Location $root
try {
    $output = @(docker compose exec -T mongodb mongosh --quiet $Database --eval $query)
    if ($LASTEXITCODE -ne 0) { throw "Không thể kiểm tra database $Database." }
    $line = $output | Where-Object { $_ -like 'CART_INDEX_AUDIT=*' } | Select-Object -Last 1
    if (-not $line) { throw "MongoDB không trả kết quả kiểm tra cho $Database." }
    $report = $line.Substring('CART_INDEX_AUDIT='.Length) | ConvertFrom-Json
    Write-Output "Database: $Database"
    Write-Output "Index active_cart_item_once: $($report.indexPresent)"
    Write-Output "Nhóm cart item bị dùng bởi nhiều đơn còn hiệu lực: $($report.duplicateGroups)"
    if ($report.duplicateGroups -gt 0) {
        $report.examples | ConvertTo-Json -Depth 8
        throw 'Cần đối soát các đơn trùng trước khi tạo unique index.'
    }
    if ($ExerciseIndex) {
        if ($Database -notmatch '^ecommerce_it_[A-Za-z0-9_]+_order$') {
            throw 'Chỉ thử ghi index trên database kiểm thử tích hợp.'
        }
        if (-not $report.indexPresent) { throw 'Unique index chưa được tạo.' }
        $probe = @'
const first = 'index_probe_first';
const second = 'index_probe_second';
let blocked = false;
try {
  db.orders.insertOne({_id: first, userId: 'index_probe_user', status: 'PENDING',
    items: [{cartItemId: 'index_probe_cart'}]});
  try {
    db.orders.insertOne({_id: second, userId: 'index_probe_user', status: 'PENDING',
      items: [{cartItemId: 'index_probe_cart'}]});
  } catch (error) {
    blocked = error.code === 11000;
  }
} finally {
  db.orders.deleteMany({_id: {$in: [first, second]}});
}
print('CART_INDEX_BLOCKED=' + blocked);
'@
        $probeOutput = @(docker compose exec -T mongodb mongosh --quiet $Database --eval $probe)
        if ($LASTEXITCODE -ne 0 -or $probeOutput -notcontains 'CART_INDEX_BLOCKED=true') {
            throw 'Unique index không chặn hai đơn dùng cùng cart item.'
        }
        Write-Output 'PASS unique index: second active order rejected'
    }
} finally {
    Pop-Location
}
