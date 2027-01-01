[CmdletBinding()]
param(
    [ValidateSet('Initialize', 'Status', 'Check', 'Backup', 'Restore', 'ERD')][string]$Action = 'Status',
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*_$')][string]$PostgresPrefix = 'ecommerce_',
    [string]$Directory = 'D:\PostgreSQL',
    [string]$File,
    [ValidatePattern('^ecommerce_[a-z0-9_]{1,50}$')][string]$TargetDatabase,
    [switch]$CleanupFailure,
    [string]$FailureLog
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'postgres-tools.ps1')
. (Join-Path $PSScriptRoot 'service-layout.ps1')
$services = Get-DatabaseServiceNames
$utf8 = [Text.UTF8Encoding]::new($false)
$previousEncoding = [Console]::OutputEncoding
$OutputEncoding = $utf8

Import-Module (Join-Path $PSScriptRoot 'backup/Postgres.psm1') -DisableNameChecking

Push-Location $root
try {
    [Console]::OutputEncoding = $utf8
    if($Action -in @('Backup','Status','ERD')) {
        $present=@($services|Where-Object {Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$PostgresPrefix$_'"})
        if($present.Count -notin @(5,7) -or @('auth','catalog','order','customer','notification'|Where-Object {$_ -notin $present}).Count){throw 'Expected a complete legacy five-database or extracted seven-database installation'}
        $services=$present
    }
    if ($Action -eq 'Initialize') {
        foreach ($service in $services) {
            $database = "$PostgresPrefix$service"
            if (-not (Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$database';")) {
                docker compose exec -T postgres createdb -w -U ecommerce $database
                if ($LASTEXITCODE -ne 0) { throw "Cannot create $database" }
            }
            Write-Output "READY $database"
        }
    } elseif ($Action -eq 'Check') {
        Test-DatabaseIntegrity -PostgresPrefix $PostgresPrefix
    } elseif ($Action -eq 'Status') {
        foreach ($service in $services) {
            $database = "$PostgresPrefix$service"
            $rows = Read-PostgresRows $database "SELECT schemaname AS module,tablename AS table_name FROM pg_tables WHERE schemaname <> 'information_schema' AND schemaname !~ '^pg_' ORDER BY schemaname,tablename"
            Write-Output "$database ($($rows.Count) tables)"
            foreach ($row in $rows) {
                $name = '"' + $row.module.Replace('"','""') + '"."' + $row.table_name.Replace('"','""') + '"'
                $count = Invoke-PostgresSql $database "SELECT count(*) FROM $name;"
                Write-Output "  $($row.module).$($row.table_name): $count"
            }
        }
    } elseif ($Action -eq 'ERD') {
        $null = New-Item -ItemType Directory -Path $Directory -Force
        foreach ($service in $services) {
            $database = "$PostgresPrefix$service"
            $columns = Read-PostgresRows $database @'
SELECT n.nspname AS module,c.relname AS table_name,a.attname AS column_name,t.typname AS data_type,
 EXISTS(SELECT 1 FROM pg_constraint k WHERE k.conrelid=c.oid AND k.contype='p' AND a.attnum=ANY(k.conkey)) AS pk,
 EXISTS(SELECT 1 FROM pg_constraint k WHERE k.conrelid=c.oid AND k.contype='f' AND a.attnum=ANY(k.conkey)) AS fk
FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
JOIN pg_attribute a ON a.attrelid=c.oid AND a.attnum>0 AND NOT a.attisdropped
JOIN pg_type t ON t.oid=a.atttypid
WHERE c.relkind='r' AND n.nspname NOT IN ('public','migration','information_schema') AND n.nspname !~ '^pg_'
ORDER BY n.nspname,c.relname,a.attnum
'@
            $relations = Read-PostgresRows $database @'
SELECT nc.nspname AS child_module,child.relname AS child_table,
 np.nspname AS parent_module,parent.relname AS parent_table,
 array_to_string(ARRAY(SELECT a.attname FROM unnest(f.conkey) WITH ORDINALITY x(n,p)
  JOIN pg_attribute a ON a.attrelid=child.oid AND a.attnum=x.n ORDER BY x.p), ',') AS columns,
 EXISTS(SELECT 1 FROM pg_constraint u WHERE u.conrelid=child.oid AND u.contype IN ('p','u')
  AND u.conkey @> f.conkey AND u.conkey <@ f.conkey) AS unique_child
FROM pg_constraint f JOIN pg_class child ON child.oid=f.conrelid
JOIN pg_namespace nc ON nc.oid=child.relnamespace JOIN pg_class parent ON parent.oid=f.confrelid
JOIN pg_namespace np ON np.oid=parent.relnamespace WHERE f.contype='f'
ORDER BY nc.nspname,child.relname,f.conname
'@
            $lines = [Collections.Generic.List[string]]::new()
            $lines.Add("# $database")
            $lines.Add('')
            $lines.Add('Generated from PostgreSQL after Flyway. Entity names use schema_table; cross-module parents keep their owning schema prefix.')
            foreach ($module in @($columns.module | Select-Object -Unique)) {
                $lines.Add('')
                $lines.Add("## $module")
                $lines.Add('')
                $lines.Add('```mermaid')
                $lines.Add('erDiagram')
                foreach ($table in @($columns | Where-Object module -eq $module | Group-Object table_name)) {
                    $lines.Add("    $($module)_$($table.Name) {")
                    foreach ($column in $table.Group) {
                        $keys = @()
                        if ($column.pk) { $keys += 'PK' }
                        if ($column.fk) { $keys += 'FK' }
                        $suffix = if ($keys.Count) { ' ' + ($keys -join ',') } else { '' }
                        $lines.Add("        $($column.data_type) $($column.column_name)$suffix")
                    }
                    $lines.Add('    }')
                }
                foreach ($relation in @($relations | Where-Object child_module -eq $module)) {
                    $cardinality = if ($relation.unique_child) { '||--o|' } else { '||--o{' }
                    $lines.Add("    $($relation.parent_module)_$($relation.parent_table) $cardinality $($relation.child_module)_$($relation.child_table) : `"$($relation.columns)`"")
                }
                $lines.Add('```')
            }
            [IO.File]::WriteAllText((Join-Path ([IO.Path]::GetFullPath($Directory)) "$service.md"),($lines -join "`n")+"`n",$utf8)
            Write-Output "ERD $service -> $Directory"
        }
    } elseif ($Action -eq 'Restore') {
        if (-not $File -or -not $TargetDatabase) { throw 'Restore requires -File and -TargetDatabase (new empty database).' }
        $File = (Resolve-Path -LiteralPath $File).Path
        $exists = Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$TargetDatabase';"
        if (-not $exists) {
            docker compose exec -T postgres createdb -w -U ecommerce --template=template0 $TargetDatabase
            if ($LASTEXITCODE -ne 0) { throw 'Cannot create restore target.' }
        }
        $objects = Invoke-PostgresSql $TargetDatabase "SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname <> 'information_schema' AND n.nspname !~ '^pg_';"
        if ($objects -ne '0') { throw 'Restore target must be EMPTY; existing data is never overwritten.' }
        Get-Content -LiteralPath $File -Raw -Encoding UTF8 |
            docker compose exec -T postgres psql -X -q -w --single-transaction -v ON_ERROR_STOP=1 -U ecommerce -d $TargetDatabase
        if ($LASTEXITCODE -ne 0) { throw 'Restore failed; transaction rolled back.' }
        Write-Output "RESTORED $TargetDatabase"
    } else {
        $Directory = [IO.Path]::GetFullPath($Directory)
        $token = [Guid]::NewGuid().ToString('N').Substring(0,8)
        $work = Join-Path $root ".local-runtime\backup-$token"
        $null = New-Item -ItemType Directory -Path $work
        $complete = $false
        $verified = [ordered]@{}
        try {
            foreach ($service in $services) {
                $database = "$PostgresPrefix$service"
                $before = Read-DatabaseState $database
                $schema = Read-DatabaseSchema $database (Join-Path $work "$service-schema.log")
                $sql = New-ReadableDatabaseDump -Database $database -Token $token -Work $work
                if (-not $sql.Contains('PostgreSQL database dump complete')) { throw 'Incomplete PostgreSQL dump.' }
                $path = Join-Path $work "$database.sql"
                [IO.File]::WriteAllText($path,$sql+"`n",$utf8)
                if ($before -cne (Read-DatabaseState $database) -or $schema -cne (Read-DatabaseSchema $database (Join-Path $work "$service-schema-after.log"))) {
                    throw 'Database changed during backup; retry while writes/migrations are idle.'
                }
                $temporary = "ecommerce_backupcheck_${token}_$service"
                $oid = $null
                if (Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$temporary';") { throw 'Verification name already exists.' }
                try {
                    $null = Invoke-DatabaseCommand -Arguments @('createdb','-w','-U','ecommerce','--template=template0',$temporary) -ErrorFile (Join-Path $work "$service-create.log")
                    $oid = Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$temporary';"
                    $null = Invoke-DatabaseCommand -Arguments @('psql','-X','-q','-w','--single-transaction','-v','ON_ERROR_STOP=1','-U','ecommerce','-d',$temporary) -InputText $sql -ErrorFile (Join-Path $work "$service-restore.log")
                    if ($before -cne (Read-DatabaseState $temporary) -or $schema -cne (Read-DatabaseSchema $temporary (Join-Path $work "$service-restored-schema.log"))) {
                        throw "Backup verification differs: $database"
                    }
                } finally {
                    if ($oid) {
                        $actual = Invoke-PostgresSql postgres "SELECT oid FROM pg_database WHERE datname='$temporary';"
                        if ($temporary -cne "ecommerce_backupcheck_${token}_$service" -or $actual -ne $oid) { throw 'Verification identity changed; cleanup stopped.' }
                        $null = Invoke-DatabaseCommand -Arguments @('dropdb','-w','-U','ecommerce',$temporary) -ErrorFile (Join-Path $work "$service-drop.log")
                    }
                }
                Write-Output "PASS $database`: tables-first SQL restored; every schema/table/row matches."
                $verified[$database]=@{service=$service;state=($before|ConvertFrom-Json);schemaSha256=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($utf8.GetBytes($schema)));sha256=(Get-FileHash -LiteralPath $path).Hash;bytes=(Get-Item -LiteralPath $path).Length}
            }
            $null = New-Item -ItemType Directory -Path $Directory -Force
            foreach ($service in $services) {
                $name = "$PostgresPrefix$service.sql"
                Copy-Item -LiteralPath (Join-Path $work $name) -Destination (Join-Path $Directory $name)
                if ((Get-FileHash -LiteralPath (Join-Path $work $name)).Hash -cne (Get-FileHash -LiteralPath (Join-Path $Directory $name)).Hash) { throw 'Published backup hash differs.' }
            }
            @{schema=1;createdAt=[DateTime]::UtcNow.ToString('o');prefix=$PostgresPrefix;verified=$true;databases=$verified}|ConvertTo-Json -Depth 12|Set-Content -LiteralPath (Join-Path $Directory 'database-manifest.json') -Encoding utf8NoBOM
            $complete = $true
            Write-Output "BACKUP COMPLETE: $Directory"
        } finally {
            if(-not $complete -and $FailureLog){
                foreach($log in Get-ChildItem -LiteralPath $work -File -Filter *.log){
                    "--- $($log.Name) ---"|Add-Content -LiteralPath $FailureLog -Encoding utf8NoBOM
                    Get-Content -LiteralPath $log.FullName -Tail 100|Add-Content -LiteralPath $FailureLog -Encoding utf8NoBOM
                }
            }
            if ($complete -or $CleanupFailure) {
                $resolved = [IO.Path]::GetFullPath($work)
                $allowed = [IO.Path]::GetFullPath((Join-Path $root '.local-runtime')) + [IO.Path]::DirectorySeparatorChar
                if (-not $resolved.StartsWith($allowed,[StringComparison]::OrdinalIgnoreCase) -or (Split-Path $resolved -Leaf) -cne "backup-$token") { throw 'Unsafe temporary path.' }
                Remove-Item -LiteralPath $resolved -Recurse -Force
            } else { Write-Output "Private failure logs retained: $work" }
        }
    }
} finally {
    [Console]::OutputEncoding = $previousEncoding
    Pop-Location
}
