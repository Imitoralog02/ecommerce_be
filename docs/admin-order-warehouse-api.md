# Đơn quản trị, kho và khôi phục yêu cầu tạo

Đặc tả bổ sung cho `admin-platform-api.md`. Tiền tố `/api/v1`, phiên ADMIN đang
hoạt động. Đã nghiệm thu trên môi trường E2E riêng và triển khai backend chính
ngày23/12/2026: Catalog V10/V11, Order V7. Bảy dịch vụ chính UP; dữ liệu cũ và
tồn/hold bảo toàn. OWNER đầu tiên đã được khởi tạo cho tài khoản đăng ký do người
dùng chỉ định, có audit và thu hồi phiên cũ. Đăng nhập lại ở admin localhost:5174
bằng mật khẩu hiện có để sử dụng quyền mới.

## Đơn COD tạo từ quản trị

OWNER/OPERATIONS được ghi. SUPPORT chỉ đọc đơn, nhật ký và biên nhận; CATALOG
không được đọc nhật ký/biên nhận đơn qua các route không có tiền tố admin.

| Method | Route | Nội dung |
| --- | --- | --- |
| POST | `/admin/orders/quote` | Chọn tài khoản khách, sản phẩm/size/màu/số lượng, giao hàng và mã ưu đãi; server tính giá. |
| POST | `/admin/orders` | UUID `Idempotency-Key`, báo giá đã xác nhận, người nhận, điện thoại, địa chỉ và ghi chú. |
| GET | `/admin/orders/{id}/origin` | Nguồn CUSTOMER hoặc ADMIN và người/thời điểm tạo. |
| GET | `/admin/orders/requests/{key}` | Kết quả tạo thuộc đúng người quản trị hiện tại. |

Draft báo giá:

```json
{
  "customerId": "registered-enabled-customer-id",
  "shippingType": "STANDARD",
  "couponCode": null,
  "lines": [{"productId":"product-id","size":"M","color":"Đen","quantity":1}]
}
```

Tạo đơn gửi `{draft,recipientName,phone,addressLine,quoteFingerprint,note}`.
Không nhận giá/tổng tiền do admin nhập. Auth kiểm tra khách còn hoạt động;
Catalog cung cấp giá công khai hiện tại, biến thể, tồn khả dụng và suất sale.
Một sản phẩm có nhiều biến thể phải cộng tổng số suất sale; mỗi biến thể chỉ
được xuất hiện một lần. Tối đa50 dòng,1–99 sản phẩm/dòng. Điện thoại8–20 ký tự,
địa chỉ tối đa300 ký tự, ghi chú tối đa3000 ký tự.

Báo giá trả `{pricing,lines,customerId}`, pricing có subtotal/shippingFee/discount/
total/currency/quoteFingerprint. Giá hoặc điều kiện thay đổi sau xem lại trả409,
cần lấy lại báo giá và xác nhận. Dùng nguyên promotion/claim/order/outbox/worker
của checkout hiện tại. Đơn mới là PENDING rồi worker giữ hàng/xác nhận; không
gán CONFIRMED trước khi có reservation. Thanh toán chỉ CASH_ON_DELIVERY.

Không đọc hay tiêu thụ giỏ hàng khách khi tạo đơn quản trị. Các dòng order có
cartItemId=null, đánh dấu không cần dọn cart. Có bảng nguồn admin.manual_orders,
event đầu ADMIN/MANUAL_ORDER và ghi chú nội bộ. Retry trả đơn hiện tại, không
đóng băng trạng thái PENDING của lần tạo đầu. Các bước giao hàng/COD tiếp tục
dùng hợp đồng fulfillment hiện có, yêu cầu số tiền COD chính xác và tham chiếu.

## Kho hàng

OWNER/CATALOG được quản lý. V11 tạo duy nhất `default` / “Kho mặc định”, gán tồn
khả dụng và reservation sẵn có vào kho này; không sửa tồn tổng, lịch sử cũ hay
đơn đang giữ hàng. Chưa tạo thêm địa điểm kinh doanh nào ở DB chính.

| Method | Route | Nội dung |
| --- | --- | --- |
| GET/POST | `/admin/warehouses` | Danh sách/tạo kho; POST yêu cầu UUID. |
| PUT | `/admin/warehouses/{id}` | name,address,position,active. |
| GET | `/admin/warehouses/{id}/stock?productId=&page=0` |100 biến thể/trang, available và held riêng từng kho. |
| GET | `/admin/warehouses/movements?warehouseId=&page=0` |100 dòng nhật ký/trang; tham chiếu đơn/người/mã thao tác. |
| POST | `/admin/warehouses/transfers` | UUID; variantId,sourceId,destinationId,quantity,reason. |
| POST | `/admin/warehouses/{id}/adjustments` | UUID; variantId,delta,reason. |

Route điều chỉnh cũ `/admin/products/{id}/stock-adjustments` nhận thêm warehouseId,
mặc định default. UUID được lưu kết quả phục hồi; mã8–128 ký tự của client cũ
vẫn chống lặp qua ledger hiện có. Điều chỉnh số âm chỉ dùng hàng khả dụng tại
kho đã chọn. Chuyển kho không đổi tồn tổng và không lấy hàng đang giữ cho đơn.
Không tắt Kho mặc định hoặc kho còn available/held. Kho trống có thể ngừng hoạt động.

