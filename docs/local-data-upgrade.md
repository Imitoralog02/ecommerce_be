# Nghiệm thu nâng cấp dữ liệu local Android

App thường dùng `com.ecommerce.app.ecommerce_fe`; app kiểm thử dùng
`com.ecommerce.app.ecommerce_fe.e2e`. Không chạy Flutter integration test trực
tiếp trên app thường. Không uninstall, clear data hay reset emulator khi cập nhật.

## Điều kiện trước khi cập nhật

1. Dựng backend QA riêng, gồm PostgreSQL, Redis, Kafka và các service trên cổng
   riêng. Tài khoản, địa chỉ và mật khẩu QA phải được tạo riêng. Không sao chép
   token hoặc dữ liệu người dùng thật vào app QA.
2. Build binary QA từ phiên bản cũ và phiên bản mới với cùng package `.e2e` và
   cùng chứng thư. Bản cũ phải tự lưu dữ liệu bằng API lưu trữ cũ trên Android.
3. Cài QA cũ, xác minh dữ liệu đã được ghi xuống đĩa, rồi cập nhật bằng
   `adb install -r`. UID và dữ liệu SharedPreferences/secure storage phải giữ
   nguyên trước lần mở đầu tiên. Attach test driver vào app đang chạy; không
   để test runner tự cài/gỡ APK khi chuyển giữa hai phiên bản.
4. Chạy kiểm tra trong app mới và chạy lại sau force-stop/mở lại package QA.

## Dữ liệu và hành vi cần đối chiếu

- Wallet V1: tiền, xu, trạng thái kích hoạt, ngày điểm danh, voucher và toàn bộ
  giao dịch. So sánh nguyên JSON của tất cả ví: chủ tài khoản hiện tại, tài khoản
  khác, guest và key ví cũ không có owner. Không bấm nhận tiền/xu để kiểm tra.
- Android Keystore: app tự khôi phục đúng tài khoản từ secure storage, không
  đăng nhập lại. Không dùng bản sao token cũ để khôi phục phiên sau refresh.
- Lịch sử tìm kiếm: chỉ bỏ trọn hậu tố mẫu đã biết. Giữ mục người dùng đã nhập,
  kể cả một truy vấn trùng tên với mục trong bộ mẫu.
- Phương thức thanh toán: chỉ loại thẻ có đủ fingerprint mẫu; giữ thẻ khác có
  cùng bốn số cuối. Các liên kết ví điện tử mẫu trở về chưa liên kết. UI hiện COD.
- Lịch sử sản phẩm: chuyển ID cũ sang snapshot từ catalog thật, giữ thứ tự.
  Chờ lượt refresh ban đầu của Riverpod hoàn tất trước khi khẳng định kết quả.
- Giữ marker checkout đang chờ, onboarding và các tùy chọn local khác.
- Mở lại app: migration không làm mất dữ liệu, không phát lại thưởng kích hoạt
  hoặc điểm danh và không thêm giao dịch.

## Cập nhật app thường

Chỉ thực hiện sau khi QA đạt. Đối chiếu APK với đúng nguồn đã kiểm tra, package,
ABI, version và SHA-256 của chứng thư ký từ APK đang cài. Không tạo key mới.
`apksigner verify --print-certs` kiểm tra chứng thư; `aapt dump badging` kiểm tra
package. Giữ bản APK cũ và bản sao dữ liệu riêng, được bảo vệ và không commit.

Xác minh phiên hiện tại, dừng đúng package thường để chụp backup nhất quán,
cập nhật với `adb install -r`, rồi so sánh UID, firstInstallTime và dữ liệu trước
khi mở app. Sau khi mở, kiểm tra tài khoản đang đăng nhập và tất cả wallet JSON.
Việc refresh hợp lệ có thể thay đổi secure storage và thêm phiên kế tiếp trên
server; không yêu cầu token mã hóa giống từng byte sau khi app đã chạy.

Backup bằng `run-as` không sao lưu Android Keystore. Không uninstall vì cài lại
APK và chép tar không thể thay thế việc giữ UID/key của bản cài hiện tại. Nếu
cần quay lại binary, dùng APK cũ cùng chứng thư, giữ dữ liệu đang có và không
khôi phục token đã được sử dụng từ backup cũ.

Cuối cùng đối chiếu dữ liệu kinh doanh/cart và PID/health các service chính;
chỉ xóa package, port forward, container, database và nguồn tạm do lần QA đó tạo.
Không dùng `docker prune`, xóa volume dùng chung hoặc `adb forward --remove-all`.
Ví/xu hiện vẫn là dữ liệu demo lưu trên thiết bị; nghiệm thu bảo toàn không biến
chúng thành số dư tài chính được backend quản lý.

## Kết quả lần nghiệm thu này

Xem [biên bản đã loại dữ liệu riêng](local-data-upgrade-acceptance.json).
Ba giai đoạn native QA đều đạt: seed trên binary cũ, cập nhật cài đè và mở lại.
App thường đã được cập nhật cùng package/chứng thư; ba wallet JSON và tài khoản
đang đăng nhập được giữ nguyên. Có backup APK cũ/dữ liệu riêng trong runtime bị
Git bỏ qua. Không gỡ app thường hoặc chép token cũ từ backup để thử khôi phục.
68 bảng kinh doanh, giỏ hàng và bảy JVM chính được đối chiếu từ đầu đến cuối.
Tài nguyên chạy QA và toàn bộ nội dung nguồn/build/credential tạm đã xóa;
Windows còn giữ handle của hai thư mục nguồn đã rỗng, không có file/link bên trong.
