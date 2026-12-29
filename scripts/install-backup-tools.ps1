#requires -Version 7.2
[CmdletBinding()]
param([switch]$IncludeTestTools)
$ErrorActionPreference='Stop'
if(-not $IsWindows -or [Runtime.InteropServices.RuntimeInformation]::OSArchitecture -ne 'X64'){throw 'This installer requires Windows x64'}
$repository=Split-Path $PSScriptRoot -Parent
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Core.psm1') -Force -DisableNameChecking
$root=Assert-BackupChild $repository (Join-Path $repository '.local-runtime/backup-tools')
$marker=Join-Path $root 'owner.json'
if(Test-Path -LiteralPath $root){
    $owner=Read-BackupJson $marker
    if(-not $owner -or $owner.kind -cne 'neora-backup-tools' -or $owner.repository -ine $repository){throw 'Tool directory ownership differs'}
}else{
    $null=New-Item -ItemType Directory -Path $root -Force
    Write-BackupJson $marker @{kind='neora-backup-tools';repository=$repository;schema=1}
}
$version='0.20.0'
$expected='bba9061c3dce081701ab353ec8cb73a78be73b71a538aad560f2d1067602b7fe'
$folder=Assert-BackupChild $root (Join-Path $root ('restic-'+$version))
$null=New-Item -ItemType Directory -Path $folder -Force
$metadata=Join-Path $folder 'verified.json'
$exe=Join-Path $folder 'restic.exe'
if(Test-Path -LiteralPath $exe){
    $known=Read-BackupJson $metadata
    if(-not $known -or $known.archiveSha256 -cne $expected -or (Get-FileHash -LiteralPath $exe).Hash -ine $known.executableSha256){throw 'Existing restic binary verification differs'}
}else{
    $zip=Join-Path $folder ('download-'+[Guid]::NewGuid().ToString('N')+'.zip')
    try{
        Invoke-WebRequest -Uri "https://github.com/restic/restic/releases/download/v$version/restic_${version}_windows_amd64.zip" -OutFile $zip
        if((Get-FileHash -LiteralPath $zip).Hash -ine $expected){throw 'Official restic archive checksum differs'}
        $archive=[IO.Compression.ZipFile]::OpenRead($zip)
        try{
            $entry=@($archive.Entries|Where-Object FullName -ceq "restic_${version}_windows_amd64.exe")
            if($entry.Count -ne 1){throw 'Unexpected restic archive layout'}
            $archiveStream=$entry[0].Open();$output=[IO.File]::Open($exe,[IO.FileMode]::CreateNew)
            try{$archiveStream.CopyTo($output)}finally{$archiveStream.Dispose();$output.Dispose()}
        }finally{$archive.Dispose()}
        Write-BackupJson $metadata @{version=$version;archiveSha256=$expected;executableSha256=(Get-FileHash -LiteralPath $exe).Hash;source='https://github.com/restic/restic/releases/tag/v0.20.0'}
    }finally{if(Test-Path -LiteralPath $zip){Remove-Item -LiteralPath $zip -Force}}
}
$npm=(Get-Command npm.cmd -CommandType Application|Select-Object -First 1).Source
$arguments=@('ci','--prefix',(Join-Path $PSScriptRoot 'backup-delivery'),'--ignore-scripts','--no-audit','--no-fund')
if(-not $IncludeTestTools){$arguments+='--omit=dev'}
& $npm @arguments
if($LASTEXITCODE -ne 0){throw 'Backup SMTP dependency install failed'}
@{resticExecutable=$exe;resticSha256=(Get-FileHash -LiteralPath $exe).Hash;version=$version;nodeExecutable=(Get-Command node.exe -CommandType Application|Select-Object -First 1).Source}|ConvertTo-Json