Khi reserve, phân bổ kho đang hoạt động theo position/id và lưu chính xác kho
giữ từng đơn/biến thể. Hủy đơn trả lại đúng kho giữ; giao xong xóa hold mà không
cộng tồn. Worker release/finalize chạy nền, cần chờ trạng thái hoàn tất trước
khi đối chiếu. Hoàn tiền/nhận hàng trả chưa tự restock.

Khóa biến thể/từng kho bảo vệ chuyển hàng đồng thời với đặt đơn/điều chỉnh.
Constraint deferred tại commit giữ sum(warehouse.available)=variant.available và
sum(warehouse.holds)=reservation.quantity. Nhật ký kho chỉ thêm, không sửa/xóa.

## Yêu cầu tạo chống trùng

Catalog V10 và Order V7 có admin.creation_requests. UUID cùng scope+actor+body
được khóa và lưu kết quả trong cùng transaction với nghiệp vụ. Gửi đồng thời
chỉ commit một kết quả; lỗi rollback cả receipt và dữ liệu. Đổi body cùng mã
trả409. Mã cũ không có receipt vẫn dùng hành vi tương thích của từng API.

Các scope/path phục hồi:

| Scope | GET path trước `/requests/{key}` |
| --- | --- |
| product/category/banner/flash-sale | `/admin/products`, `/admin/categories`, `/admin/banners`, `/admin/flash-sales` |
| warehouse/warehouse-transfer | `/admin/warehouses`, `/admin/warehouses/transfers` |
| stock-adjustment | `/admin/warehouses/adjustments` |
| promotion/manual-order | `/admin/promotions`, `/admin/orders` |

Phục hồi chỉ theo actor hiện tại; không lộ body gốc.404 nghĩa chưa có kết quả
commit nhìn thấy: có thể gửi lại đúng mã/body để serialize với yêu cầu đang chạy.
Lỗi mạng lúc phục hồi chặn tạo tiếp đến khi kiểm tra được. Không mint mã mới
chỉ vì lần trước mất phản hồi. Actor khác nhận404 dù có cùng UUID.

React lưu UUID trước khi gửi trong sessionStorage theo tài khoản/scope/form,
không lưu form, PII hay token trong receipt. Đóng/mở/tải lại form sẽ kiểm tra
receipt; kết quả cũ có nút xác nhận quay lại danh sách. Các form kho có ngữ cảnh
riêng để không ghi đè mã của thao tác khác. Xóa storage hoặc chuyển trình duyệt
sẽ mất mã cục bộ; cần đối chiếu danh sách trước khi tạo lại.

## Kiểm chứng

216 backend tests đạt, gồm PostgreSQL/concurrency và nâng cấp V10→V11 với tồn/
hàng giữ/lịch sử sẵn có.63 React tests đạt. Nghiệm thu HTTP trên5 DB E2E riêng
đã kiểm tra create/recovery theo actor, đơn quản trị không đổi cart, stock,
COD, ảnh/đổi trả/review và thu hồi phiên. Không chuyển tiền hay nhắn khách thật.
Kết quả Android và giới hạn nghiệm thu được ghi trong handoff/báo cáo frontend.

## Tìm kiếm trên toàn bộ dữ liệu

GET /admin/orders nhận keyword (mã đơn/người nhận/điện thoại/vận đơn), status,
page (mặc định 0), size (mặc định 20, tối đa 100). ABANDONED vẫn bị loại.
Response giữ content/page/size/totalElements/totalPages và thêm searchScope=ALL,
summary={total,needsAction,shipped,delivered}. Summary/count dùng cùng điều kiện
lọc với danh sách, tính trước LIMIT/OFFSET trong transaction REPEATABLE_READ.
Thứ tự created_at DESC,id ổn định. Status không hợp lệ trả400.

GET /admin/warehouses/{id}/stock/search nhận productId tùy chọn, keyword
(tên/mã sản phẩm/size/màu), stockFilter=ALL|HELD|EMPTY, page=0,size=50 (tối đa100).
Response content/page/size/totalElements/totalPages, searchScope=ALL,
summary={variants,available,held,empty}; tất cả thống kê trên toàn bộ kết quả
khớp trong kho đã chọn. SUM holds được nhóm theo biến thể trước JOIN, không
nhân đôi số lượng khi nhiều đơn giữ cùng biến thể. Biến thể chưa có balance
ở kho là available=0. Loại sản phẩm đã lưu trữ. API stock cũ vẫn trả mảng100.

Keyword tối đa200 ký tự; không phân biệt hoa/thường/dấu tiếng Việt. LIKE dùng
tham số bind và escape ký tự %,_,! như ký tự thường; không cần extension hay
migration mới. Các scope hiện có, xác nhận/idempotency/ledger ghi kho không đổi.
React gửi bộ lọc trước phân trang; đổi từ khóa/trạng thái về trang0, giữ lọc
khi phân trang/tải lại, hủy hoặc bỏ qua phản hồi cũ. Chỉ công bố kết quả toàn bộ
khi server trả đúng searchScope và summary; không giả lập bằng cách tải hết trang.
