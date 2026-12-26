# Năm bản sửa ưu tiên P1

Mã được kiểm chứng trên PostgreSQL riêng và Flutter/React tests trước rollout.
Không xóa tài khoản, đơn, COD, hoàn tiền, kho hoặc audit đã tồn tại.

## Auth

- Đăng ký giữ hợp đồng API cũ, nhưng insert tài khoản và cấp refresh session
  được bao cùng transaction. Lỗi tạo session rollback tài khoản; retry cùng
  email không gặp tài khoản được tạo dở.
- Đặt lại mật khẩu tăng `security_version` cùng transaction đổi mật khẩu,
  tiêu thụ challenge và thu hồi refresh. Mọi access token cũ mất hiệu lực qua
  account policy. Mật khẩu mới đăng nhập được; mã đã dùng không dùng lại.
- Login/refresh khóa tài khoản trước session, cùng thứ tự với reset/đổi quyền.
  Refresh kiểm tra lại token sau khi chờ khóa; lỗi tạo session mới rollback
  việc tiêu thụ token cũ. Test concurrency xác minh không còn phiên tạo bởi
  mật khẩu cũ sau reset. Không đổi thuật toán/khóa ký hay TTL để giải quyết lỗi.

## Home và lịch sử đã xem

- Luồng thật bắt đầu loading, tải catalog công khai; không chèn sản phẩm mẫu
  và không chờ khôi phục đăng nhập. API lỗi trả lỗi/thử lại, hoặc giữ lần tải
  thành công trong phiên với thông báo rõ. Request cũ không ghi đè retry mới.
- Lịch sử là dữ liệu **trên thiết bị**, tối đa50 sản phẩm công khai, không tự
  seed4 món. Snapshot giữ ID/title/gallery của hàng mới tạo từ admin qua lần
  mở lại. Mã cũ chỉ lưu ID được chuyển bằng lookup catalog thật, không tra
  mock catalog. Đã clear thì không migrate lại dữ liệu cũ.
- Lịch sử tải lại qua API: cập nhật giá hiện tại, gỡ hàng không còn công khai;
  mất mạng giữ snapshot và hiện lỗi. Response muộn không khôi phục mục người
  dùng vừa xóa hoặc ghi đè mục vừa xem. Snapshot không quyết định giá/tồn khi
  checkout; báo giá/mua vẫn dùng backend.

## Phân biệt dữ liệu QA

AuthV9, OrderV8, CustomerV9 chỉ thêm `reporting.test_accounts` gồm ID rõ ràng,
lý do, người phân loại và thời điểm. Không phân loại bằng tên/email chứa “QA”.
`scripts/classify-qa-accounts.ps1` cần manifestID+email chính xác, tài khoản
CUSTOMER có sẵn, backup5 DB đã verify và schema đã áp dụng ở cả3 service. Script
preflight toàn bộ, mỗi DB commit nguyên tử; có thể chạy lại đúng manifest khi
bị gián đoạn; không ghi lại classification khác nội dung.

Manifest cục bộ dùng cấu trúc (không chứa mật khẩu/token):

```json
{
  "schemaVersion": 1,
  "classifiedBy": "maintenance:your-task",
  "reason": "Dedicated QA acceptance accounts",
  "accounts": [{"id": "exact-existing-uuid", "email": "exact-qa-email@example.test"}]
}
```

Các read API nhận `dataScope=BUSINESS|QA|ALL`:

| API | Mặc định |
| --- | --- |
| `/admin/reports/workspace`, `/admin/reports/orders`, `/admin/reports/refunds` | BUSINESS |
| `/admin/orders`, `/admin/orders/customer-summary`, `/admin/orders/product-sales` | BUSINESS |
| `/admin/customers/directory` | BUSINESS |
| `/admin/returns` | ALL để giữ tương thích; dashboard/giao diện mới gửi scope rõ ràng |

BUSINESS loại tài khoản đã phân loại, QA chỉ chúng, ALL gồm cả hai. Phân trang,
tổng kết, ngày/kỳ trước, COD, refund, nguồn đơn, sản phẩm/khu vực và CSV cùng
phạm vi. React có bộ chọn tại dashboard, đơn, CRM và đổi trả; COD/refund nhận
cùng scope với dashboard. Phạm vi QA không cấp thêm quyền: mọi route vẫn yêu
cầu phiên/phạm vi nhân viên như cũ.

