#requires -Version 7.2
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$module=Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Readiness.psm1') -Force -PassThru
Import-Module (Join-Path $PSScriptRoot 'backup/Backup.Core.psm1') -Force -DisableNameChecking
$directory=Join-Path ([IO.Path]::GetTempPath()) ('neora-backup-readiness-'+[Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $directory|Out-Null
$pwsh=(Get-Process -Id $PID).Path
$passed=0
function Check([bool]$Condition,[string]$Message){if(-not $Condition){throw $Message}}
function Pass([string]$Message){$script:passed++;Write-Output "PASS $Message"}
function Refuse([scriptblock]$Action){$failed=$false;try{& $Action}catch{$failed=$true};Check $failed 'Expected failure'}
try{
    # Real child process probes: not mocked readiness results.
    Check (& $module {param($exe) Invoke-BackupEngineProbe $exe @('-NoProfile','-Command',"[Console]::WriteLine('29.10.1')") 10000} $pwsh) 'Healthy version probe failed'
    Check (-not (& $module {param($exe) Invoke-BackupEngineProbe $exe @('-NoProfile','-Command',"[Console]::WriteLine('29.10.1');exit 1") 10000} $pwsh)) 'Nonzero probe accepted'
    Check (-not (& $module {param($exe) Invoke-BackupEngineProbe $exe @('-NoProfile','-Command',"[Console]::WriteLine('<no value>')") 10000} $pwsh)) 'Client-only/no-server output accepted'
    Pass 'probe requires successful server version, not merely a working Docker client'

    $pidFile=Join-Path $directory 'child.pid'
    $hangScript=Join-Path $directory 'hang.ps1'
    [IO.File]::WriteAllText($hangScript,'[IO.File]::WriteAllText($args[0],[string]$PID); Start-Sleep -Seconds 60')
    $clock=[Diagnostics.Stopwatch]::StartNew()
    Check (-not (& $module {param($exe,$file,$pidFile) Invoke-BackupEngineProbe $exe @('-NoProfile','-File',$file,$pidFile) 2000} $pwsh $hangScript $pidFile)) 'Hanging probe accepted'
    Check ($clock.Elapsed.TotalSeconds -lt 10) 'Probe did not respect its deadline'
    if(Test-Path $pidFile){Check (-not(Get-Process -Id ([int][IO.File]::ReadAllText($pidFile)) -ErrorAction SilentlyContinue)) 'Timed-out probe child remains'}
    Pass 'hung CLI is bounded and only its own probe process is stopped'

    & $module {
        $script:probeCalls=0;$script:desktopCalls=0;$script:readyAfter=1
        function script:Invoke-BackupEngineProbe($Executable,$Arguments,$TimeoutMilliseconds){
            if(($Arguments -join '|') -cne 'version|--format|{{.Server.Version}}'){throw 'Unexpected readiness command'}
            $script:probeCalls++;return ($script:probeCalls -ge $script:readyAfter)
        }
        function script:Start-BackupDesktop($Executable){$script:desktopCalls++}
    }
    $config=@{dockerExecutable=$pwsh;dockerReadyTimeoutSeconds=1;dockerContext='desktop-linux';dockerDesktopExecutable=$pwsh}
    Wait-BackupDocker $config (Join-Path $directory 'ready.log')
    Check ((& $module {$script:probeCalls}) -eq 1 -and (& $module {$script:desktopCalls}) -eq 0) 'Healthy engine would be launched/restarted'
    Pass 'healthy engine is untouched even when Desktop launch is configured'

    & $module {$script:probeCalls=0;$script:desktopCalls=0;$script:readyAfter=2}
    $config.dockerReadyTimeoutSeconds=7
    Wait-BackupDocker $config (Join-Path $directory 'delayed.log')
    Check ((& $module {$script:probeCalls}) -eq 2 -and (& $module {$script:desktopCalls}) -eq 1) 'Delayed startup did not recover with one launch request'
    Pass 'transient engine failure recovers after bounded waiting with one Desktop launch request'

    & $module {$script:probeCalls=0;$script:desktopCalls=0;$script:readyAfter=[int]::MaxValue}
    $config.dockerReadyTimeoutSeconds=1
    Refuse {Wait-BackupDocker $config (Join-Path $directory 'timeout.log')}
    Check ((& $module {$script:desktopCalls}) -eq 1) 'Unready engine caused repeated Desktop launches'
    Pass 'permanent engine failure exits without pretending to create a backup'

    $null=$config.Remove('dockerDesktopExecutable')
    & $module {$script:desktopCalls=0}
    Refuse {Wait-BackupDocker $config (Join-Path $directory 'manual.log')}
    Check ((& $module {$script:desktopCalls}) -eq 0) 'Unconfigured launcher invoked'
    $config.dockerExecutable=Join-Path $directory 'missing.exe'
    Refuse {Wait-BackupDocker $config (Join-Path $directory 'missing.log')}
    Pass 'missing CLI fails fast and unconfigured launcher stays disabled'

    $valid=@{schema=1;prefix='fixture_';keepVersions=2;dailyAt='02:00';redisContainer='fixture';dockerExecutable=$pwsh;dockerContext='desktop-linux';testMode=$true}
    Assert-BackupConfig $valid
    foreach($value in @(0,901,'300')){$valid.dockerReadyTimeoutSeconds=$value;Refuse {Assert-BackupConfig $valid}}
    $valid.dockerReadyTimeoutSeconds=300
    $valid.dockerDesktopExecutable='relative/Docker Desktop.exe';Refuse {Assert-BackupConfig $valid}
    $valid.dockerDesktopExecutable=Join-Path $directory 'Docker Desktop.exe';$valid.dockerContext='foreign';Refuse {Assert-BackupConfig $valid}
    Pass 'legacy config supported; timeout and pinned Desktop/context validation reject unsafe settings'
    Write-Output "BACKUP READINESS TESTS PASSED: $passed scenarios; no real engine/service/database action."
}finally{
    $absolute=[IO.Path]::GetFullPath($directory)
    $parent=[IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')+'\'
    if(-not $absolute.StartsWith($parent,[StringComparison]::OrdinalIgnoreCase) -or (Split-Path $absolute -Leaf) -notmatch '^neora-backup-readiness-[a-f0-9]{32}$'){throw 'Unsafe test cleanup boundary'}
    Remove-Item -LiteralPath $absolute -Recurse -Force
}
