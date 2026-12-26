# Cập nhật backend dev và nghiệm thu emulator

Báo cáo này ghi nhận lượt thay7 service dev bằng JAR có HTTP guard và kiểm tra
PID/hash/health. Quy trình vận hành tiếp theo dùng [bộ quản lý dev](dev-service-manager.md).
Giữ profile `dev`, nguyên secret và database/Redis hiện có.

| Service | Cổng |
| --- | --- |
| Gateway | 8080 |
| Auth | 8081 |
| Catalog | 8082 |
| Cart | 8083 |
| Order | 8084 |
| Notification | 8085 |
| Customer | 8086 |

JAR và `deployed.json` trong `.local-runtime/dev-rollout/` là bằng chứng của lượt
rollout này. Sau khi chuyển sang manager, xem `scripts/dev-services.ps1 status`
và `.local-runtime/dev-services/` để biết process/release/log hiện tại. Không dùng
PID lịch sử hoặc ghi đè JAR đang mở. `gradlew bootJar` tạo artifact mới nhưng
không tự cập nhật process; import release và restart có kiểm soát bằng manager.
Gateway không tin XFF trực tiếp của client dev; Auth chỉ tin Gateway qua loopback.

## Dữ liệu và phiên đăng nhập

- Backup cả5 DB đã restore kiểm chứng vào DB tạm, đối chiếu toàn bộ bảng/row;
  không restore vào DB chính, không tạo lại volume hoặc xóa Redis.
- Sau restart:68 bảng giữ fingerprint, chỉ thêm phiên canary QA. Sau nghiệm thu:
  64 bảng không đổi; các thay đổi còn lại là1 tài khoản QA mới,3 marker báo cáo
  và phiên Auth phát sinh/rotate/thu hồi trong quá trình kiểm tra.
- Tất cả tài khoản có trước giữ nguyên fingerprint, gồm password hash, role và
  security version. Giỏ Redis, danh mục, đơn hàng, wishlist và dữ liệu nghiệp vụ
  giữ nguyên. OID của5 DB và hash `.env` không đổi.
- Access token cấp trước restart vẫn gọi được `/me`; refresh cũ của riêng
  canary QA vẫn rotate và gọi profile thành công sau cập nhật.
- Một phiên OWNER tự rotate vào thời điểm phù hợp với proactive refresh admin.
  Chỉ consumed_at của row cũ thay đổi; fingerprint sau khi chuẩn hóa trường đó
  khớp mốc trước, không revoked và có đúng1 refresh kế nhiệm đang hoạt động.
  Không đọc/xuất token OWNER hoặc logout/reset phiên người dùng để kiểm thử.
- Chỉ thu hồi các phiên QA mới do lượt này cấp. Các phiên cũ được giữ nguyên
  hoặc chuyển tiếp bình thường qua refresh; không sửa SQL để che thay đổi.

## Kiểm thử thật trên Android

Dùng app Flutter thật và API Gateway8080 qua emulator5554, package riêng
`com.ecommerce.app.ecommerce_fe.e2e`, runner pin binary đã xác minh. Bản app
thường `com.ecommerce.app.ecommerce_fe` không bị gỡ/cài lại, xóa dữ liệu hay
force-stop. UID/install path/thời điểm cài và digest của8 file dữ liệu bền khớp
mốc trước; APK dev cũng được khôi phục nguyên hash. Package QA đã được gỡ sạch.

Đã đạt8 checkpoint:

1. Home tải catalog thật khi chưa login, không dùng dữ liệu mẫu.
2. Màn chi tiết hiển thị đúng sản phẩm từ backend cho khách.
3. Thêm giỏ khi chưa login chuyển sang login, không tự đặt/mua hàng.
4. Đăng nhập tài khoản QA CUSTOMER cũ, profile khớp backend.
5. ApiClient mới khôi phục refresh từ secure storage của QA, vẫn đúng tài khoản.
6. Đăng ký thành công hiển thị thông báo và quay về form login.
7. Đăng nhập tài khoản QA vừa tạo, profile/role khớp dữ liệu đăng ký.
8. Đọc sản phẩm sau login vẫn khớp catalog khi xem với tư cách khách.

Không tạo đơn, thanh toán hoặc sửa cart/wishlist có trước. Tài khoản đăng ký
thử được giữ để audit và đánh dấu QA rõ ràng trong Auth/Order/Customer; số khách
và đơn BUSINESS không đổi. Không xóa tài khoản sau test hoặc sửa lịch sử tiền.

Hai lần đầu bài test mới chưa đạt do kiểm tra trước khi transition hoàn tất và
chạm bỏ chọn checkbox điều khoản đang được chọn sẵn. Đã sửa bài test, thêm widget
test tương tác checkbox/nhãn; không cần sửa mã runtime app. Cả các lần fail cũng
xác nhận app thường không đổi, cleanup chỉ gỡ QA. Bài test native cuối đạt và
widget test đạt; analyzer riêng hai test sạch. Không coi435 Flutter tests trước
đây là đã chạy lại trong lượt cập nhật này.

## Kiểm tra HTTP trên runtime mới

Catalog public200; preflight origin dev hợp lệ200, origin lạ403; Auth body vượt
32KiB trả413. POST login/register vượt quota trả429 và Retry-After. Các thử quota
dùng IP loopback QA riêng, body thiếu dữ liệu nên không tạo user hoặc dùng hết
quota IP của emulator/người dùng. Redis counter tự hết TTL, không flush cache.

JAR sử dụng bản đã qua304 backend tests trong lượt hardening trước; lượt này
nghiệm thu đúng runtime mới trên dữ liệu dev, không chạy lại304 tests.
Xem [production hardening](production-security.md) cho phạm vi và cấu hình.

## Bàn giao và lần kiểm thử sau

Bài native được lưu tại frontend `integration_test/dev_backend_auth_smoke_test.dart`;
runner chuẩn `tools/run-android-integration.ps1`. Dùng fixture QA mới cho mỗi lần
đăng ký; email fixture cũ đã tồn tại. Password/token/defines chỉ để trong file
ignored, không truyền trực tiếp vào command hoặc công khai APK test có defines.
Runner chỉ bảo vệ package, không tự phân loại dữ liệu nghiệp vụ; cần watcher/
manifest phân loại QA tương tự lượt này trước khi nghiệm thu báo cáo.

Bằng chứng ignored `.local-runtime/dev-rollout/`: `final-verification.json`,
`preservation-after-native.json`, `live-http-verification.json`, `deployed.json`,
backup đã kiểm chứng, logs và rollback JAR. Native run đạt:
`20261226T001205Z-ffdf4b4b` dưới frontend `.dart_tool/android-integration/runs/`.
Không công khai backup app/DB, token, nguyên command line hoặc APK test riêng.
Chưa triển khai staging/production; các service hiện tại là dev.
