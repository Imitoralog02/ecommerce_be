#requires -Version 7.2
[CmdletBinding()]
param(
    [ValidateSet('Rehearse','Cutover')][string]$Action='Rehearse',
    [Parameter(Mandatory)][string]$BackupRoot,
    [Parameter(Mandatory)][ValidatePattern('^b\d{17}-[a-f0-9]{8}$')][string]$Version
)
$ErrorActionPreference='Stop'
$repository=Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'postgres-tools.ps1')
. (Join-Path $PSScriptRoot 'flyway-tools.ps1')
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Core.psm1') -DisableNameChecking
Import-Module (Join-Path $PSScriptRoot 'backup/Postgres.psm1') -DisableNameChecking
$root=Open-BackupRoot ([IO.Path]::GetFullPath($BackupRoot))
$set=Assert-BackupSnapshot $root (Join-Path $root.path "versions/$Version") $Version $root.owner.id
if($set.databases.databases.Count -ne 5){throw 'This one-time extraction requires a verified pre-extraction five-database snapshot'}
$token=[Guid]::NewGuid().ToString('N')
$work=Join-Path $repository ".local-runtime/service-handoff/$token"
New-Item -ItemType Directory -Path $work|Out-Null
$prefix=if($Action -eq 'Cutover'){'ecommerce_'}else{"ecommerce_handoff_$($token.Substring(0,12))_"}
$created=[Collections.Generic.List[object]]::new()
$proof=[ordered]@{action=$Action;token=$token;version=$Version;prefix=$prefix;complete=$false;copies=@();preserved=@()}
$before=[Collections.Generic.List[object]]::new()
function Save-Proof {$proof|ConvertTo-Json -Depth 20|Set-Content -LiteralPath (Join-Path $work 'verification.json') -Encoding utf8NoBOM}
function Columns([string]$Db,[string]$Table){
    return Invoke-PostgresSql $Db "SELECT string_agg(quote_ident(attname),',' ORDER BY attnum) FROM pg_attribute WHERE attrelid='$Table'::regclass AND attnum>0 AND NOT attisdropped"
}
function Fingerprint([string]$Db,[string]$Query){
    return Invoke-PostgresSql $Db "SELECT jsonb_build_object('rows',count(*),'digest',md5(coalesce(string_agg(md5(to_jsonb(r)::text),'' ORDER BY md5(to_jsonb(r)::text)),'')))::text FROM ($Query) r"
}
function Assert-OwnedTarget([string]$Db){
    $owned=@($created|Where-Object name -CEQ $Db)
    if($owned.Count -ne 1){throw 'Target was not created by this extraction'}
    $identity=Read-PostgresRows postgres "SELECT oid::text AS oid,shobj_description(oid,'pg_database') AS tag FROM pg_database WHERE datname='$Db'"
    if($identity.Count -ne 1 -or $identity[0].oid -cne $owned[0].oid -or $identity[0].tag -cne $owned[0].tag){throw 'Target database identity changed'}
}
function New-OwnedDatabase([string]$Service){
    $db=$prefix+$Service
    if(Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$db'"){throw "Database already exists; refusing to overwrite $db"}
    docker compose exec -T postgres createdb -w -U ecommerce --template=template0 $db
    if($LASTEXITCODE -ne 0){throw 'Cannot create owned handoff database'}
    $oid=Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$db'"
    $tag="neora-service-handoff:$token"
    $entry=@{name=$db;oid=$oid;tag=$tag};$created.Add($entry)
    $created|ConvertTo-Json -Depth 5 -AsArray|Set-Content -LiteralPath (Join-Path $work 'databases.json') -Encoding utf8NoBOM
    $null=Invoke-PostgresSql postgres "COMMENT ON DATABASE $db IS '$tag'"
}
function Copy-Rows([string]$Source,[string]$SourceTable,[string]$Target,[string]$TargetTable,[string]$Where='true'){
    Assert-OwnedTarget $Target
    $columns=Columns $Source $SourceTable
    $query="SELECT $columns FROM $SourceTable WHERE $Where"
    $expected=Fingerprint $Source $query
    $data=Invoke-PostgresSql $Source "SELECT coalesce(jsonb_agg(to_jsonb(r)),'[]'::jsonb)::text FROM ($query) r"
    $escaped=$data.Replace("'","''")
    # Only newly created targets may bypass imported-row side effects. Source
    # history is copied verbatim rather than generating a second opening ledger.
    $null=Invoke-PostgresSql $Target "BEGIN; SET LOCAL session_replication_role=replica; INSERT INTO $TargetTable ($columns) SELECT $columns FROM jsonb_populate_recordset(NULL::$TargetTable,'$escaped'::jsonb); COMMIT;"
    $actual=Fingerprint $Target "SELECT $columns FROM $TargetTable WHERE $Where"
    if($actual -cne $expected){throw "Full-row verification failed: $SourceTable -> $TargetTable"}
    $proof.copies+=@(@{source=$Source;table=$SourceTable;target=$Target;targetTable=$TargetTable;columns=$columns;where=$Where;state=($actual|ConvertFrom-Json)})
    Save-Proof
}
Push-Location $repository
try {
    Save-Proof
    foreach($service in @('auth','catalog','order','customer','notification')){
        if($Action -eq 'Rehearse'){
            New-OwnedDatabase $service
            $file=Join-Path $set.path ($set.manifest.prefix+$service+'.sql')
            $null=Invoke-PostgresSql ($prefix+$service) (Get-Content -LiteralPath $file -Raw -Encoding UTF8)
        }else{
            # Refuse online migration. All existing app pools must be stopped;
            # the caller takes the final canonical backup during this write pause.
            $clients=Invoke-PostgresSql postgres "SELECT count(*) FROM pg_stat_activity WHERE datname='$prefix$service' AND backend_type='client backend'"
            if($clients -ne '0'){throw "Stop owned services before cutover: active connections in $service"}
        }
        $db=$prefix+$service
        $expected=ConvertTo-Json -InputObject $set.databases.databases[$set.manifest.prefix+$service].state -Depth 12 -Compress
        $actual=Read-DatabaseState $db|ConvertFrom-Json
        # Compare records as objects: JSON whitespace/property order is irrelevant.
        $expectedRows=$expected|ConvertFrom-Json
        if(@($actual).Count -ne @($expectedRows).Count){throw "Source snapshot object count differs: $service"}
        foreach($item in $expectedRows){
            $found=@($actual|Where-Object {$_.kind -ceq $item.kind -and $_.name -ceq $item.name})
            if($found.Count -ne 1 -or $found[0].rows -ne $item.rows -or $found[0].digest -cne $item.digest){throw "Source differs from final backup: $service/$($item.name)"}
            if($item.kind -eq 'table' -and $item.name -ne 'public.flyway_schema_history'){
                $columns=Columns $db $item.name
                $before.Add(@{db=$db;table=$item.name;columns=$columns;state=(Fingerprint $db "SELECT $columns FROM $($item.name)")})
            }
        }
    }
    foreach($service in @('inventory','payment')){New-OwnedDatabase $service}
    foreach($service in @('inventory','payment','catalog','order','auth','customer','notification')){
        $target=if($service -eq 'catalog'){'12'}else{'latest'}
        Invoke-ServiceFlyway $service ($prefix+$service) $target *>> (Join-Path $work 'flyway.log')
    }
    $inventory=$prefix+'inventory';$catalog=$prefix+'catalog';$payment=$prefix+'payment';$order=$prefix+'order'
    Assert-OwnedTarget $inventory
    $null=Invoke-PostgresSql $inventory "TRUNCATE inventory.warehouses,catalog_ref.settings CASCADE"
    foreach($table in @('products','product_sizes','product_colors')){Copy-Rows $catalog "product.$table" $inventory "catalog_ref.$table"}
    foreach($table in @('flash_sales','flash_sale_offers')){Copy-Rows $catalog "flash_sale.$table" $inventory "catalog_ref.$table"}
    $settings=Invoke-PostgresSql $catalog "SELECT jsonb_agg(jsonb_build_object('id',id,'low_stock_threshold',low_stock_threshold))::text FROM storefront.settings"
    $null=Invoke-PostgresSql $inventory "INSERT INTO catalog_ref.settings SELECT * FROM jsonb_populate_recordset(NULL::catalog_ref.settings,'$($settings.Replace("'","''"))'::jsonb)"
    $tables=Read-PostgresRows $catalog "SELECT schemaname||'.'||tablename AS name FROM pg_tables WHERE schemaname='inventory' OR (schemaname='flash_sale' AND tablename IN ('flash_sale_allocations','flash_sale_reservations')) ORDER BY 1"
    foreach($table in $tables){Copy-Rows $catalog $table.name $inventory $table.name}
    Copy-Rows $catalog 'admin.creation_requests' $inventory 'admin.creation_requests' "scope IN ('warehouse','warehouse-transfer','stock-adjustment')"
    Copy-Rows $catalog 'admin.audit_events' $inventory 'admin.audit_events' "action LIKE 'WAREHOUSE_%'"
    $contexts=Invoke-PostgresSql $order @'
SELECT coalesce(jsonb_agg(jsonb_build_object('order_id',id,'user_id',user_id,'amount',total,'currency','VND','method',coalesce(payment_type,'CASH_ON_DELIVERY'),'order_status',status,'expires_at',payment_expires_at,'created_at',created_at)),'[]')::text FROM ordering.orders WHERE status<>'ABANDONED'
'@
    $null=Invoke-PostgresSql $payment "INSERT INTO payment.order_context SELECT * FROM jsonb_populate_recordset(NULL::payment.order_context,'$($contexts.Replace("'","''"))'::jsonb)"
    Copy-Rows $order 'payment.cod_collections' $payment 'payment.cod_collections'
    foreach($item in $before){
        $actual=Fingerprint $item.db "SELECT $($item.columns) FROM $($item.table)"
        if($actual -cne $item.state){throw "Original data changed during extraction: $($item.db)/$($item.table)"}
        $proof.preserved+=@(@{db=$item.db;table=$item.table;state=($actual|ConvertFrom-Json)})
    }
    $sourceProof=[ordered]@{}
    foreach($table in $tables){$sourceProof[$table.name]=(Fingerprint $catalog "SELECT * FROM $($table.name)"|ConvertFrom-Json)}
    $sourceJson=ConvertTo-Json -InputObject $sourceProof -Depth 5 -Compress
    $digest=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($sourceJson))).ToLowerInvariant()
    $null=Invoke-PostgresSql $catalog "UPDATE ops.service_ownership SET owner_service='inventory',manifest_sha256='$digest',verified_at=CURRENT_TIMESTAMP,expected_source='$($sourceJson.Replace("'","''"))'::jsonb WHERE module='inventory' AND owner_service='catalog'"
    Test-DatabaseIntegrity -PostgresPrefix $prefix *>> (Join-Path $work 'integrity.log')
    Invoke-ServiceFlyway 'catalog' $catalog 'latest' *>> (Join-Path $work 'flyway.log')
    # After contract, verify each relocated table once more in its final owner.
    foreach($copy in $proof.copies){
        $actual=Fingerprint $copy.target "SELECT $($copy.columns) FROM $($copy.targetTable) WHERE $($copy.where)"
        $expected=ConvertTo-Json -InputObject $copy.state -Compress
        $current=$actual|ConvertFrom-Json
        if($current.rows -ne $copy.state.rows -or $current.digest -cne $copy.state.digest){throw 'Final owner row verification failed'}
    }
    $proof.complete=$true;Save-Proof
    Write-Output "PASS $Action`: every imported row and all original business rows verified. Evidence: $work"
} finally {
    try{
        if($Action -eq 'Rehearse'){
            foreach($entry in $created){
                Assert-OwnedTarget $entry.name
                if($entry.name -cnotmatch '^ecommerce_handoff_[a-f0-9]{12}_(auth|catalog|order|customer|notification|inventory|payment)$'){throw 'Unsafe rehearsal cleanup target'}
                docker compose exec -T postgres dropdb -w -U ecommerce $entry.name
                if($LASTEXITCODE -ne 0){throw 'Cannot clean owned rehearsal database'}
            }
        }
    }finally{Pop-Location}
}
