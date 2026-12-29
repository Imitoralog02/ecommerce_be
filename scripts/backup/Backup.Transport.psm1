Set-StrictMode -Version Latest
Import-Module (Join-Path $PSScriptRoot 'Backup.Core.psm1') -DisableNameChecking

function Invoke-BackupTool([string]$Executable,[string[]]$Arguments,[hashtable]$Environment=@{},[string]$InputJson,[string]$BinaryFile,[int]$TimeoutSeconds=120) {
    $start=[Diagnostics.ProcessStartInfo]::new($Executable)
    $start.UseShellExecute=$false;$start.CreateNoWindow=$true
    $start.RedirectStandardInput=$true;$start.RedirectStandardOutput=$true;$start.RedirectStandardError=$true
    foreach($key in @($start.Environment.Keys)){if($key -match '^(RESTIC_|AWS_)'){$null=$start.Environment.Remove($key)}}
    foreach($key in $Environment.Keys){$start.Environment[$key]=[string]$Environment[$key]}
    foreach($arg in $Arguments){$start.ArgumentList.Add($arg)}
    $process=[Diagnostics.Process]::new();$process.StartInfo=$start;$file=$null;$started=$false
    try{
        if(-not $process.Start()){throw 'Backup delivery tool could not start'};$started=$true
        $errorTask=$process.StandardError.ReadToEndAsync()
        if($BinaryFile){$file=[IO.File]::Open($BinaryFile,[IO.FileMode]::CreateNew);$outputTask=$process.StandardOutput.BaseStream.CopyToAsync($file)}
        else{$outputTask=$process.StandardOutput.ReadToEndAsync()}
        if($InputJson){$process.StandardInput.Write($InputJson)};$process.StandardInput.Close()
        if(-not $process.WaitForExit($TimeoutSeconds*1000)){$process.Kill($true);$process.WaitForExit();throw 'Backup delivery tool timed out'}
        $output=$outputTask.GetAwaiter().GetResult();$null=$errorTask.GetAwaiter().GetResult()
        if(-not $BinaryFile -and ([string]$output).Length -gt 8MB){throw 'Unexpected delivery tool output size'}
        return @{exitCode=$process.ExitCode;output=[string]$output}
    }finally{
        if($started -and -not $process.HasExited){$process.Kill($true);$process.WaitForExit()}
        if($file){$file.Dispose()};$process.Dispose()
    }
}
function Initialize-BackupDelivery($Root) {
    $path=Assert-BackupChild $Root.path (Join-Path $Root.path 'delivery.json')
    if(Test-Path -LiteralPath $path){throw 'Delivery configuration exists; edit it deliberately'}
    $repo=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
    $tool=Join-Path $repo '.local-runtime/backup-tools/restic-0.20.0/restic.exe'
    $digest=if(Test-Path -LiteralPath $tool){(Get-FileHash -LiteralPath $tool).Hash}else{''}
    $config=@{schema=1;nodeExecutable=(Get-Command node.exe -CommandType Application|Select-Object -First 1).Source;
        offsite=@{enabled=$false;executable=$tool;sha256=$digest;repository='';repositoryId='';sourceOwner=$Root.owner.id;keepVersions=30;timeoutSeconds=600;maxDownloadBytes=20GB;region='auto'};
        email=@{enabled=$false;host='smtp.example.invalid';port=587;secure=$false;from='backup@example.invalid';to='operator@example.invalid';user=''};
        monitor=@{localMaxAgeHours=36;remoteMaxAgeHours=36;repeatAfterHours=6}}
    Write-BackupJson $path $config
    return @{configured=$false;path=$path;message='Disabled template created; configure real storage and SMTP before enabling'}
}
function Get-BackupDeliveryConfig($Root) {
    $file=Assert-BackupChild $Root.path (Join-Path $Root.path 'delivery.json')
    $value=Read-BackupJson $file
    if(-not $value){return $null}
    if($value.schema -ne 1 -or $value.offsite.enabled -isnot [bool] -or $value.email.enabled -isnot [bool]){throw 'Invalid delivery configuration schema'}
    foreach($name in @('localMaxAgeHours','remoteMaxAgeHours','repeatAfterHours')){
        if($value.monitor[$name] -isnot [int] -and $value.monitor[$name] -isnot [long]){throw 'Invalid monitor interval'}
        if($value.monitor[$name] -lt 1 -or $value.monitor[$name] -gt 720){throw 'Invalid monitor interval'}
    }
    return $value
}
function Set-BackupSecret($Root,[string]$Name,[Security.SecureString]$Value) {
    if($Name -notin @('RESTIC_PASSWORD','AWS_ACCESS_KEY_ID','AWS_SECRET_ACCESS_KEY','AWS_SESSION_TOKEN','SMTP_PASSWORD')){throw 'Unsupported backup secret name'}
    if(-not $IsWindows){throw 'Backup credentials use Windows current-user DPAPI'}
    if(-not $Value -or $Value.Length -eq 0){throw 'Secret must not be empty'}
    if($Name -ceq 'RESTIC_PASSWORD' -and $Value.Length -lt 16){throw 'Restic password must contain at least 16 characters'}
    $path=Assert-BackupChild $Root.path (Join-Path $Root.path 'delivery.secrets.json')
    $state=Read-BackupJson $path
    if(-not $state){$state=@{schema=1;owner=$Root.owner.id;items=@{}}}
    if($state.owner -cne $Root.owner.id -or $state.schema -ne 1){throw 'Secret ownership differs'}
    $state.items[$Name]=ConvertFrom-SecureString $Value
    Write-BackupJson $path $state
    return @{stored=$Name;protection='Windows DPAPI current user';valueDisclosed=$false}
}
function Get-BackupSecret($Root,[string]$Name,[switch]$Optional) {
    $path=Assert-BackupChild $Root.path (Join-Path $Root.path 'delivery.secrets.json')
    $state=Read-BackupJson $path
    if(-not $state -or -not $state.items.ContainsKey($Name)){if($Optional){return ''};throw "Backup secret not configured: $Name"}
    if($state.owner -cne $Root.owner.id -or $state.schema -ne 1){throw 'Secret ownership differs'}
    try{
        $secure=ConvertTo-SecureString $state.items[$Name]
        $ptr=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
        try{return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)}finally{[Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr);$secure.Dispose()}
    }catch{throw "Backup secret cannot be decrypted for this Windows user: $Name"}
}
function Assert-BackupRemoteConfig($Root,$Config,$Delivery,[switch]$Initializing) {
    $remote=$Delivery.offsite
    if($remote.sourceOwner -cnotmatch '^[a-f0-9]{32}$' -or $remote.keepVersions -lt 2 -or $remote.keepVersions -gt 365){throw 'Invalid offsite ownership/retention'}
    if($remote.timeoutSeconds -lt 10 -or $remote.timeoutSeconds -gt 3600 -or $remote.maxDownloadBytes -lt 1024 -or $remote.maxDownloadBytes -gt 1TB){throw 'Invalid offsite limits'}
    if(-not [IO.Path]::IsPathFullyQualified($remote.executable) -or $remote.sha256 -cnotmatch '^[A-Fa-f0-9]{64}$' -or -not(Test-Path -LiteralPath $remote.executable) -or (Get-FileHash -LiteralPath $remote.executable).Hash -ine $remote.sha256){throw 'Pinned restic executable differs or is not installed'}
    if($Config.testMode){
        if(-not [IO.Path]::IsPathFullyQualified($remote.repository)){throw 'Fixture repository must be an absolute local path'}
        $null=Assert-BackupChild ([IO.Path]::GetDirectoryName($Root.path)) $remote.repository
        if($remote.repository -ieq $Root.path -or $remote.repository.StartsWith($Root.path+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Fixture repository must be outside backup root'}
    }elseif($remote.repository.StartsWith('s3:https://',[StringComparison]::Ordinal)){
        $uri=$null
        if(-not [Uri]::TryCreate($remote.repository.Substring(3),[UriKind]::Absolute,[ref]$uri) -or $uri.UserInfo -or $uri.Query -or $uri.Fragment -or $uri.IsLoopback -or $uri.Host -match '\.(invalid|example|test)$' -or $uri.AbsolutePath.Trim('/').Length -eq 0){throw 'Configure a real HTTPS S3 repository without embedded credentials'}
    }elseif($remote.repository -match '^\\\\([^\\]+)\\[^\\]+\\.+'){
        $server=$Matches[1];$address=$null
        $localAddress=[Net.IPAddress]::TryParse($server,[ref]$address) -and [Net.IPAddress]::IsLoopback($address)
        if($server -notmatch '^[A-Za-z0-9][A-Za-z0-9_.-]*$' -or $server -in @('localhost','localhost.localdomain',$env:COMPUTERNAME) -or $localAddress -or $server.StartsWith($env:COMPUTERNAME+'.',[StringComparison]::OrdinalIgnoreCase)){throw 'UNC backup must point to another machine'}
    }else{throw 'Production offsite repository must use HTTPS S3 or a separate-machine UNC path'}
    if(-not $Initializing -and $remote.repositoryId -cnotmatch '^[a-f0-9]{64}$'){throw 'Offsite repository ID must be pinned after initialization'}
}
Export-ModuleMember -Function Invoke-BackupTool,Initialize-BackupDelivery,Get-BackupDeliveryConfig,Set-BackupSecret,Get-BackupSecret,Assert-BackupRemoteConfig
