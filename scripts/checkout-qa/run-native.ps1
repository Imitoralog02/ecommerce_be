#requires -Version 7.2
param([Parameter(Mandatory)][string]$QaRoot)
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$repository=Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
Import-Module (Join-Path $repository 'scripts/backup/Backup.Core.psm1') -Force -DisableNameChecking
$taskDirectory=Assert-BackupChild (Join-Path $repository '.local-runtime/checkout-resilience') $QaRoot
$owner=Read-BackupJson (Join-Path $taskDirectory 'owner.json')
if($owner.id -cne (Split-Path $taskDirectory -Leaf) -or [IO.Path]::GetFullPath($owner.repository) -ine $repository){throw 'QA root ownership differs'}
$project=Join-Path $taskDirectory 'frontend'
Import-Module (Join-Path $project 'tools/native_runner/NativeRunner.psm1') -Force
$properties=Get-Content (Join-Path $project 'android/local.properties')
function LocalProperty([string]$Name){$entry=@($properties|Where-Object {$_.StartsWith($Name+'=')});if($entry.Count -ne 1){throw 'Missing Android toolchain property'};return $entry[0].Substring($Name.Length+1).Replace(([string][char]92+[char]92),[string][char]92).Replace(([string][char]92+':'),':')}
$android=LocalProperty 'sdk.dir';$flutterSdk=LocalProperty 'flutter.sdk'
$adb=Join-Path $android 'platform-tools/adb.exe'
$aapt=(Get-ChildItem (Join-Path $android 'build-tools/*/aapt.exe')|Sort-Object FullName -Descending|Select-Object -First 1).FullName
$dart=Join-Path $flutterSdk 'bin/cache/dart-sdk/bin/dart.exe'
$flutter=Join-Path $flutterSdk 'bin/cache/flutter_tools.snapshot'
$defines=Read-BackupJson (Join-Path $taskDirectory 'defines.private.json')
if(-not $defines.E2E_CHECKOUT_RESILIENCE -or $defines.E2E_RUN_ID -cne $owner.id -or $defines.API_BASE_URL -cne 'http://10.0.2.2:18180/api/v1'){throw 'Only isolated checkout QA definitions accepted'}
$sourceApk=Join-Path $project 'build/app/outputs/flutter-apk/app-dev-debug.apk'
$apk=Join-Path $taskDirectory 'checkout-qa.private.apk'
$identity=ConvertFrom-ApkBadging (Invoke-NativeProcess $aapt @('dump','badging',$sourceApk) $project).Output
Assert-QaApkIdentity $identity
Copy-Item -LiteralPath $sourceApk -Destination $apk
$pin=(Get-FileHash $apk).Hash
$qa='com.ecommerce.app.ecommerce_fe.e2e';$device='emulator-5554'
$existing=Invoke-CheckedAdb $adb $device @('shell','pm','list','packages',$qa) $project
if(($existing -split "`n") -ccontains ('package:'+$qa)){throw 'QA package already present; inspect owner before running'}
if((Invoke-CheckedAdb $adb $device @('shell','getprop','ro.kernel.qemu') $project) -cne '1'){throw 'Only emulator allowed'}
$before=Get-ProtectedAppSnapshot $adb $device $project
$before|ConvertTo-Json -Depth 6|Set-Content (Join-Path $taskDirectory 'native-before.private.json')
$readLock=[IO.File]::Open($apk,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
$process=$null;$outputStream=$null;$errorStream=$null;$success=$false;$restarted=$false
$result=@{apkPackage=$identity.Package;apkSha256=$pin;qaOnly=$true;actualProcessRestart=$false;normalAppUnchanged=$false;qaRemoved=$false}
function Start-Drive([string]$Stage){
 $start=[Diagnostics.ProcessStartInfo]::new($dart);$start.UseShellExecute=$false;$start.CreateNoWindow=$true;$start.WorkingDirectory=$project;$start.RedirectStandardOutput=$true;$start.RedirectStandardError=$true
 foreach($arg in @($flutter,'drive','--no-pub','--debug','--keep-app-running',"--device-id=$device","--use-application-binary=$apk",('--driver='+ (Join-Path $project 'test_driver/android_integration.dart')),('--target='+ (Join-Path $project 'integration_test/checkout_resilience_test.dart')))){$start.ArgumentList.Add($arg)}
 $script:process=[Diagnostics.Process]::new();$script:process.StartInfo=$start;$null=$script:process.Start()
 $script:log=Join-Path $taskDirectory ($Stage+'.private.log')
 $script:outputStream=[IO.File]::Open($log,[IO.FileMode]::Create,[IO.FileAccess]::Write,[IO.FileShare]::ReadWrite)
 $script:errorStream=[IO.File]::Open(($log+'.stderr'),[IO.FileMode]::Create,[IO.FileAccess]::Write,[IO.FileShare]::ReadWrite)
 $script:outCopy=$process.StandardOutput.BaseStream.CopyToAsync($outputStream);$script:errCopy=$process.StandardError.BaseStream.CopyToAsync($errorStream)
}
function Finish-Drive(){
 if(-not $process.WaitForExit(30000)){$process.Kill($true);$process.WaitForExit()}
 $null=$outCopy.GetAwaiter().GetResult();$null=$errCopy.GetAwaiter().GetResult();$code=$process.ExitCode
 $outputStream.Dispose();$errorStream.Dispose();$process.Dispose();$script:process=$null;$script:outputStream=$null;$script:errorStream=$null
 return $code
}
try{
 Start-Drive 'native-first'
 $deadline=[DateTime]::UtcNow.AddMinutes(7)
 while(-not $process.HasExited -and [DateTime]::UtcNow -lt $deadline){
  if((Get-Content $log -Raw -ErrorAction SilentlyContinue) -like '*CHECKOUT_QA RESTART_READY*'){break}
  Start-Sleep -Milliseconds 500
 }
 if((Get-Content $log -Raw) -notlike '*CHECKOUT_QA RESTART_READY*'){throw 'First native stage failed before the guarded restart checkpoint; inspect private log'}
 $qaPid=Invoke-CheckedAdb $adb $device @('shell','pidof',$qa) $project
 if($qaPid -notmatch '^[0-9]+$'){throw 'QA process not running at restart checkpoint'}
 $qaUid=Invoke-CheckedAdb $adb $device @('exec-out','run-as',$qa,'id','-u') $project
 $null=Invoke-CheckedAdb $adb $device @('shell','am','force-stop',$qa) $project
 $result.firstDriveExpectedDisconnect=Finish-Drive
 $restarted=$true;$result.actualProcessRestart=$true
 Write-Output 'QA process force-stopped after server commit; original app never targeted.'
 Start-Drive 'native-restarted'
 $deadline=[DateTime]::UtcNow.AddMinutes(4)
 while(-not $process.HasExited -and [DateTime]::UtcNow -lt $deadline){Start-Sleep -Milliseconds 500}
 if(-not $process.HasExited){throw 'Restarted native stage timed out'}
 $code=Finish-Drive;$result.secondDriveExit=$code
 if($code -ne 0){throw 'Restarted native stage failed; inspect private log'}
 if((Invoke-CheckedAdb $adb $device @('exec-out','run-as',$qa,'id','-u') $project) -cne $qaUid){throw 'QA UID changed across process restart'}
 if((Get-Content $log -Raw) -notlike '*actual_process_restart_restores_session_and_recovers_exact_order_without_resubmitting*'){throw 'Restart recovery assertion did not run'}
 $success=$true
}finally{
 if($process){if(-not $process.HasExited){$process.Kill($true);$process.WaitForExit()};$null=Finish-Drive}
 $readLock.Dispose()
 Remove-QaTestPackage $adb $device $project -Package $qa;$result.qaRemoved=$true
 $after=Get-ProtectedAppSnapshot $adb $device $project
 $after|ConvertTo-Json -Depth 6|Set-Content (Join-Path $taskDirectory 'native-after.private.json')
 try{Assert-ProtectedAppUnchanged $before $after;$result.normalAppUnchanged=$true}finally{
  $result.nativeScenariosPassed=$success;$result.at=[DateTime]::UtcNow.ToString('o');$result|ConvertTo-Json -Depth 6|Set-Content (Join-Path $taskDirectory 'native-result.json')
 }
}
Write-Output 'Native checkout resilience passed both phases; QA removed and normal app identity/data unchanged.'
