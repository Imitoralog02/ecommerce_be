# Sửa runner Android gỡ nhầm app thường

Đã sửa workflow native của frontend; không patch Flutter SDK, không đổi ID/
flavor bản thường, không sửa backend hoặc chạy lại nghiệp vụ checkout.

## Nguyên nhân đã đối chiếu trong SDK local

Flutter3.44 `test/integration_test_device.dart` lấy và giữ ApplicationPackage
trước build. `android/application_package.dart` đọc ID từ APK đã tồn tại ở
`build/app/outputs/flutter-apk/app-debug.apk`. Nếu file đó là app thường,
runner giữ ID thường. `AndroidDevice.startApp` build QA và đọc lại ID mới để
cài/mở, nhưng `IntegrationTestTestDevice.kill` vẫn dừng/gỡ object ID cũ. Đây
là lý do suffix `.e2e` đúng trong APK vẫn chưa bảo vệ cleanup.

## Bản sửa trong frontend

- `tools/run-android-integration.ps1`: build QA trước, aapt xác minh đúng ID
  `com.ecommerce.app.ecommerce_fe.e2e`/activity, copy APK vào run riêng và giữ
  read-lock. Khôi phục artifact app thường + sidecar trước khi chạy test.
- Chạy adapter chính thức `test_driver/android_integration.dart` qua
  `flutter drive --use-application-binary=<APK đã xác minh>`. Driver factory
  lấy cùng ID từ binary được chỉ rõ cho install/start/stop/uninstall, không
  dùng APK thường trong cache. SDK không bị thay đổi.
- Helper `tools/native_runner/NativeRunner.psm1` chỉ cho cleanup ID QA literal;
  APK sai bị chặn trước mọi ADB call; emulator serial/type rõ, project lock và
  từ chối QA package có sẵn. Child build mới nhận property QA, shell cha không
  bị đổi. Target bị giới hạn trong integration_test.
- Trước test snapshot UID/install metadata/path và SHA256 từng file local bền
  của app thường (trừ cache), lưu private tar; sau pass/fail so lại. Không in
  token/giá trị file, không tự uninstall/reinstall/restore app thường.
- CI hiện có thêm PowerShell guard tests. Ba bài acceptance được ghi rõ cách
  chạy; các wrapper cũ đã phát hiện đều bị khóa. Unit/widget tests vẫn dùng
  `flutter test` như trước. Hướng dẫn canonical ở frontend
  `tools/native_runner/README.md` và README chính.

Chạy từ thư mục frontend, Windows PowerShell7.2+:

```powershell
pwsh -File tools/run-android-integration.ps1 -Device emulator-5554
```

Mặc định là probe prefs/secure storage QA không gọi backend. Bài nghiệp vụ cần
`-Target` và `-DefinesFile` của fixture được phép sử dụng; runner không cấp quyền
ghi dữ liệu hay tự chuẩn bị fixture. Không chạy trực tiếp `flutter test
integration_test/...` trên emulator có app thường.

## Bằng chứng thực tế

- **9 guard tests đạt**: parser Android35/UID, ID/activity, cleanup chỉ QA,
  prebuilt arguments, target traversal, artifact/sidecar restore khi build lỗi,
  artifact trước đó vắng, dữ liệu/UID đổi phải fail và process argument/exit code.
- Đưa APK thường thật vào runner bị từ chối; package/local files không đổi.
- Native probe success dùng SharedPreferences và FlutterSecureStorage riêng QA:
  **exit0**, chỉ QA được dọn. Run `20261225T202336Z-fef81318`.
- Native probe failure có chủ đích: **exit1** đúng, vẫn dọn QA và không đổi app
  thường. Run `20261225T202511Z-db24aa91`.
- So lại với baseline chung trước cả hai lượt: UID**10213**, thời điểm cài/cập
  nhật, đường dẫn APK và cả**8 file bền** giữ nguyên. APK thường hash vẫn
  `42B509F40E85CC0F6E726EEEB4840BDEA4F65C0CA944B570A1D86162B1630216`.
  Chỉ package thường còn cài. Không có lần gỡ/cài lại app thường trong task này.
- Flutter analyze sạch. Mã runtime app không đổi;430 app tests và checkout đã
  đạt trong task trước là bằng chứng lịch sử, không tính thành lần chạy mới.

App thường hiện là guest sau sự cố cũ; lần này chứng minh isolation và bảo toàn
file/UID, không phải một lượt đăng nhập/refresh token thật mới. Dữ liệu đã mất
từ lần trước không được mô tả là khôi phục. Backup tar không chứa Keystore hệ
điều hành, nên không bảo đảm cứu phiên nếu uninstall; ngăn gỡ nhầm là chính.
Nếu kill toàn bộ host/mất điện, finally có thể không chạy; app thường vẫn không
phải đích binary, nhưng có thể còn QA — kiểm tra run cuối trước chạy tiếp.

Sanitized evidence: backend ignored `.local-runtime/native-runner/`:
`guard-tests.log`, `wrong-apk-result.json`, `success.log`, `failure-result.json`,
`final-verification.json`, `analyze.log`. Private data/archive/APK/logs trong
frontend `.dart_tool/android-integration/runs/`; không upload hay đưa vào Git.
