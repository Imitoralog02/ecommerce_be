# API quản trị NÉORA

Các route bên dưới dùng tiền tố `/api/v1`. API riêng tư yêu cầu Bearer của tài
khoản ADMIN đang hoạt động. Gateway chuyển tiếp token, `Idempotency-Key`, multipart
và ảnh; không có route để đổi ảnh cá nhân thành ảnh catalog ngầm định.

## Quyền và phiên

| Phạm vi | Quyền |
| --- | --- |
| OWNER | Toàn bộ quản trị; sửa/khóa khách hàng, cấp và thu hồi quyền nhân viên. |
| OPERATIONS | Đơn, ghi chú nội bộ, đổi trả, báo cáo; đọc danh bạ khách hàng. |
| CATALOG | Sản phẩm, biến thể/kho, danh mục, ảnh catalog, banner/cấu hình và flash sale. |
| SUPPORT | Đánh giá, ticket, voucher, chiến dịch thông báo; đọc đơn/danh bạ và xác minh nhóm nhận. |

Các vai trò nhân viên được đọc danh sách/chi tiết sản phẩm phục vụ nghiệp vụ.
`GET /admin/access` trả `{id, scope}` của phiên hiện tại. Hồ sơ và hộp thư cá nhân
vẫn dùng `/me` và `/notifications`.

Auth V7 thêm `enabled`, `admin_scope`, `security_version`; ADMIN cũ giữ OWNER,
tài khoản cũ giữ enabled. JWT thêm claim phiên `ver`, mặc định 0 cho token cũ;
thuật toán và khóa ký hiện có không đổi. Đổi quyền/khóa/mở tài khoản tăng phiên
và thu hồi refresh token. Mỗi service kiểm tra phiên/quyền hiện hành với Auth
qua `AUTH_URL` (mặc định localhost:8081), hoặc kiểm tra DB tại Auth. Auth không
truy cập được thì request riêng tư dừng với 503. Các service nội bộ dùng hợp
đồng API key cũ, không giả danh khách hàng.

Không tự đổi quyền/khóa/thu hồi quyền của chính mình. Thay đổi nhân viên được
tuần tự hóa, kiểm tra lại quyền sau khi lấy khóa và giữ ít nhất một OWNER hoạt
động. Cấp quyền chỉ áp dụng tài khoản đã đăng ký; không tạo/gửi mật khẩu.

## Hợp đồng và kiểu dữ liệu

Request ghi dùng camelCase. Những response đọc trực tiếp từ SQL dùng snake_case,
trừ metadata ảnh và đối tượng trang. Trang có `content, page, size,
totalElements, totalPages`. Thứ tự ổn định có ID làm tiêu chí phụ. Phản hồi riêng
tư và ảnh có `Cache-Control: no-store`.

