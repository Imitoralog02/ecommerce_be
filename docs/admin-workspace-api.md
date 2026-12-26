# API cho không gian quản trị theo bản mẫu

Tiền tố `/api/v1`. Tất cả route cần ADMIN và hiệu lực phiên qua Auth. API cũ
được giữ; các read model mới dùng bind parameters, tìm không phân biệt dấu/hoa
thường qua AdminSearch, giới hạn 200 ký tự, escape `%`, `_`, `!` như ký tự thường.

## Catalog

| Method | Route | Hợp đồng |
| --- | --- | --- |
| GET | `/admin/products/metrics` | products: product_id,variant_count,available,held; warehouses: id,name,active,position,available,held; lowStockThreshold. |
| PATCH | `/admin/products/{id}/publication` | `{active}`. Chỉ sửa active/updated_at, khóa hàng, kiểm tra ảnh/biến thể khi mở bán, audit khi có thay đổi. |
| GET | `/admin/warehouses/overview` | page,size (1–100),keyword,stockFilter ALL/LOW/EMPTY; trả page,summary(products,available,held,empty),warehouses,lowStockThreshold,searchScope ALL. |
| PUT | `/admin/banners/order` | `{before:[id],after:[id]}` đầy đủ không trùng. Khóa bảng, so với thứ tự hiện tại; danh sách cũ trả409. Cập nhật thứ tự trong một giao dịch. |
| PATCH | `/admin/banners/{id}/state` | `{active}`; chỉ cập nhật trạng thái, giữ nội dung/lịch và audit. |

Kho overview đếm sản phẩm chưa lưu trữ, kể cả chưa có biến thể (tồn0). Aggregate
reservation trước join để tránh nhân số đang giữ. LOW: 0 < available <= ngưỡng
cửa hàng. Kho động từ bảng warehouse thật; không tạo ba kho theo dữ liệu mẫu.
Read model có page/count/summary trong REPEATABLE_READ.

## Order và báo cáo

Các report workspace/orders/refunds, tìm đơn, customer-summary, product-sales
và customer directory nhận `dataScope=BUSINESS|QA|ALL`, mặc định `BUSINESS`.
Phân loại QA theo ID tài khoản chuyên biệt trong `reporting.test_accounts`;
phân trang, tổng hợp và export phải cùng scope. `/admin/returns` giữ mặc định
`ALL` cho client cũ; giao diện mới gửi scope rõ ràng. Quyền staff, chi tiết đơn,
chứng từ và audit giữ hợp đồng hiện có. Xem [hợp đồng P1](p1-fixes.md).

GET `/admin/orders` bổ sung customerId,paymentType,from,to (ngày UTC, bao gồm
toàn bộ ngày cuối). Giữ wrapper cũ; summary.statusCounts đếm các trạng thái
trước lọc status đang chọn, các tiêu chí khác vẫn áp dụng. Không trả ABANDONED.

GET `/admin/reports/workspace?from=YYYY-MM-DD&to=YYYY-MM-DD` tối đa366 ngày,
trong REPEATABLE_READ. current/previous có orders,ordered_value,customers,
delivered,cod_receipts,collected. daily/previousDaily điền ngày không phát sinh.
Tiền COD theo ngày thu có status COLLECTED và NOT legacy_unverified; đơn theo
ngày tạo. Nguồn CUSTOMER/ADMIN lấy từ manual_orders. Top sản phẩm từ đơn đã giao
tạo trong kỳ, item_value là tiền hàng; category hiện tại do frontend ghép với
catalog. Khu vực lấy phần cuối địa chỉ người nhận, chưa chuẩn hóa mã tỉnh.

GET `/admin/orders/customer-summary?userIds=id1,id2` tối đa100 ID khác nhau:
user_id,order_count,delivered_value,collected,last_order_at, gồm các ID không có
đơn với số0. GET `/admin/orders/product-sales` trả product_id,units từ các đơn
đã giao toàn thời gian. CATALOG chỉ được đọc chính xác GET route aggregate này;
không có quyền đọc đơn/hồ sơ/biên nhận hoặc route con. Không dùng sold_count
nhập từ catalog để biểu diễn số đã bán thật.

## Auth / CRM

Auth V8 thêm admin.customer_memberships và customer_membership_events; không
sửa tài khoản hoặc tự suy ra hạng từ đơn. Chưa có quy đổi điểm, tự tích điểm.

GET `/admin/customers/directory`: page,size,keyword,group ALL/NEW/VIP/ACTIVE/
BLOCKED; trả customers (Page),summary(total,active,blocked,fresh,vip),searchScope
ALL. NEW là đăng ký trong30 ngày, VIP là hạng quản trị chỉ định. Tìm cả tên,
email,điện thoại,id; role CUSTOMER, kể cả khách chưa mua. Default tier NEW/points0
khi chưa có membership; danh bạ vẫn độc lập với lịch sử đơn.

GET `/admin/customers/{id}/membership?page=` trả membership và lịch sử Page20.
POST cùng route yêu cầu OWNER và UUID Idempotency-Key, body
`{delta:0..1000000,tier:NEW|SILVER|GOLD|VIP|null,reason:3..500 ký tự}`.
Khóa actor và khách/membership, chống overflow; cùng key/body trả kết quả cũ,
đổi body/cùng key trả409. Ghi event và audit trong cùng transaction. Tier null
giữ hạng cũ; delta0 cho phân hạng. Điểm không tự có giá trị tiền/giảm giá.

GET `/admin/customers/membership/requests/{key}`: OWNER đọc receipt của chính
actor; không có trả404. UI lưu duy nhất receipt key theo actor/context trong
sessionStorage để kiểm tra kết quả trước khi cho ghi mới sau đóng/mở hồ sơ.

## Customer / đánh giá và hỗ trợ

GET `/admin/reviews/workspace`: page,size,keyword,status,rating(1–5). Trả Page
và summary(total,pending,published,hidden,average), searchScope ALL. Summary theo
từ khóa/rating trước status; có imageIds riêng tư, dùng route ảnh admin cũ.

GET `/admin/tickets/workspace`: page,size,keyword,status,priority. Trả Page và
summary(total,open,in_progress,resolved),searchScope ALL; summary trước status,
theo keyword/priority. Tìm theo id/khách/đơn/tiêu đề/chủ đề. Cả hai query trong
REPEATABLE_READ; các mutation kiểm duyệt/trả lời và ảnh riêng tư giữ API cũ.

## Kiểm chứng / vận hành

32 kiểm thử tích hợp PostgreSQL đích, không skip, trên database dùng một lần:
order/search/report/COD, kho/giữ, publication/banner, scopes/CRM retry đồng thời,
moderation/ticket. 101 ca React, TypeScript, lint/build đạt tại admin repo.
JAR Auth8081/Catalog8082/Order8084/Customer8086 đã cập nhật, gateway/cart/
notification giữ tiến trình. Auth V8 chạy sau backup pg_dump được kiểm tra;
account role/enabled/security_version đối chiếu không đổi. Không seed/ghi nghiệp
vụ để nghiệm thu trên main. Health7 dịch vụ UP, các route mới chặn ẩn danh.
Phiên Chrome hiện ở login; nghiệm thu giao diện live cần người dùng đăng nhập.

Giữ COD, vận chuyển thủ công, thông báo trong app theo lựa chọn người dùng.
Không có telemetry app/device/funnel, giá vốn/lợi nhuận hoặc đối soát ngân hàng;
không đưa các số liệu mẫu vào kết quả thật. CSV nhiều trang là export theo bộ
lọc có kiểm tra số lượng/trùng ID, không phải snapshot kế toán đa dịch vụ.
