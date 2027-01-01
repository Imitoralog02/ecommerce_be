Set-StrictMode -Version Latest
$script:Repository=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
. (Join-Path $PSScriptRoot '../service-layout.ps1')
$script:Services=Get-DatabaseServiceNames

function Read-BackupJson([string]$Path) {
    if(Test-Path -LiteralPath $Path){return Get-Content -LiteralPath $Path -Raw -Encoding UTF8|ConvertFrom-Json -AsHashtable}
    return $null
}
function Write-BackupJson([string]$Path,$Value) {
    $temporary=$Path+'.'+[Guid]::NewGuid().ToString('N')+'.tmp'
    try{
        [IO.File]::WriteAllText($temporary,($Value|ConvertTo-Json -Depth 30),[Text.UTF8Encoding]::new($false))
        [IO.File]::Move($temporary,$Path,$true)
    }finally{if(Test-Path -LiteralPath $temporary){Remove-Item -LiteralPath $temporary -Force}}
}
function Assert-BackupChild([string]$Parent,[string]$Path) {
    $parentPath=[IO.Path]::GetFullPath($Parent).TrimEnd('\','/')
    $target=[IO.Path]::GetFullPath($Path)
    if(-not $target.StartsWith($parentPath+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Path is outside its dedicated backup directory'}
    $cursor=$target
    while($cursor){
        if(Test-Path -LiteralPath $cursor){
            if((Get-Item -LiteralPath $cursor -Force).Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'Backup paths must not contain symlinks or junctions'}
        }
        $cursor=[IO.Path]::GetDirectoryName($cursor)
    }
    return $target
}
function Open-BackupRoot([string]$Path,[switch]$Initialize) {
    $resolved=[IO.Path]::GetFullPath($Path)
    $null=Assert-BackupChild ([IO.Path]::GetDirectoryName($resolved)) $resolved
    if(-not(Test-Path -LiteralPath $resolved)){
        if(-not $Initialize){throw 'Backup root is not initialized; run Initialize first'}
        $null=New-Item -ItemType Directory -Path $resolved
    }
    $marker=Join-Path $resolved 'owner.json'
    $owner=Read-BackupJson $marker
    if(-not $owner){
        if(-not $Initialize -or @(Get-ChildItem -LiteralPath $resolved -Force).Count){throw 'Refusing nonempty/unowned backup root'}
        $owner=@{schema=1;id=[Guid]::NewGuid().ToString('N');repository=$script:Repository;root=$resolved}
        Write-BackupJson $marker $owner
    }
    if($owner.schema -ne 1 -or $owner.repository -ine $script:Repository -or $owner.root -ine $resolved -or $owner.id -notmatch '^[a-f0-9]{32}$'){throw 'Backup owner/root mismatch'}
    foreach($folder in @('versions','pending','logs')){
        $target=Assert-BackupChild $resolved (Join-Path $resolved $folder)
        $null=New-Item -ItemType Directory -Path $target -Force
    }
    return @{path=$resolved;owner=$owner}
}
function Enter-BackupLock([string]$Root) {
    try{return [IO.File]::Open((Join-Path $Root 'operation.lock'),[IO.FileMode]::OpenOrCreate,[IO.FileAccess]::ReadWrite,[IO.FileShare]::None)}
    catch{throw 'Another backup/verification/retention operation is active'}
}
function Assert-BackupConfig($Config) {
    if($Config.schema -ne 1 -or $Config.prefix -notmatch '^[A-Za-z][A-Za-z0-9_]*_$' -or $Config.prefix.Length -gt 40){throw 'Invalid backup database prefix'}
    if($Config.keepVersions -isnot [long] -and $Config.keepVersions -isnot [int]){throw 'Invalid retention count'}
    if($Config.keepVersions -lt 2 -or $Config.keepVersions -gt 365 -or $Config.dailyAt -notmatch '^(?:[01]\d|2[0-3]):[0-5]\d$'){throw 'Invalid retention/schedule configuration'}
    if($Config.redisContainer -notmatch '^[A-Za-z0-9][A-Za-z0-9_.-]{0,100}$'){throw 'Invalid Redis container name'}
    if($Config.dockerExecutable -notmatch '\.exe$' -or -not [IO.Path]::IsPathFullyQualified($Config.dockerExecutable)){throw 'Docker executable must be an absolute .exe path'}
    if($Config.testMode -and $Config.prefix -eq 'ecommerce_'){throw 'Test mode cannot use main databases'}
    if($Config.ContainsKey('dockerReadyTimeoutSeconds') -and (($Config.dockerReadyTimeoutSeconds -isnot [long] -and $Config.dockerReadyTimeoutSeconds -isnot [int]) -or $Config.dockerReadyTimeoutSeconds -lt 1 -or $Config.dockerReadyTimeoutSeconds -gt 900)){throw 'Docker readiness timeout must be 1..900 seconds'}
    if($Config.ContainsKey('dockerDesktopExecutable') -and $Config.dockerDesktopExecutable){
        if(-not [IO.Path]::IsPathFullyQualified($Config.dockerDesktopExecutable) -or [IO.Path]::GetFileName($Config.dockerDesktopExecutable) -ine 'Docker Desktop.exe' -or $Config.dockerContext -cne 'desktop-linux'){throw 'Docker Desktop launcher requires an absolute Docker Desktop.exe path and desktop-linux context'}
    }
}
function Get-BackupVersions($Root) {
    $versions=@()
    foreach($folder in Get-ChildItem -LiteralPath (Join-Path $Root.path 'versions') -Directory){
        $null=Assert-BackupChild $Root.path $folder.FullName
        $manifest=Read-BackupJson (Join-Path $folder.FullName 'manifest.json')
        if($manifest -and $manifest.owner -eq $Root.owner.id -and $manifest.complete -eq $true -and $manifest.id -ceq $folder.Name -and $folder.Name -cmatch '^b\d{17}-[a-f0-9]{8}$'){
            $versions+=@{id=$folder.Name;path=$folder.FullName;createdAt=$manifest.createdAt;manifest=$manifest}
        }
    }
    return @($versions|Sort-Object id -Descending)
}
function Assert-BackupSet($Root,[string]$Id) {
    if($Id -cnotmatch '^b\d{17}-[a-f0-9]{8}$'){throw 'Invalid backup version ID'}
    $folder=Assert-BackupChild $Root.path (Join-Path $Root.path "versions/$Id")
    return Assert-BackupSnapshot $Root $folder $Id $Root.owner.id
}
function Assert-BackupSnapshot($Root,[string]$Folder,[string]$Id,[string]$ExpectedOwner) {
    if($Id -cnotmatch '^b\d{17}-[a-f0-9]{8}$' -or $ExpectedOwner -cnotmatch '^[a-f0-9]{32}$'){throw 'Invalid backup snapshot identity'}
    $folder=Assert-BackupChild $Root.path $Folder
    $manifest=Read-BackupJson (Assert-BackupChild $folder (Join-Path $folder 'manifest.json'))
    if(-not $manifest -or $manifest.owner -cne $ExpectedOwner -or $manifest.id -cne $Id -or $manifest.complete -ne $true){throw 'Incomplete or foreign backup set'}
    if($manifest.prefix -cnotmatch '^[A-Za-z][A-Za-z0-9_]*_$' -or $manifest.prefix.Length -gt 40){throw 'Invalid snapshot database prefix'}
    $dbManifest=Read-BackupJson (Assert-BackupChild $folder (Join-Path $folder 'database-manifest.json'))
    if(-not $dbManifest -or $dbManifest.verified -ne $true -or $dbManifest.prefix -cne $manifest.prefix){throw 'Missing verified database manifest'}
    $snapshotServices=@($dbManifest.databases.Keys|ForEach-Object {
        if(-not $_.StartsWith($manifest.prefix,[StringComparison]::Ordinal)){throw 'Unexpected database prefix'}
        $_.Substring($manifest.prefix.Length)
    })
    # Historical five-database snapshots remain fully restorable after extraction.
    if($snapshotServices.Count -notin @(5,7) -or @($snapshotServices|Where-Object {$_ -cnotin $script:Services}).Count){throw 'Unexpected backup database set'}
    foreach($required in @('auth','catalog','customer','order','notification')){if($required -cnotin $snapshotServices){throw 'Required database snapshot missing'}}
    $expected=@('database-manifest.json','redis.rdb')+@($snapshotServices|ForEach-Object {$manifest.prefix+$_+'.sql'})
    if(@($manifest.files.Keys).Count -ne $expected.Count){throw 'Unexpected backup file set'}
    foreach($name in $expected){
        if(-not $manifest.files.ContainsKey($name)){throw 'Required backup member missing'}
        $file=Assert-BackupChild $folder (Join-Path $folder $name)
        if(-not(Test-Path -LiteralPath $file) -or (Get-Item -LiteralPath $file).Length -ne $manifest.files[$name].bytes -or (Get-FileHash -LiteralPath $file).Hash -ine $manifest.files[$name].sha256){throw "Backup member hash/size mismatch: $name"}
    }
    foreach($service in $snapshotServices){
        $name=$manifest.prefix+$service
        if(-not $dbManifest.databases.ContainsKey($name) -or $dbManifest.databases[$name].service -cne $service -or $dbManifest.databases[$name].sha256 -ine $manifest.files[$name+'.sql'].sha256){throw 'Database manifest mapping differs'}
    }
    return @{path=$folder;manifest=$manifest;databases=$dbManifest}
}
function Remove-BackupOwnedDirectory($Root,[string]$Path,[string]$Marker='manifest.json') {
    $resolved=Assert-BackupChild $Root.path $Path
    $parent=Split-Path $resolved -Parent
    if($parent -ine (Join-Path $Root.path 'versions') -and $parent -ine (Join-Path $Root.path 'pending')){throw 'Only owned version/pending children may be removed'}
    $metadata=Read-BackupJson (Join-Path $resolved $Marker)
    if(-not $metadata -or $metadata.owner -cne $Root.owner.id -or $metadata.id -cne (Split-Path $resolved -Leaf)){throw 'Cleanup ownership mismatch'}
    # Check descendants before recursive removal, so no junction is followed.
    foreach($child in Get-ChildItem -LiteralPath $resolved -Recurse -Force){$null=Assert-BackupChild $resolved $child.FullName}
    Remove-Item -LiteralPath $resolved -Recurse -Force
}
function Invoke-BackupRetention($Root,[int]$Keep) {
    if($Keep -lt 2){throw 'Keep at least two successful backup versions'}
    $versions=@(Get-BackupVersions $Root)
    $removed=@()
    foreach($version in @($versions|Select-Object -Skip $Keep)){
        $null=Assert-BackupSet $Root $version.id
        Remove-BackupOwnedDirectory $Root $version.path
        $removed+=$version.id
    }
    return ,$removed
}
function Write-BackupEvent($Root,[string]$Kind,[string]$Run,[string]$Message) {
    $path=Join-Path $Root.path 'logs/events.jsonl'
    if((Test-Path -LiteralPath $path) -and (Get-Item -LiteralPath $path).Length -ge 1MB){
        if(Test-Path -LiteralPath ($path+'.4')){Remove-Item -LiteralPath ($path+'.4') -Force}
        foreach($index in 3..1){if(Test-Path -LiteralPath ($path+".$index")){Move-Item -LiteralPath ($path+".$index") -Destination ($path+'.'+($index+1))}}
        Move-Item -LiteralPath $path -Destination ($path+'.1')
    }
    @{at=[DateTime]::UtcNow.ToString('o');kind=$Kind;run=$Run;message=$Message}|ConvertTo-Json -Compress|Add-Content -LiteralPath $path -Encoding utf8NoBOM
}
Export-ModuleMember -Function *-Backup*
