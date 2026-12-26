param(
    [Parameter(Mandatory)][string]$Manifest,
    [Parameter(Mandatory)][string]$VerifiedBackupDirectory
)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'postgres-tools.ps1')
$inputData=Get-Content -LiteralPath $Manifest -Raw | ConvertFrom-Json
if($inputData.schemaVersion -ne 1 -or @($inputData.accounts).Count -lt 1 -or @($inputData.accounts).Count -gt 100){throw 'Manifest requires1–100 explicit accounts and schemaVersion1'}
$backup=[IO.Path]::GetFullPath($VerifiedBackupDirectory)
foreach($service in @('auth','catalog','customer','order','notification')){
    if(-not(Test-Path -LiteralPath (Join-Path $backup "ecommerce_$service.sql"))){throw 'Verified5-DB backup files are required'}
}
if([string]::IsNullOrWhiteSpace($inputData.classifiedBy) -or $inputData.classifiedBy.Length -gt 200){throw 'classifiedBy is required (up to200 characters)'}
if([string]::IsNullOrWhiteSpace($inputData.reason) -or $inputData.reason.Trim().Length -lt 3 -or $inputData.reason.Length -gt 500){throw 'reason must be3–500 characters'}
$ids=@($inputData.accounts | ForEach-Object id)
if(@($ids | Select-Object -Unique).Count -ne $ids.Count){throw 'Duplicate account IDs'}
function Sql-Text([string]$value){return "convert_from(decode('"+[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($value))+"','base64'),'UTF8')"}
foreach($account in $inputData.accounts){
    if($account.id -notmatch '^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$'){throw 'Explicit UUID account IDs required'}
    $rows=Read-PostgresRows ecommerce_auth "SELECT id,email,role FROM account.users WHERE id='$( $account.id )'"
    if($rows.Count -ne 1 -or $rows[0].role -ne 'CUSTOMER' -or $rows[0].email -cne $account.email){throw 'Account identity/role mismatch; classification stopped'}
}
# Validate all databases before any write. Each commit is atomic; rerunning the
# same manifest repairs an interrupted multi-service rollout without touching records.
foreach($service in @('auth','order','customer')){
    $exists=Invoke-PostgresSql "ecommerce_$service" "SELECT to_regclass('reporting.test_accounts') IS NOT NULL"
    if($exists -ne 't'){throw "Apply reporting migration to $service first"}
    foreach($id in $ids){
        $old=Read-PostgresRows "ecommerce_$service" "SELECT reason,classified_by FROM reporting.test_accounts WHERE user_id='$id'"
        if($old.Count -gt 0 -and ($old[0].reason -cne $inputData.reason.Trim() -or $old[0].classified_by -cne $inputData.classifiedBy.Trim())){throw 'Existing classification differs; inspect instead of overwriting audit'}
    }
}
$reason=Sql-Text $inputData.reason.Trim();$actor=Sql-Text $inputData.classifiedBy.Trim()
foreach($service in @('auth','order','customer')){
    $inserts=@($ids | ForEach-Object {"INSERT INTO reporting.test_accounts(user_id,reason,classified_by) VALUES ('$_',$reason,$actor) ON CONFLICT(user_id) DO NOTHING;"})
    $null=Invoke-PostgresSql "ecommerce_$service" ("BEGIN;`n"+($inserts -join "`n")+"`nCOMMIT;")
    $count=Invoke-PostgresSql "ecommerce_$service" ("SELECT count(*) FROM reporting.test_accounts WHERE user_id IN ('"+($ids -join "','")+"')")
    if([int]$count -ne $ids.Count){throw "Classification verification failed: $service"}
    Write-Output "$service`: verified $($ids.Count) explicit QA classifications; business rows untouched."
}
