# Internal structured helper. Never emits full command lines or environment values.
#requires -Version 7.2
param([ValidateSet('inventory','stop','inspect-jars','launch','find-launch')][string]$Action,[string]$RequestFile,[string]$ReplyFile)
$ErrorActionPreference='Stop'
[Console]::InputEncoding=[Text.UTF8Encoding]::new($false)
[Console]::OutputEncoding=[Text.UTF8Encoding]::new($false)
$rawRequest=if($RequestFile){[IO.File]::ReadAllText($RequestFile)}else{[Console]::In.ReadToEnd()}
$request=$rawRequest | ConvertFrom-Json
function Write-Reply([object]$Value){$json=ConvertTo-Json -InputObject $Value -Depth 8 -Compress;if($ReplyFile){[IO.File]::WriteAllText($ReplyFile,$json,[Text.UTF8Encoding]::new($false))}else{Write-Output $json}}
function Text-Hash([string]$text){[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($text))).ToLowerInvariant()}
function Metadata($p){
    $jar=$null
    if($p.CommandLine -match '(?:^|\s)"?-jar"?\s+(?:"([^"]+)"|(\S+))'){$jar=if($matches[1]){$matches[1]}else{$matches[2]}}
    @{pid=[int]$p.ProcessId;created=$p.CreationDate.ToUniversalTime().ToString('o');executable=$p.ExecutablePath;commandHash=(Text-Hash $p.CommandLine);jar=$jar}
}
if($Action -eq 'inventory'){
    $ids=@($request.pids | ForEach-Object {[int]$_} | Where-Object {$_ -gt 0} | Select-Object -Unique)
    if($ids.Count -gt 100 -or @($request.ports).Count -gt 100){throw 'Inventory bound exceeded'}
    $processes=@()
    if($ids.Count){$filter=($ids | ForEach-Object {"ProcessId=$_"}) -join ' OR ';$processes=@(Get-CimInstance Win32_Process -Filter $filter | ForEach-Object {Metadata $_})}
    $owners=@{}
    if(@($request.ports).Count){
        $connections=@(Get-NetTCPConnection -State Listen -LocalPort @($request.ports | ForEach-Object {[int]$_}) -ErrorAction SilentlyContinue)
        foreach($port in $request.ports){$owners[[string]$port]=@($connections | Where-Object LocalPort -eq $port | Select-Object -ExpandProperty OwningProcess -Unique)}
    }
    Write-Reply @{processes=$processes;ports=$owners}
}elseif($Action -eq 'find-launch'){
    if($request.launchId -notmatch '^[a-f0-9-]{36}$'){throw 'Invalid launch identity'}
    $found=@(Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object {$_.CommandLine.Contains('-Dneora.dev.launch='+$request.launchId)} | ForEach-Object {Metadata $_})
    Write-Reply -Value @($found)
}elseif($Action -eq 'launch'){
    function Quote-Argument([string]$value){
        $builder=[Text.StringBuilder]::new();[void]$builder.Append('"');$slashes=0
        foreach($character in $value.ToCharArray()){
            if($character -eq '\'){$slashes++;continue}
            if($character -eq '"'){[void]$builder.Append('\',2*$slashes+1);[void]$builder.Append('"')}
            else{[void]$builder.Append('\',$slashes);[void]$builder.Append($character)}
            $slashes=0
        }
        [void]$builder.Append('\',2*$slashes);[void]$builder.Append('"');$builder.ToString()
    }
    # Preserve env strings verbatim; ConvertFrom-Json may coerce ISO values to dates.
    $environmentJson=if($request.environmentFile){[IO.File]::ReadAllText($request.environmentFile)}else{[Text.Json.JsonDocument]::Parse($rawRequest).RootElement.GetProperty('environment').GetRawText()}
    $document=[Text.Json.JsonDocument]::Parse($environmentJson)
    try{foreach($property in $document.RootElement.EnumerateObject()){
        [Environment]::SetEnvironmentVariable($property.Name,$property.Value.GetString(),'Process')
    }}finally{$document.Dispose()}
    $launchArguments=(@($request.arguments | ForEach-Object {Quote-Argument ([string]$_)}) -join ' ')
    Add-Type -TypeDefinition @'
using System;
using System.ComponentModel;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Text;
using Microsoft.Win32.SafeHandles;
public static class DevLaunchConsole {
 [DllImport("kernel32.dll")] public static extern bool SetConsoleCtrlHandler(IntPtr handler,bool add);
 [StructLayout(LayoutKind.Sequential)] struct SecurityAttributes { public int length; public IntPtr descriptor; [MarshalAs(UnmanagedType.Bool)] public bool inherit; }
 [StructLayout(LayoutKind.Sequential,CharSet=CharSet.Unicode)] struct StartupInfo {
  public int size; public string reserved,desktop,title;
  public uint x,y,width,height,columns,rows,fill,flags; public ushort show,reservedSize;
  public IntPtr reservedPointer,input,output,error;
 }
 [StructLayout(LayoutKind.Sequential)] struct ProcessInfo { public IntPtr process,thread; public uint pid,tid; }
 [DllImport("kernel32.dll",CharSet=CharSet.Unicode,SetLastError=true)] static extern SafeFileHandle CreateFileW(string name,uint access,uint share,ref SecurityAttributes security,uint disposition,uint attributes,IntPtr template);
 [DllImport("kernel32.dll",CharSet=CharSet.Unicode,SetLastError=true)] static extern bool CreateProcessW(string application,StringBuilder command,IntPtr processAttributes,IntPtr threadAttributes,bool inherit,uint flags,IntPtr environment,string cwd,ref StartupInfo startup,out ProcessInfo process);
 [DllImport("kernel32.dll")] static extern bool CloseHandle(IntPtr handle);
 public static int Start(string executable,string arguments,string cwd,string stdout,string stderr) {
  var security=new SecurityAttributes { length=Marshal.SizeOf<SecurityAttributes>(),inherit=true };
  // FILE_APPEND_DATA only: truncating a rotated file cannot leave sparse holes.
  using var output=CreateFileW(stdout,4,7,ref security,4,128,IntPtr.Zero);
  using var error=CreateFileW(stderr,4,7,ref security,4,128,IntPtr.Zero);
  using var input=CreateFileW("NUL",0x80000000,7,ref security,3,128,IntPtr.Zero);
  if(output.IsInvalid||error.IsInvalid||input.IsInvalid)throw new Win32Exception(Marshal.GetLastWin32Error(),"Cannot open JVM log handles");
  var startup=new StartupInfo { size=Marshal.SizeOf<StartupInfo>(),flags=0x101,show=0,input=input.DangerousGetHandle(),output=output.DangerousGetHandle(),error=error.DangerousGetHandle() };
  // CREATE_NEW_CONSOLE + UNICODE_ENVIRONMENT, no detached/new-process-group flag.
  if(!CreateProcessW(executable,new StringBuilder("\""+executable+"\" "+arguments),IntPtr.Zero,IntPtr.Zero,true,0x410,IntPtr.Zero,cwd,ref startup,out var info))throw new Win32Exception(Marshal.GetLastWin32Error(),"JVM creation failed");
  CloseHandle(info.thread);CloseHandle(info.process);return checked((int)info.pid);
 }
}
'@
    # A detached parent can inherit CTRL_C ignore. Reset that flag for new JVMs.
    $signalEnabled=[DevLaunchConsole]::SetConsoleCtrlHandler([IntPtr]::Zero,$false)
    # Explicit hidden console plus append-only stdio handles support both
    # graceful Ctrl+C and rotation without inheriting RPC pipes.
    $childId=[DevLaunchConsole]::Start($request.executable,$launchArguments,$request.cwd,$request.stdout,$request.stderr)
    $child=Get-Process -Id $childId
    try{
        $process=Get-CimInstance Win32_Process -Filter "ProcessId=$($child.Id)"
        if(-not $process){throw 'JVM exited before identity capture'}
        $metadata=Metadata $process
        $metadata.consoleSignalEnabled=$signalEnabled
        Write-Reply $metadata
    }catch{if(-not $child.HasExited){$child.Kill();$null=$child.WaitForExit(10000)};throw}
}elseif($Action -eq 'stop'){
    $expected=$request.process
    $p=Get-CimInstance Win32_Process -Filter "ProcessId=$([int]$expected.pid)"
    if(-not $p){Write-Reply @{stopped=$true;alreadyExited=$true};exit 0}
    $actual=Metadata $p
    foreach($key in @('pid','executable','commandHash')){if([string]$actual[$key] -cne [string]$expected.$key){throw "Refusing stop: process identity differs ($key)"}}
    # ConvertFrom-Json can materialize ISO timestamps as DateTime in newer PS.
    if(([DateTime]$actual.created).ToUniversalTime().Ticks -ne ([DateTime]$expected.created).ToUniversalTime().Ticks){throw 'Refusing stop: process creation differs'}
    $handle=Get-Process -Id $expected.pid
    if([Math]::Abs(($handle.StartTime.ToUniversalTime()-$p.CreationDate.ToUniversalTime()).TotalMilliseconds) -gt 1){throw 'Refusing stop: PID was reused'}
    Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class DevConsole {
 [DllImport("kernel32.dll", SetLastError=true)] public static extern bool FreeConsole();
 [DllImport("kernel32.dll", SetLastError=true)] public static extern bool AttachConsole(uint id);
 [DllImport("kernel32.dll")] public static extern uint GetConsoleProcessList(uint[] list,uint length);
 [DllImport("kernel32.dll")] public static extern bool SetConsoleCtrlHandler(IntPtr handler,bool add);
 [DllImport("kernel32.dll",SetLastError=true)] public static extern bool GenerateConsoleCtrlEvent(uint signal,uint group);
}
'@
    $graceful=$false
    try{
        $null=[DevConsole]::FreeConsole()
        if([DevConsole]::AttachConsole([uint32]$expected.pid)){
            $members=[uint32[]]::new(64);$count=[DevConsole]::GetConsoleProcessList($members,64)
            # Never broadcast into a terminal shared with a user, manager or other JVM.
            $other=@($members | Select-Object -First ([Math]::Min($count,64)) | Where-Object {$_ -ne [uint32]$expected.pid -and $_ -ne [uint32]$PID})
            if($count -gt 0 -and $count -le 64 -and -not $other.Count){
                $null=[DevConsole]::SetConsoleCtrlHandler([IntPtr]::Zero,$true)
                if([DevConsole]::GenerateConsoleCtrlEvent(0,0)){$graceful=$handle.WaitForExit(10000)}
            }
        }
    }finally{$null=[DevConsole]::FreeConsole()}
    if(-not $graceful -and -not $handle.HasExited){
        # Kill only the previously opened/verified process handle, never a tree/name.
        $handle.Kill();if(-not $handle.WaitForExit(10000)){throw 'Verified process did not stop'}
    }
    Write-Reply @{stopped=$true;graceful=$graceful;forced=(-not $graceful)}
}else{
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $output=@()
    foreach($file in $request.files){
        $zip=[IO.Compression.ZipFile]::OpenRead($file.path)
        try{
            $class='com/neora/'+$file.name+'/'+$file.main+'.class'
            if(-not($zip.Entries.FullName -contains $class) -and -not($zip.Entries.FullName -contains "BOOT-INF/classes/$class")){throw 'Artifact has the wrong service entrypoint'}
            $migrationEntries=@($zip.Entries | Where-Object {$_.FullName -match '^(BOOT-INF/classes/)?db/migration/[^/]+\.sql$'} | Sort-Object FullName)
            $lines=@()
            foreach($entry in $migrationEntries){$stream=$entry.Open();try{$digest=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream)).ToLowerInvariant()}finally{$stream.Dispose()};$lines+=($entry.FullName.Replace('BOOT-INF/classes/','')+':'+$digest)}
            $output+=@{name=$file.name;migrationsHash=(Text-Hash ($lines -join "`n"));migrations=$migrationEntries.Count}
        }finally{$zip.Dispose()}
    }
    Write-Reply -Value @($output)
}
