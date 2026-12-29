# Checkout QA riêng trên Windows

Chỉ dùng cho nghiệm thu dev trên emulator5554; không triển khai fixture lên
staging/production. Cần PowerShell7.2+, Node20+, JDK21, Flutter/Android theo
frontend `android/local.properties`, Docker và image có sẵn `postgres:17`,
`redis:7.4-alpine`, `apache/kafka:3.9.0`. Không tự pull image hay đọc `.env` dev.

Từ backend, tạo **source copy mới**, bao gồm thay đổi chưa commit và test mới:

```powershell
$qaRoot = .\scripts\checkout-qa\prepare.ps1 -FrontendRoot 'D:\app\admin\AndroidStudioProject\ecommerce_fe'
node scripts/checkout-qa/stack.mjs $qaRoot
```

Giữ terminal stack mở, đợi `QA STACK READY`. Công cụ tạo PostgreSQL với 5 DB rỗng,
Redis và Kafka riêng, secret/tài khoản CUSTOMER giả, seed catalog/tồn **chỉ trên
DB fixture**, chạy 7 JAR tại18080–18086 và proxy18180. Từ chối cổng đang dùng.
Container có ID/label owner; không mount volume hay dùng DB/Redis/Kafka dev.
File `defines.private.json` chứa credential giả dùng riêng cho lượt đó, tuyệt đối
không commit, in ra chat hay phân phối APK QA. Email/OTP/AI không thuộc bài thử.

Trong PowerShell7 khác, dùng đúng đường dẫn `$qaRoot` đã tạo:

```powershell
Push-Location (Join-Path $qaRoot 'frontend')
flutter pub get --offline
$savedQaFlag = $env:ORG_GRADLE_PROJECT_NEORA_E2E
try {
    $env:ORG_GRADLE_PROJECT_NEORA_E2E = 'true'
    flutter build apk --debug --flavor=dev `
      --target=integration_test/checkout_resilience_test.dart `
      --dart-define-from-file=../defines.private.json --no-pub
    if ($LASTEXITCODE -ne 0) { throw 'QA APK build failed' }
} finally {
    $env:ORG_GRADLE_PROJECT_NEORA_E2E = $savedQaFlag
    Pop-Location
}
.\scripts\checkout-qa\run-native.ps1 -QaRoot $qaRoot
```

Không chạy trực tiếp target này bằng `flutter test integration_test/...` hay
runner một pha: cleanup giữa hai pha sẽ xóa dữ liệu cần kiểm tra khởi động lại.
Runner riêng xác minh binary `.e2e`, ghim SHA/read-lock, dùng binary đó cho cả
hai pha và chỉ force-stop package QA sau marker `RESTART_READY`. Pha đầu ngắt
driver có chủ đích; chỉ chấp nhận khi đã qua đúng checkpoint. Pha hai phải exit0,
phục hồi đúng đơn và giữ UID QA. Finally chỉ gỡ QA và đối chiếu file/UID app thường.
Mỗi lượt dùng root/stack mới để tránh pha trước hoặc bộ đếm lỗi làm sai kết quả.

Proxy chỉ gây lỗi cho POST orders của fixture: ngắt trước gửi, ngắt/giữ phản hồi
sau commit và gửi hai request đồng thời cùng Idempotency-Key. Hết phiên được tạo
trên Auth DB riêng bằng tăng security_version/hết hạn refresh của đúng QA user.
Không đổi airplane mode, Wi-Fi, đồng hồ emulator, mật khẩu hay phiên thật.

Dừng stack có kiểm soát từ backend (không cần stdin của terminal):

```powershell
node scripts/checkout-qa/stack.mjs stop $qaRoot
```

Đợi `stack-cleanup.json` và terminal báo đã dọn container/JVM. Nếu host bị kill,
kiểm tra `stack-resources.private.json`, PID/command path và ID/label trước khi
dọn; không kill theo tên java/node, không `docker prune`, không drop DB dev.
Sau đối chiếu có thể xóa đúng root UUID với owner/path/junction guards, giữ
receipt tổng hợp không chứa credential. Backup dữ liệu thật thuộc quy trình
backup riêng, không nằm trong fixture và không được xóa cùng root QA.
