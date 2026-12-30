Set-StrictMode -Version Latest

function Invoke-BackupEngineProbe([string]$Executable,[string[]]$Arguments,[int]$TimeoutMilliseconds) {
    $start=[Diagnostics.ProcessStartInfo]::new($Executable)
    $start.UseShellExecute=$false;$start.CreateNoWindow=$true
    $start.RedirectStandardOutput=$true;$start.RedirectStandardError=$true
    foreach($argument in $Arguments){$start.ArgumentList.Add($argument)}
    $process=[Diagnostics.Process]::new();$process.StartInfo=$start;$started=$false
    try{
        $null=$process.Start();$started=$true
        $output=$process.StandardOutput.ReadToEndAsync();$errors=$process.StandardError.ReadToEndAsync()
        if(-not $process.WaitForExit($TimeoutMilliseconds)){
            $process.Kill();$process.WaitForExit()
            $null=$output.GetAwaiter().GetResult();$null=$errors.GetAwaiter().GetResult()
            return $false
        }
        $version=$output.GetAwaiter().GetResult().Trim();$null=$errors.GetAwaiter().GetResult()
        return ($process.ExitCode -eq 0 -and $version -match '^\d+\.\d+(?:\.\d+)?(?:[-+][A-Za-z0-9.-]+)?$')
    }finally{
        if($started -and -not $process.HasExited){$process.Kill();$process.WaitForExit()}
        $process.Dispose()
    }
}

function Start-BackupDesktop([string]$Executable) {
    # Never stop/restart the engine or change Docker/Windows autostart settings.
    $running=@(Get-Process -Name 'Docker Desktop' -ErrorAction SilentlyContinue|Where-Object {$_.Path -ieq $Executable})
    if(-not $running.Count){
        $null=Start-Process -FilePath $Executable -ArgumentList '--minimized' -WindowStyle Hidden -PassThru
    }
}

function Wait-BackupDocker($Config,[string]$Log) {
    if(-not(Test-Path -LiteralPath $Config.dockerExecutable -PathType Leaf)){throw 'Pinned Docker CLI is missing; inspect backup config'}
    $seconds=if($Config.ContainsKey('dockerReadyTimeoutSeconds')){[int]$Config.dockerReadyTimeoutSeconds}else{300}
    if($seconds -lt 1 -or $seconds -gt 900){throw 'Docker readiness timeout must be 1..900 seconds'}
    $clock=[Diagnostics.Stopwatch]::StartNew();$attempt=0;$desktopRequested=$false
    while($clock.Elapsed.TotalSeconds -lt $seconds){
        $attempt++
        $remaining=[Math]::Max(1,[int][Math]::Ceiling($seconds*1000-$clock.Elapsed.TotalMilliseconds))
        if(Invoke-BackupEngineProbe $Config.dockerExecutable @('version','--format','{{.Server.Version}}') ([Math]::Min(10000,$remaining))){
            "Docker Engine ready after $attempt probe(s)."|Add-Content -LiteralPath $Log -Encoding utf8NoBOM
            return
        }
        if(-not $desktopRequested -and $Config.ContainsKey('dockerDesktopExecutable') -and $Config.dockerDesktopExecutable){
            if($Config.dockerContext -cne 'desktop-linux' -or -not(Test-Path -LiteralPath $Config.dockerDesktopExecutable -PathType Leaf)){throw 'Pinned Docker Desktop launcher/context is unavailable'}
            $desktopRequested=$true
            Start-BackupDesktop $Config.dockerDesktopExecutable
            'Requested Docker Desktop readiness; no running engine was stopped.'|Add-Content -LiteralPath $Log -Encoding utf8NoBOM
        }
        if($attempt -eq 1){'Waiting for the pinned Docker Engine; no backup/restore resources created yet.'|Add-Content -LiteralPath $Log -Encoding utf8NoBOM}
        $remaining=[int][Math]::Ceiling($seconds*1000-$clock.Elapsed.TotalMilliseconds)
        if($remaining -gt 0){Start-Sleep -Milliseconds ([Math]::Min(5000,$remaining))}
    }
    throw 'Docker Engine did not become ready within the configured deadline; last good backup retained. Start Docker Desktop in the scheduled Windows user session and retry.'
}

Export-ModuleMember -Function Wait-BackupDocker
