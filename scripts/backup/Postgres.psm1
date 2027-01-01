. (Join-Path $PSScriptRoot '../postgres-tools.ps1')

function Invoke-DatabaseCommand([string[]]$Arguments, [string]$InputText, [string]$ErrorFile) {
    if ($PSBoundParameters.ContainsKey('InputText')) {
        $output = @($InputText | docker compose exec -T postgres @Arguments 2> $ErrorFile)
    } else {
        $output = @(docker compose exec -T postgres @Arguments 2> $ErrorFile)
    }
    if ($LASTEXITCODE -ne 0) { throw "PostgreSQL command failed. Inspect $ErrorFile" }
    return ($output -join "`n")
}

function Read-DatabaseState([string]$Database) {
    # One read-only snapshot for all table/sequence fingerprints, no per-table
    # Docker processes. The only writes are connection-local temporary tables.
    return Invoke-PostgresSql $Database @'
BEGIN ISOLATION LEVEL REPEATABLE READ;
CREATE TEMP TABLE backup_fingerprint(kind text,name text,rows bigint,digest text);
DO $block$
DECLARE t record;
BEGIN
 FOR t IN SELECT schemaname,tablename FROM pg_tables WHERE schemaname<>'information_schema' AND schemaname !~ '^pg_' ORDER BY schemaname,tablename LOOP
  EXECUTE format('INSERT INTO backup_fingerprint SELECT ''table'',%L,count(*),md5(coalesce(string_agg(md5(to_jsonb(r)::text),'''' ORDER BY md5(to_jsonb(r)::text)),'''')) FROM %I.%I r',t.schemaname||'.'||t.tablename,t.schemaname,t.tablename);
 END LOOP;
 FOR t IN SELECT schemaname,sequencename FROM pg_sequences WHERE schemaname<>'information_schema' AND schemaname !~ '^pg_' ORDER BY schemaname,sequencename LOOP
  EXECUTE format('INSERT INTO backup_fingerprint SELECT ''sequence'',%L,1,md5(jsonb_build_object(''last_value'',last_value,''is_called'',is_called)::text) FROM %I.%I',t.schemaname||'.'||t.sequencename,t.schemaname,t.sequencename);
 END LOOP;
END $block$;
SELECT coalesce(json_agg(r ORDER BY kind,name),'[]') FROM backup_fingerprint r;
COMMIT;
'@
}

function Read-DatabaseSchema([string]$Database, [string]$Log) {
    $dump = Invoke-DatabaseCommand -Arguments @('pg_dump','-w','-U','ecommerce','-d',$Database,
        '--schema-only','--no-owner','--no-privileges') -ErrorFile $Log
    return (($dump -split "`n" | Where-Object {
        $_ -notmatch '^\\(?:un)?restrict\s' -and $_ -notmatch '^-- (?:Dumped from|Dumped by|Started on|Completed on)\b'
    }) -join "`n").Trim()
}

function Get-ReadableRestoreList([string]$List, [string[]]$DeferredFunctionOids) {
    $functions = [Collections.Generic.List[string]]::new()
    $remaining = [Collections.Generic.List[string]]::new()
    foreach ($line in ($List -split "`n")) {
        $triggerFunction = $line -match '^\d+;\s+\d+\s+(\d+)\s+FUNCTION\s' -and $matches[1] -in $DeferredFunctionOids
        $functionMetadata = $line -match '^\d+;\s+\d+\s+\d+\s+(COMMENT|SECURITY LABEL)\s+-\s+FUNCTION\s'
        if ($triggerFunction -or $functionMetadata) { $functions.Add($line) }
        else { $remaining.Add($line) }
    }
    # Functions used by defaults/views/constraints stay before their dependents.
    # Standalone warehouse functions and trigger functions can follow the tables.
    # Keep every TOC entry and its original order within each group. pg_restore
    # performs the SQL generation; function bodies/data are never parsed or edited.
    $ordered = [Collections.Generic.List[string]]::new()
    $inserted = $false
    foreach ($line in $remaining) {
        if (-not $inserted -and $line -match '^\d+;\s+\d+\s+\d+\s+TRIGGER\s') {
            $ordered.AddRange($functions)
            $inserted = $true
        }
        $ordered.Add($line)
    }
    if (-not $inserted) { $ordered.AddRange($functions) }
    return ($ordered -join "`n") + "`n"
}

function New-ReadableDatabaseDump([string]$Database, [string]$Token, [string]$Work) {
    $archive = "/tmp/ecommerce_backup_${Token}_${Database}.dump"
    try {
        $null = Invoke-DatabaseCommand -Arguments @('pg_dump','-w','-U','ecommerce','-d',$Database,
            '--format=custom','--column-inserts','--no-owner','--no-privileges',"--file=$archive") -ErrorFile (Join-Path $Work "$Database-dump.log")
        $list = Invoke-DatabaseCommand -Arguments @('pg_restore','--list',$archive) -ErrorFile (Join-Path $Work "$Database-list.log")
        $deferredFunctions = Read-PostgresRows $Database @'
SELECT p.oid::text AS oid FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
WHERE n.nspname <> 'information_schema' AND n.nspname !~ '^pg_'
 AND NOT EXISTS(SELECT 1 FROM pg_depend d WHERE d.refclassid='pg_proc'::regclass AND d.refobjid=p.oid
   AND d.classid NOT IN('pg_trigger'::regclass,'pg_proc'::regclass))
'@
        $orderedList = Get-ReadableRestoreList -List $list -DeferredFunctionOids @($deferredFunctions | ForEach-Object oid)
        $sql = Invoke-DatabaseCommand -Arguments @('pg_restore','--no-owner','--no-privileges','--use-list=/dev/stdin','--file=-',$archive) `
            -InputText $orderedList -ErrorFile (Join-Path $Work "$Database-sql.log")
        return @"
-- Reading order: schemas, tables/views, data, keys/indexes, independent functions/triggers.
-- Restore into a NEW EMPTY database with psql. Includes Flyway history.
-- Generated by pg_dump/pg_restore; verified by a complete restore before publishing.

$sql
"@
    } finally {
        if ($archive -notmatch '^/tmp/ecommerce_backup_[a-f0-9]{8}_[A-Za-z][A-Za-z0-9_]*\.dump$') { throw 'Unsafe temporary archive path.' }
        $null = Invoke-DatabaseCommand -Arguments @('rm','-f','--',$archive) -ErrorFile (Join-Path $Work "$Database-archive-cleanup.log")
    }
}

Export-ModuleMember -Function Invoke-DatabaseCommand,Read-DatabaseState,Read-DatabaseSchema,New-ReadableDatabaseDump