Owned `/orders`, chi tiết admin, case đổi trả, sự kiện, biên nhận, ledger và
audit giữ nguyên. Các mục QA vẫn đọc được khi chọn QA/ALL hoặc truy cập chi
tiết có quyền. CUSTOMER không được tự gửi cờ để bỏ dữ liệu mình khỏi báo cáo.

Phân loại theo **tài khoản QA chuyên biệt** áp dụng toàn bộ lịch sử và đơn sau
này của tài khoản đó; không dùng cho tài khoản có trộn giao dịch khách thật.
Nếu cần kiểm thử trên tài khoản có giao dịch thật phải thiết kế phân loại cấp
đơn riêng, không đánh dấu toàn tài khoản. Ba database cập nhật độc lập nên không
phải snapshot kế toán phân tán; hoàn tất kiểm chứng cả3 trước dùng báo cáo.

## Kiểm chứng

- Auth36, Order65, Customer62: **163 tests đạt, không skip**; includes PostgreSQL
  HTTP reset/token, transaction failure/rollback/concurrency và scope isolation.
- Flutter **426 tests đạt**, analyze sạch; regression có guest/offline/refresh
  chậm/request cũ, sản phẩm admin mới, restart/clear/migration/history revalidate
  và bố cục phông lớn.
- Admin **105 tests đạt**, lint/TypeScript/build đạt; scope chuyển đúng cả report
  COD/refund, directory/CRM và export toàn bộ trang.
- Normal debug APK được build với API emulator8080, không fixture/token QA.

Bằng chứng local Git ignore: `.local-runtime/p1-fixes/`. Bản sao lưu trước
rollout: `backup-20261225T192736Z`, đã restore và đối chiếu5 DB. Kế hoạch rollout
dùng PID/start/command/JAR hash mới, không tái sử dụng manifest cũ.

## Kết quả áp dụng local

- Auth8081/Order8084/Customer8086 đã chạy JAR mới; Gateway8080/Catalog8082/
  Cart8083/Notification8085 giữ đúng tiến trình cũ. Bảy healthUP, proxy admin5173
  khớp Gateway. Schema hiện tại: Auth9/Catalog11/Order8/Customer9/Notification5.
- Đúng hai tài khoản QA chuyên biệt của run `d620443f367f` đã được phân loại
  nhất quán ở cả3 DB. Chạy lại cùng manifest không đổi cả metadata timestamp.
  Theo aggregate toàn thời gian sau áp dụng: Kinh doanh2 đơn, COD0; QA4 đơn,
  gồm1 đã giao, COD130.000 và hoàn100.000. Đây là tách thống kê, không phải xóa
  hoặc hoàn lại khoản tiền thực tế nào. Ngày/kỳ được chọn vẫn quyết định số
  hiện trên dashboard.
- Restore5 DB tham chiếu và so từng dòng cũ trên66 bảng: không mất dòng; tất cả
  tài khoản/nghiệp vụ/tiền/kho/audit giữ nguyên. Một dòng refresh session cũ
  chuyển trạng thái do app khôi phục phiên bình thường; có thêm session mới.
  Các bảng classification và migration mới được bổ sung, không sửa SQL đã áp
  dụng trước. Các DB tham chiếu đã dọn đúng tên/OID.
- Integrity DB/ledger/closed holds/payment đạt. Smoke qua Gateway xác minh33
  sản phẩm công khai, fixture QA vẫn ẩn, config gốc; reportALL từ chối anonymous
  401 và QA CUSTOMER403. Luồng Auth reset/rollback và số liệu report có quyền
  được kiểm chứng ở DB test riêng; không reset mật khẩu OWNER hoặc trích phiên
  người dùng để smoke main.
- APK thường cuối đã cập nhật `install -r` trên Pixel_6_API_35:5554, giữ storage
  và phiên; native screenshot xác nhận Home hiển thị. Chưa chạy lại full native
  checkout sau P1, không phát sinh đơn hay giao dịch để kiểm thử thêm.

Bằng chứng: `deployed.json`, `migrations.json`, `classification-results.json`,
`classification-idempotency.json`, `preservation-results.json`,
`current-integrity.log`, `main-smoke-results.json`, `android-update.json`,
`{auth,backend,flutter,admin}-tests.log`, analyze/lint/build logs. Không chia sẻ
`*.private.json`, .env, fixture credentials hoặc backup.
