# Checkout: nhánh lỗi và phục hồi trên app QA

Phạm vi: mất mạng, gửi đơn lặp, tắt/mở process app và hết phiên. Kiểm thử trên
emulator5554 bằng package `com.ecommerce.app.ecommerce_fe.e2e`, PostgreSQL với
5 DB rỗng, Redis, Kafka và 7 JVM fixture riêng. Proxy18180 chỉ gây lỗi cho QA;
không thay Wi-Fi, airplane mode hay đồng hồ emulator, không restart backend dev.
Xem [công cụ chạy lại](../scripts/checkout-qa/README.md).

## Hai lỗi đã tái hiện và sửa

1. Checkout nhận401 và refresh bị từ chối chỉ hiện snackbar thất bại. Frontend
   giờ chuyển tới đăng nhập sau khi đồng bộ trạng thái phiên; giỏ trên server
   vẫn giữ. Refresh tạm lỗi503 giữ phiên và cho thử lại, không ép đăng nhập.
2. Nếu app bị dừng sau khi server tạo đơn và xóa dòng giỏ, lần mở sau thấy giỏ
   trống và không có lối tra cứu pending checkout. Giỏ giờ có nút **Kiểm tra đơn**
   khi tài khoản đang đăng nhập có marker riêng. Nút chỉ tra cứu/resolve đơn cũ,
   không tạo đơn. Nếu lookup404, phải gọi abandon fence phía backend thành công
   trước khi xóa marker; request muộn không được trở thành đơn thứ hai.

Thay đổi frontend: `remote_repositories.dart`, checkout ViewModel/screen,
CartScreen, widget mới `checkout_recovery_banner.dart` và7 test hồi quy mới trong
`test/checkout_resilience_test.dart`. Giữ nguyên các thay đổi dọn mock/UI đang có.
Không thay hợp đồng API, schema, mật khẩu hoặc phiên thật; không cài bản sửa đè
lên app thường trong lượt nghiệm thu này.

## Bằng chứng nghiệm thu

Target native mới: `integration_test/checkout_resilience_test.dart` của frontend.
Các request quote/create/recover/cancel là HTTP thật tới backend fixture; không
mock kết quả tạo đơn, Auth, tồn kho hay sự kiện Kafka.

| Nhánh | Kết quả được kiểm tra |
| --- | --- |
| Ngắt trước POST tới server | Chưa có đơn; còn marker và phiên. Thử lại tạo đúng1 đơn. |
| Ngắt phản hồi sau commit | Backend đã có1 đơn; thử lại tra cứu đúng đơn, không tạo thêm. |
| Bấm đôi và gửi HTTP đồng thời | Hai response cùng Idempotency-Key trả cùng ID; chỉ1 đơn. |
| Access/refresh hết hiệu lực ở Auth thật | Chuyển login, không tạo đơn, giỏ giữ nguyên ID/quantity/revision; login lại mua được đúng1 lần. |
| Force-stop QA sau commit khi phản hồi bị giữ | Driver pha đầu bị ngắt có chủ đích sau marker. Pha hai mở lại cùng binary/UID, khôi phục secure session và tra cứu đúng đơn từ giỏ trống, không POST orders thêm. |
| Hủy các đơn thử | CANCELLED, inventory RELEASED, COD VOID, thu0, tồn về20, không còn hold. |

Lượt đầu đủ5 đơn thử, đối chiếu độc lập SQL: tất cả đã hủy/giải phóng, COD thu0,
không còn event cần publish; Kafka thật đã tạo10 thông báo. Không ghi đơn QA vào
database dev. Unit/widget suite474 tests đạt; analyzer sạch;9 native-runner
guards đạt; APK QA build thành công. Hai hồi quy chính đã thất bại trước sửa và
đạt sau sửa. Nội dung kiểm thử riêng không phải workflow GitHub mới đã chạy.

Không tính driver exit1 có chủ đích của pha force-stop thành lượt pass độc lập:
phải có checkpoint server commit, phase marker bền, pha khôi phục exit0 và
đối chiếu backend/normal app đầy đủ mới chấp nhận toàn bài.

## Bảo toàn và giới hạn

Runner ghim binary QA, giữ app QA giữa hai pha, chỉ gỡ QA trong finally; so UID,
package/version/thời điểm cài và checksum8 file bền của app thường. Baseline
server/account/session/cart và7 process thật được so riêng trước khi dọn.
Refresh tự nhiên có thể đổi secure storage/consumed_at; chỉ chấp nhận nếu có
phiên kế nhiệm hợp lệ, không phục hồi token cũ để che khác biệt.

Đây là kiểm thử lỗi truyền tải HTTP và process death có kiểm soát, không phải
đo mạng radio thực, mất điện Windows, load test, payment online, iOS hoặc nghiệm
thu production. Các tính năng email/OTP tiếp tục được hoãn theo yêu cầu.
Không commit defines, APK chứa credential fixture, log riêng hay backup app.

Đối chiếu cuối:68 bảng ngoài phiên, tài khoản/giỏ và7 JVM thật không đổi; không
xóa phiên cũ, có1 refresh tự nhiên với successor hợp lệ. App thường giữ bản cài/
UID và7 file ngoài secure storage. Đã dọn app QA, JVM/container/port thử, source,
APK và dữ liệu riêng; chỉ giữ receipt và1 thư mục frontend trống bị Windows khóa.
