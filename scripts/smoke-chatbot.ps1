#requires -Version 7.2
[CmdletBinding()]
param([string]$BaseUrl = 'http://127.0.0.1:8080')
$ErrorActionPreference = 'Stop'
$origin = [Uri]$BaseUrl
if ($origin.Scheme -notin @('http', 'https') -or !$origin.Host -or $origin.UserInfo -or $origin.Query -or $origin.Fragment) {
    throw 'Use an HTTP(S) server base URL without credentials/query/fragment.'
}
$payload = @{ messages = @(@{ role = 'user'; text = 'Điểm danh NÉORA Xu nhận bao nhiêu mỗi ngày và có phải tiền thật không?' }) } | ConvertTo-Json -Depth 4
$uri = $BaseUrl.TrimEnd('/') + '/api/v1/chatbot/messages'
try {
    $answer = Invoke-RestMethod -Uri $uri -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($payload)) -TimeoutSec 50
} catch {
    throw 'Chatbot chưa trả lời được. Kiểm tra runtime Gateway/Customer mới, cấu hình Gemini và giới hạn yêu cầu; không in khóa hoặc response lỗi provider.'
}
if (!$answer.answer -or $answer.answer -isnot [string] -or $answer.answer.Length -gt 6000) {
    throw 'Chatbot returned an invalid answer.'
}
$allowed = @('SHOP','ORDERS','VOUCHERS','WALLET','COINS','HELP','ACCOUNT','SIZE_GUIDE','RETURNS')
if (@($answer.actions).Count -gt 3 -or @($answer.actions | Where-Object { $_ -notin $allowed }).Count -gt 0) {
    throw 'Chatbot returned an unsupported action.'
}
[pscustomobject]@{ ok = $true; answer = $answer.answer; actions = @($answer.actions) } | ConvertTo-Json -Depth 4
