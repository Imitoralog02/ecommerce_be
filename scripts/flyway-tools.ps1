# Maintenance uses the same dependency versions packaged in the service bootJar.
function Invoke-ServiceFlyway {
    param(
        [ValidateSet('auth','catalog','order','customer','notification','inventory','payment')][string]$Service,
        [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*$')][string]$Database,
        [ValidatePattern('^(latest|[0-9]+)$')][string]$Target='latest'
    )
    $repository=Split-Path $PSScriptRoot -Parent
    $jar=Join-Path $repository "$Service-service/build/libs/$Service-service-0.1.0-SNAPSHOT.jar"
    $java=Join-Path $env:JAVA_HOME 'bin/java.exe'
    if(-not(Test-Path -LiteralPath $java) -or -not(Test-Path -LiteralPath $jar)){throw 'Build service JARs and select JAVA_HOME=JDK21 before migration'}
    $hash=(Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash.ToLowerInvariant()
    $libraries=Join-Path $repository ".local-runtime/flyway-libraries/$hash"
    if(-not(Test-Path -LiteralPath (Join-Path $libraries 'ready'))){
        New-Item -ItemType Directory -Path $libraries -Force|Out-Null
        $zip=[IO.Compression.ZipFile]::OpenRead($jar)
        try {
            foreach($entry in $zip.Entries){
                if($entry.FullName -match '^BOOT-INF/lib/([A-Za-z0-9_.+-]+\.jar)$'){
                    [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,(Join-Path $libraries $matches[1]),$true)
                }
            }
        } finally {$zip.Dispose()}
        Set-Content -LiteralPath (Join-Path $libraries 'ready') -Value $hash -Encoding ascii
    }
    $values=@{}
    if(Test-Path -LiteralPath (Join-Path $repository '.env')){
        foreach($line in Get-Content -LiteralPath (Join-Path $repository '.env')){
            if($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$'){$values[$matches[1]]=$matches[2].Trim()}
        }
    }
    foreach($name in @([Environment]::GetEnvironmentVariables('Process').Keys)){$values[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
    $prefix=$Service.ToUpperInvariant()
    $password=if($values["${prefix}_DB_PASSWORD"]){$values["${prefix}_DB_PASSWORD"]}else{$values['POSTGRES_PASSWORD']}
    $username=if($values["${prefix}_DB_USERNAME"]){$values["${prefix}_DB_USERNAME"]}else{'ecommerce'}
    $previous=[Environment]::GetEnvironmentVariable('NEORA_MIGRATION_PASSWORD','Process')
    try {
        $env:NEORA_MIGRATION_PASSWORD=$password
        & $java -cp "$libraries/*" (Join-Path $repository 'scripts/java/ServiceFlyway.java') "jdbc:postgresql://127.0.0.1:5433/$Database" $username (Join-Path $repository "$Service-service/src/main/resources/db/migration") $Target
        if($LASTEXITCODE -ne 0){throw "Flyway failed for $Service; no checksum repair or clean was attempted"}
    } finally {[Environment]::SetEnvironmentVariable('NEORA_MIGRATION_PASSWORD',$previous,'Process')}
}