| Route | Phương thức / nội dung |
| --- | --- |
| `/admin/categories` | GET danh sách có product_count; POST `{name,parentId,description,position,visible}`. |
| `/admin/categories/{id}` | PUT cùng body; DELETE chỉ khi không có sản phẩm, danh mục con hay banner trỏ tới. |
| `/admin/products/archived` | GET thùng lưu trữ. |
| `/admin/products/{id}` | DELETE lưu trữ mềm, cần tắt mở bán và không còn reservation. Giữ dữ liệu lịch sử. |
| `/admin/products/{id}/restore` | POST khôi phục về nháp. |
| `/admin/catalog-images` | GET 50 ảnh/trang; POST multipart `file`, `publish=true` và UUID Idempotency-Key. |
| `/admin/catalog-images/{id}` | DELETE ẩn ảnh nếu không còn gắn sản phẩm/banner. |
| `/admin/catalog-images/{id}/restore` | POST khôi phục ảnh đã ẩn. |
| `/admin/products/{id}/images` | GET URL ảnh; PUT `{imageIds:[...]}` có 1–8 ID khác nhau và nội dung ảnh khác nhau; ảnh đầu là ảnh chính. |
| `/admin/banners` | GET; POST body banner bên dưới. |
| `/admin/banners/{id}` | PUT; DELETE tắt banner, giữ nội dung và lịch sử. |
| `/admin/storefront-config` | GET; PUT `{appName,supportEmail,hotline,lowStockThreshold}`. UI giữ thương hiệu NÉORA. |
| `/admin/customers` | GET page/size/keyword, gồm cả khách chưa có đơn; tìm tên/email theo chuỗi nguyên văn. |
| `/admin/customers/{id}` | GET; OWNER PUT `{fullName,phone,note}`. Không trả password/session secrets. |
| `/admin/customers/{id}/enabled` | OWNER PATCH `{enabled}`; thu hồi phiên hiện tại. |
| `/admin/customers/recipients` | POST `{customerIds:[...]}` tối đa 5000; chỉ trả ID của khách enabled/CUSTOMER, sai một ID thì 409. Dành OWNER/SUPPORT. |
| `/admin/staff` | OWNER GET; POST `{email,scope}` cấp quyền tài khoản có sẵn. |
| `/admin/staff/{id}` | OWNER PUT `{scope,enabled}`; DELETE chuyển về CUSTOMER, không xóa tài khoản. |
| `/admin/reviews` | GET page/size/productId/status, gồm PUBLISHED/PENDING/HIDDEN. |
| `/admin/reviews/{id}/status` | PATCH `{status,reason}`, lý do 3–1000 ký tự. |
| `/admin/reviews/{id}/reply` | PUT `{body}` tối đa 2000 ký tự; rỗng để gỡ trả lời công khai. |
| `/admin/reviews/{id}/images/{imageId}` | GET ảnh riêng cho quản trị, kể cả đánh giá đang ẩn. |
| `/admin/tickets` | GET page/size/status. |
| `/admin/tickets/{id}` | GET hội thoại/ảnh; PATCH `{status,priority}`. |
| `/admin/tickets/{id}/messages` | POST `{body}` + UUID Idempotency-Key. |
| `/admin/tickets/{id}/images/{imageId}` | GET JPEG riêng tư. |
| `/admin/campaigns` | GET 50/trang; POST nháp `{title,message,allCustomers,customerIds}` + UUID Idempotency-Key. |
| `/admin/campaigns/{id}/send` | POST thêm thông báo vào hộp thư; an toàn khi gọi lại cùng ID. |
| `/admin/campaigns/{id}` | DELETE hủy nháp; không thu hồi mục hộp thư đã gửi. |
| `/admin/promotions/{code}` | PUT cùng body tạo mã, giữ code/active=false; chỉ mã chưa gắn bất kỳ đơn nào và chưa có claim. DELETE lưu trữ mã đang tắt. |
| `/admin/flash-sales/{id}` | PUT cùng body tạo sale, active=false; chỉ nháp chưa cấp allocation. DELETE lưu trữ chiến dịch đang tắt, giữ allocation/history. |
| `/admin/order-notes/{id}` | GET; PUT `{note}` tối đa 3000 ký tự; ghi chú nội bộ không thay trạng thái đơn. |
| `/admin/reports/orders?from=YYYY-MM-DD&to=YYYY-MM-DD` | GET tối đa 366 ngày, UTC; đơn theo ngày tạo, COD theo ngày thu. |
| `/admin/reports/refunds?from=...&to=...` | GET khoản REFUND_RECORDED theo ngày sự kiện ghi nhận, UTC. |
| `/admin/audit/accounts`, `/admin/audit/catalog`, `/admin/audit/customer` | GET 100/trang, không chứa mật khẩu/token hay toàn bộ nội dung ảnh/tin nhắn. UI nhật ký tổng hợp dành OWNER. |

Banner body: `{title,subtitle,ctaText,badgeText,theme,imageId,targetType,
targetValue,position,active,startsAt,endsAt}`. Theme: BURGUNDY/INDIGO/NEUTRAL;
target: HOME/PRODUCT/CATEGORY/SUPPORT/RETURNS. Đích sản phẩm là ID, danh mục là
tên. Lịch được kiểm tra theo thời gian server; đổi tên danh mục cập nhật cả đích
banner và nhóm của sản phẩm. Ẩn danh mục chỉ gỡ khỏi điều hướng, không tắt mở bán.

## Ảnh catalog và các API công khai

Upload giải mã JPEG/PNG thật, tối đa 8 MiB/20 MP, chuyển JPEG tối đa 1600 px để
loại metadata gốc. Kho mỗi người đăng 200 ảnh/200 MiB, kể cả ảnh đã ẩn. Cùng actor
và key/bytes trả metadata cũ; khác bytes với cùng key trả 409. Gắn gallery khóa
ảnh và sản phẩm, kiểm tra 1–8 nội dung khác nhau trước khi ghi, không thay nửa
chừng. Ảnh đang gắn không được ẩn. Sản phẩm phải gắn danh mục đã tạo; đường dẫn
ảnh chấp nhận asset, URL HTTP(S) công khai hoặc ảnh catalog đang hoạt động.

- GET `/catalog-images/{id}`: JPEG công khai của ảnh chưa ẩn; URL tương đối
  `/api/v1/catalog-images/{id}` được client ghép với API origin, không kèm token.
- GET `/products/{id}/images`: gallery có thứ tự, chỉ sản phẩm mở bán/chưa lưu trữ.
- GET `/storefront/banners`: banner bật và đang trong thời gian hiển thị.
- GET `/storefront/config`: thông tin hỗ trợ/ngưỡng kho, không có cấu hình bí mật.
- POST `/storefront/banners/{id}/click` + UUID key: số click do client báo, không
  được diễn giải thành người dùng duy nhất, funnel hay doanh thu. App hiện chưa
  gửi telemetry này và UI không hiển thị chỉ số suy đoán.

## Kiểm duyệt và hỗ trợ

