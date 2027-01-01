# Inventory, Payment và SePay

Backend có 9 service và 7 PostgreSQL database theo `config/services.json`.
Cart tiếp tục dùng Redis. Catalog sở hữu sản phẩm và định nghĩa chiến dịch;
Inventory sở hữu toàn bộ số lượng hàng, phân bổ từng kho, ledger, giữ hàng và
hạn mức Flash Sale. Giữ hàng và lượt sale nằm trong cùng transaction Inventory.
`catalog_ref` ở Inventory là bản đọc được làm mới qua API nội bộ của Catalog;
không có truy vấn hoặc foreign key xuyên database.

Payment sở hữu bằng chứng thu COD, lần thanh toán sandbox/Production, IPN, outbox và yêu cầu
rà soát hoàn tiền. Order giữ bản đọc COD/online để ràng buộc giao hàng và báo cáo;
chỉ Payment thu tiền. ID đơn/SKU và lịch sử gốc được giữ khi chuyển dữ liệu.

## Luồng COD

Order tạo đơn → Inventory giữ kho/quota → Order xác nhận → xử lý/giao hàng →
Payment ghi bằng chứng thu đúng số tiền một lần → Order cập nhật bản đọc → giao
thành công → Inventory chốt giữ hàng. Hủy đơn chưa thu tiền làm COD thành VOID
và hoàn giữ hàng. API COD cũ được giữ nguyên qua Gateway.

## Luồng thanh toán online

1. Tạo đơn với `paymentType=SEPAY` cho thanh toán thật, hoặc `SEPAY_SANDBOX`
   cho sandbox; backend tự lấy giá/tiền từ đơn. COD vẫn dùng `CASH_ON_DELIVERY`.
2. Chờ `inventoryState=RESERVED`. Đơn vẫn PENDING, giỏ chưa bị dọn.
3. Gọi `POST /api/v1/payments/orders/{id}/checkout` với JWT và một UUID trong
   `Idempotency-Key`; mở `checkoutUrl` nhận được để gửi form sang đúng môi trường.
4. Payment xác thực IPN và các thông tin hóa đơn, giao dịch, tiền, currency;
   receipt/outbox được ghi cùng transaction. Kafka chuyển sự kiện sang Order.
5. Order kiểm tra trạng thái Payment, deadline và giữ hàng trước khi CONFIRMED.
   URL success/error/cancel chỉ dẫn khách trở lại app, không xác nhận đã thu tiền.
6. Hết 15 phút chưa thanh toán: hủy đơn, hoàn giữ hàng và giữ nguyên giỏ.
   Tiền đến trễ hoặc hủy đơn đã trả tiền tạo `REVIEW_REQUIRED`; không tự tuyên bố
   đã chuyển tiền hoàn. Admin xem `/api/v1/admin/payments/refunds` để xử lý tiếp.

IPN và sự kiện có cơ chế chống xử lý lặp. Payment có truy vấn đối soát định kỳ
để bù IPN bị mất. Backend không tự thêm nút thanh toán vào Flutter. Client đọc
`GET /api/v1/payments/methods`: chỉ hiển thị SEPAY khi `sepay=true`, sandbox khi
`sepaySandbox=true`; COD luôn khả dụng.

## Cấu hình SePay riêng trên máy

Điền các biến trong `.env`, không đưa secret vào Git hoặc chat:

`.env.example` chỉ là file mẫu: để trống Merchant/Secret/IPN key trong file này.
Thông tin thật phải lưu ở `.env` riêng trên máy.

```dotenv
SEPAY_ENABLED=true
SEPAY_ENVIRONMENT=sandbox
SEPAY_SANDBOX_ENABLED=true
SEPAY_MERCHANT_ID=<merchant test>
SEPAY_SECRET_KEY=<spsk_test_...>
SEPAY_IPN_SECRET=<secret IPN riêng, ít nhất 32 ký tự>
SEPAY_PUBLIC_BASE_URL=https://<domain HTTPS trỏ về Gateway>
```

Trong cấu hình IPN merchant sandbox, chọn `SECRET_KEY`, dùng đúng IPN secret và
URL `${SEPAY_PUBLIC_BASE_URL}/api/v1/payments/sepay/ipn`. Manager giữ môi trường
đã đóng băng; thay `.env` không tự đổi tiến trình đang chạy. Phải chuẩn bị snapshot
môi trường mới có kiểm tra và triển khai Payment với cấu hình mới. Khi chưa có
merchant/public callback hợp lệ, giữ `SEPAY_ENABLED=false`; COD vẫn chạy.
`SEPAY_ENABLED` được ưu tiên; khi chưa khai báo, hệ thống dùng biến cũ
`SEPAY_SANDBOX_ENABLED` để tương thích cấu hình sandbox hiện có.

### Chuyển sang thanh toán thật

Giữ nguyên các biến sandbox để nhận IPN/đối soát lịch sử cũ. Điền thêm trong `.env`:

```dotenv
SEPAY_ENABLED=true
SEPAY_ENVIRONMENT=production
SEPAY_PRODUCTION_MERCHANT_ID=<Merchant ID từ Cổng thanh toán ở chế độ thật>
SEPAY_PRODUCTION_SECRET_KEY=<spsk_live_...>
SEPAY_PRODUCTION_IPN_SECRET=<key IPN riêng ít nhất 32 ký tự>
SEPAY_PUBLIC_BASE_URL=https://<domain HTTPS trỏ về Gateway>
```

