# Cấu hình môi trường client và khóa ký Android

User chọn **chưa có URL HTTPS staging/production và keystore**, nên hoàn tất
cơ chế/template/hướng dẫn và kiểm chứng bằng dữ liệu build riêng. Chưa dựng
server staging/production, DNS/TLS, database hay tạo khóa upload thật.

## Flutter/Android

- Flavor `dev` mặc định giữ package hiện tại `com.ecommerce.app.ecommerce_fe`;
  `staging` có suffix `.staging`; production giữ ID phát hành gốc. Nhãn lần lượt
  NÉORA Dev/Staging/NÉORA. Không cài/gỡ app trên emulator trong đợt này.
- APP_ENV/API_BASE_URL qua `--dart-define-from-file`. `config/dev.json` trỏ
  emulator8080; staging/production example để URL trống. File local thật ignore.
- API và ảnh public dùng chung AppConfiguration; refresh key dev cũ được giữ,
  staging/production dùng key theo môi trường. URL nondev cần HTTPS/nonlocal,
  đúng /api/v1, không credentials/query/fragment; APP_ENV phải khớp flavor.
- Manifest cleartext chỉ dev; staging/production tắt, kể cả stagingDebug.
- `devRelease` bị chặn. Release chỉ dùng signingConfigs.release từ ignored
  android/key.properties hoặc ANDROID_KEYSTORE_PATH/PASSWORD, ANDROID_KEY_ALIAS/
  PASSWORD; NEORA_SIGNING_PROPERTIES có thể chỉ file riêng. Không fallback debug.
  Guard kiểm tra thiếu/sai file/alias/password và debug certificate.
- Guard gắn task compileFlutterBuild/package/bundle/validateSigning theo variant,
  không preBuild chung vì AGP chia sẻ native CMake dependencies giữa flavors.
  Safe native runner chọn dev và file app-dev-debug.apk, vẫn pin binary .e2e.
- Sử dụng Flutter CLI chuẩn, để tái sinh registry khi đổi release/debug;
  không sửa generated plugin source hay SDK. Đã xác minh debug QA build sau
  release phục hồi integration_test đúng và giữ nguyên artifact dev.

Hướng dẫn thao tác/tạo upload key tương tác/CI secrets:
`D:/app/admin/AndroidStudioProject/ecommerce_fe/docs/environments.md`.
Không gửi mật khẩu/key qua chat; không commit key hoặc đặt trong Dart defines.
Không cài APK release ký key khác lên app debug đang dùng để vượt lỗi chữ ký.
iOS schemes/signing chưa nằm trong bằng chứng Windows/Android này.

## React admin

- Vite mode development/staging/production có public .env mặc định riêng; dev
  `/api/v1` qua localhost8080, staging/production mặc định `/api/v1` cùng origin
  HTTPS cần reverse proxy thực tế. `.env.<mode>.local` override được ignore.
- API URL tuyệt đối nondev phải HTTPS/nonlocal; origin trang nondev cũng HTTPS.
  Mode gõ sai bị chặn thay vì tự rơi về quy tắc dev. `API_PROXY_TARGET` chỉ server
  dev, loadEnv theo mode; VITE_* public không được chứa secret.
- Staging/production có key token/session/revocation riêng, giữ key dev hiện có.
  Các scripts build:dev/build:staging/build:production đã thêm, build cũ vẫn
  production. Chưa deploy dist; Vite hiện tại dev giữ API proxy cũ.

Hướng dẫn reverse proxy/URL admin:
`D:/app/srcvscode/ecommerce_admin/docs/environments.md`.

## Kiểm chứng đã quan sát

- **435 Flutter tests đạt**, analyze sạch, **9 native-runner guard tests đạt**.
- **138 admin tests đạt**, TS/lint và build staging/production đạt. Actual Vite
  build chặn HTTP staging; HTTPS verification URL được embed đúng; sau thử đã
  build lại production mặc định để không để dist trỏ host kiểm chứng.
- **13 Gradle matrix checks đạt**: dev default, thiếu/sai APP_ENV, HTTP/nondev
  localhost, devRelease, thiếu release key, QA ở production, debug alias,
  key password sai, HTTPS staging và ký tạm hợp lệ cho cả staging/production.
- Build thật devDebug, stagingDebug và **productionRelease117.5MB** thành công.
  Release chỉ dùng certificate `NEORA Build Verification Only`, apksigner verify
  schemev2 đạt, không debuggable. aapt xác nhận package/label/cleartext đúng.
  URL `.invalid` chỉ để build verification, không chạy/gọi mạng hoặc phân phối.
- Khóa ký tạm, properties và APK kiểm chứng đã xóa sau kiểm tra chữ ký/hash.
  Artifact test không phải bản phát hành;
  chưa có key hoặc APK/AAB upload thật. Không cài artifact test lên thiết bị.
- Build QA sau release thành công, đúng .e2e/test plugin registry, khôi phục
  nguyên hash dev APK. So normal app UID/file dữ liệu trước/sau các build không
  đổi. Legacy app-debug.apk cũng không bị overwrite. Không gọi Auth/write API,
  không đổi DB, JAR hoặc mật khẩu/quyền tài khoản trong task này.

Bằng chứng ignored `.local-runtime/environments/`: tests/analyze/lint/build logs,
`release-verification-cli/{configuration-results,preservation}.json`, signer/
metadata logs, QA-build result, admin-build-validation.json, manifests SHA256
và final-preservation-and-cleanup.json. Không chia sẻ .env, signing properties,
keystore hoặc dữ liệu backup riêng từ những lần nghiệm thu trước.

Tham chiếu chính thức:
[Flutter signing](https://docs.flutter.dev/deployment/android),
[Android flavors](https://docs.flutter.dev/deployment/flavors),
[Vite modes](https://vite.dev/guide/env-and-mode).

Phần còn cần làm khi phát hành: điền URL HTTPS thật vào config local, cung cấp
upload keystore thật, triển khai reverse proxy/backend và kiểm thử staging trên
thiết bị. Backend production hardening/SMTP/ops vẫn theo roadmap riêng; cấu hình
client/build thành công không đồng nghĩa hệ thống đã sẵn sàng production.