Đánh giá cũ mặc định PUBLISHED. PENDING/HIDDEN bị loại khỏi danh sách công khai,
rating summary, helpful và các lần đọc ảnh công khai mới. Ảnh đã công khai trước
đó có thể đã được người khác lưu; ẩn không xóa bản sao ở thiết bị bên ngoài.
Trả lời shop xuất hiện dưới `shopReply` trong review API; app ánh xạ sellerReply.

Customer dùng `/support/tickets`: GET trang; POST `{orderId?,subject,topic,
message,imageIds}` với UUID key; GET `/{id}`, POST `/{id}/messages` và GET
`/{id}/images/{imageId}`. Topic RETURN/SHIPPING/PAYMENT/PRODUCT/OTHER; trạng thái
OPEN/IN_PROGRESS/RESOLVED; ưu tiên HIGH/MEDIUM/LOW. Order tùy chọn được kiểm tra
quyền sở hữu qua Order bằng Bearer gốc trước khi tạo ticket.

Tối đa 50 ticket/tài khoản, 500 tin/ticket và 5 ảnh/ticket; quota snapshot ảnh
ticket 50 MiB/tài khoản. Chỉ ảnh ATTACHMENT/RETURN_EVIDENCE của chủ ticket được
sao chép riêng tư; xóa ảnh gốc không làm mất minh chứng đã nộp. Cùng key/body
không tạo trùng; thay body cùng key trả 409. Phản hồi admin chuyển IN_PROGRESS,
khách nhắn vào ticket RESOLVED sẽ mở lại OPEN. Ảnh/ticket khác chủ trả 404.
Đây là hộp thoại hỗ trợ cần tải lại, chưa có WebSocket, SLA hay gửi push.

## Thông báo trong app và số liệu

Người dùng xác nhận chưa có FCM/APNs, ưu tiên hộp thư app. Nhóm nhận được kiểm
tra bằng danh bạ Auth, snapshot tại lúc tạo nháp và xác minh lại trước gửi. Gửi
toàn bộ giới hạn 5000 tài khoản; nhóm chọn tối đa 5000 ID. Giao dịch khóa từng
campaign và tạo toàn bộ mục hộp thư cùng lúc; gửi đồng thời/lặp không tạo trùng.
`recipients` là số người trong nháp; `read_count` là mục inbox được đánh dấu đọc,
không phải bằng chứng push delivered/open. Không lưu Bearer để chạy nền. Chưa có
lịch gửi tự động và chưa gửi ra email/SMS/điện thoại.

Báo cáo COD chỉ tính biên nhận COLLECTED, bỏ `legacy_unverified`. Hoàn tiền chỉ
tính giao dịch bên ngoài đã được ghi nhận ở trạng thái REFUND_RECORDED. Hai báo
cáo thuộc hai DB, không phải snapshot kế toán nguyên tử. COD trừ hoàn tiền trong
kỳ không được gọi là lợi nhuận; không tự chuyển tiền/đối soát ngân hàng.

## Migration, vận hành và giới hạn

Auth V7, Catalog V8/V9, Customer V8, Order V6, Notification V5 đều bổ sung schema;
không seed/reset dữ liệu kinh doanh. Bản shared policy mới cần nạp cùng Auth và
các service dùng Bearer; cấu hình AUTH_URL đúng khi chạy nhiều máy/container.
Giữ INTERNAL_API_KEY và cơ chế service-to-service cũ; không mở route nội bộ qua
Gateway. Khóa tài khoản không xóa đơn và không hủy nghiệp vụ đang chạy.

Bản bổ sung [đơn quản trị/kho/khôi phục](admin-order-warehouse-api.md) đã được
kiểm thử trên E2E và triển khai chính ngày23/12/2026. Catalog V10/V11, Order V7
đã áp dụng;7 dịch vụ UP,52 bảng cũ bảo toàn dữ liệu,24 kiểm tra HTTP sau triển
khai đạt. Admin localhost:5174 dùng Gateway8080. OWNER đầu tiên đã được khởi tạo
cho tài khoản đăng ký do người dùng chỉ định; phiên cũ bị thu hồi và có audit.
Đăng nhập lại bằng mật khẩu hiện có. Không dùng dữ liệu
kinh doanh chính để chạy các ca ghi thử.

Còn riêng: loyalty/điểm; editorial/outfit CMS; traffic/funnel, giá vốn và lợi nhuận;
push/hẹn giờ; cổng thanh toán, đối soát, carrier và tự động hoàn/đổi/restock.
Không thêm nút giả hoặc trả số liệu mẫu thay cho các hợp đồng này.

Kiểm thử tích hợp dùng database `ecommerce_test_*` tạo/xóa riêng; không dùng DB
chính làm fixture. Kiểm thử HTTP Auth/remote policy/danh bạ dùng loopback. Các ca
ghi quản trị được kiểm tra bằng fixture/disposable DB; chưa chạy chấp nhận thao
tác bằng tài khoản ADMIN kinh doanh thật. Kết quả và runtime ghi trong handoff.