Key IPN Production phải khác key sandbox và khác Merchant Secret Key. Trong
Merchant Production, cấu hình IPN `SECRET_KEY` với chính key Production này và
URL `/api/v1/payments/sepay/ipn` trên domain ở trên. Tài khoản ngân hàng SePay
không thay thế Merchant/Secret của sản phẩm **Cổng thanh toán**. URL tunnel tạm
thay đổi khi khởi động lại thì phải cập nhật cả `.env` và IPN Merchant.

Triển khai mã mới cho **Order và Payment**, áp dụng Order V10 và Payment V2 bằng
Flyway sau khi sao lưu/kiểm tra khôi phục. Không sửa V1/V9 đã áp dụng, không clean
hay repair checksum. Payment V2 bổ sung môi trường cho từng attempt/receipt,
đánh dấu các bản ghi cũ là `SANDBOX`, giữ nguyên các cột và ID cũ. Order V10 mở
rộng ràng buộc online cho `SEPAY`; không tạo lại đơn, tồn kho hoặc dữ liệu COD.

Production chỉ dùng `pay.sepay.vn` và `pgapi.sepay.vn`; sandbox chỉ dùng các host
`pay-sandbox`/`pgapi-sandbox`. Mỗi giao dịch lưu môi trường riêng; đổi cấu hình
không chuyển lịch sử sandbox thành thanh toán thật. Key TEST không bật được
Production. Thiếu cấu hình Production thì API báo `sepay=false`, COD vẫn chạy.

Nghiệm thu sau triển khai: `cod=true`, `sepay=true`, `sepaySandbox=false`,
`sepayEnvironment=production`; sau đó khách tự thực hiện giao dịch thật với số
tiền đã đồng ý. Chỉ kết luận thành công khi SePay báo CAPTURED/APPROVED đúng
invoice/tiền/VND, Payment SUCCEEDED và Order CONFIRMED. Kiểm tra log IPN HTTP 200
riêng để phân biệt callback trực tiếp và đối soát khôi phục. Không tự đánh dấu
đã trả tiền từ redirect, không gửi IPN thành công giả vào database thật.

Nếu đang chạy bằng `:payment-service:bootRun`, Gradle nạp `.env` khi khởi động
Payment; cần chạy lại đúng tiến trình này để nhận cấu hình mới. Không khởi động
thêm manager hoặc một Payment thứ hai vào cổng 8088 đang có tiến trình khác.

Kiểm tra `GET /api/v1/payments/methods` trả `sepaySandbox=true` chỉ chứng minh
cấu hình đã nạp. Để nghiệm thu thanh toán, phải kiểm tra thêm giao dịch SePay
`CAPTURED`, attempt `SUCCEEDED`, đơn `CONFIRMED`, cùng số tiền/currency.
Nếu backend khôi phục trạng thái qua truy vấn đối soát định kỳ, ghi rõ đây là
kết quả đối soát; chưa thể kết luận đường HTTP IPN đã hoạt động. Cần xem log IPN
trên SePay và xác nhận callback thật được backend trả HTTP 200.

Các môi trường được mô tả tại [SePay sandbox](https://developer.sepay.vn/vi/cong-thanh-toan/sandbox).
Xem [form thanh toán](https://developer.sepay.vn/vi/cong-thanh-toan/API/don-hang/form-thanh-toan)
và [IPN](https://developer.sepay.vn/vi/cong-thanh-toan/IPN). Kiểm thử IPN mô phỏng
không thay cho nghiệm thu một giao dịch với merchant sandbox thật.

## Chuyển bộ database cũ

Không chạy `Flyway clean`, sửa checksum hay sửa migration đã áp dụng.
Catalog V12 là bước chuẩn bị; V13 chỉ bỏ bảng tồn kho nguồn nếu từng bảng đã có
biên nhận đối chiếu đầy đủ. Database trống có thể migrate thẳng; database có tồn
kho sẽ từ chối khởi động bản mới nếu chưa chuyển qua công cụ dưới đây.

```powershell
# Sao lưu chuẩn gồm PostgreSQL + Redis, kiểm tra khôi phục trước.
.\scripts\backup.ps1 -Action Run -BackupRoot <backup-root>
# Dùng ID bản sao vừa tạo; diễn tập trên 7 DB tạm, tự dọn đúng định danh.
.\scripts\split-inventory-payment.ps1 -Action Rehearse -BackupRoot <backup-root> -Version <version>
```

Sau khi diễn tập đạt: dừng đúng bộ service đang quản lý, sao lưu cuối khi không
còn ghi dữ liệu, rồi chạy `-Action Cutover` với phiên bản sao lưu cuối. Công cụ
từ chối nếu còn kết nối ứng dụng, nguồn khác backup, đích mới đã tồn tại hoặc
bất kỳ bảng/bản ghi nào lệch. Bằng chứng ở `.local-runtime/service-handoff/`.
Chỉ khởi động bản phát hành 9 service sau khi Cutover hoàn tất. Không rollback
riêng mã cũ qua migration tách DB; cần quy trình phục hồi dữ liệu có kiểm tra.

Backup mới gồm 7 DB + Redis; các backup 5 DB cũ vẫn khôi phục/xác minh được.
SQL đầy đủ ở `D:\PostgreSQL` là dump có dữ liệu/lịch sử Flyway, không phải migration.
