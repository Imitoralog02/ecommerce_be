# Thiết kế luồng nghiệp vụ và database

Phạm vi hiện tại: tài khoản, catalog, địa chỉ/wishlist, giỏ, COD, khuyến mãi,
Flash Sale, giao hàng, ảnh, đánh giá, đổi trả thủ công, hỗ trợ và quản trị nội bộ.
Giữ PostgreSQL theo service/schema theo module; giỏ/cache dùng Redis. Thanh toán
online SePay sandbox được tách sang Payment; chuyển tiền hoàn tự động và nhiều điểm nhận chưa được tích hợp. Đa kho
đã triển khai; tồn hiện hữu được đưa vào Kho mặc định.
Hợp đồng quản trị mới: [admin-platform-api.md](admin-platform-api.md); ảnh, đánh
giá và đổi trả có hướng dẫn riêng trong thư mục docs. Các số liệu dọn dữ liệu
ngày 17/12 bên dưới là lịch sử, không phải số lượng bảng/tài khoản hiện tại.

Các chức năng dưới đây đã có trong mã nguồn/migration và được kiểm thử. Khi
triển khai lên dữ liệu hiện hữu phải dùng quy trình sao lưu, diễn tập và đối
chiếu ở cuối tài liệu. ERD được sinh từ PostgreSQL sau khi áp dụng Flyway.

## Kết quả dọn dữ liệu mẫu — 17/12/2026

Đã sao lưu và khôi phục thử trước khi dọn đúng 34 tài khoản @example.test đã
được người dùng cho phép. Không nạp thêm demo. Tài khoản ngoài nhóm mẫu và tất
cả dữ liệu của nó được so sánh theo toàn bộ nội dung, cùng danh mục 8 sản phẩm.

| Dữ liệu | Trước | Sau |
| --- | --- | --- |
| Tài khoản | 35 | 1 |
| Đơn/marker đặt hàng | 67 | 1 |
| Địa chỉ | 55 | 1 |
| Wishlist | 66 | 0 |
| Thông báo | 87 | 1 |
| Event đơn | 154 | 2 |
| COD | 66 | 1 |
| Refresh session | 12 | 7 |
| Sản phẩm / size / màu | 8 / 27 / 15 | 8 / 27 / 15 |
| Bảng vật lý | 36 | 29 |

Đã hoàn 34 đơn vị hàng bằng 8 dòng ADJUSTMENT/MAINTENANCE có lý do; giữ nguyên
50 dòng OPENING ban đầu. Available tổng tăng 965 → 999; còn một đơn vị đang giữ
cho đơn của tài khoản được giữ, tổng available + held vẫn 1.000 như trước.
Bốn lượt Flash Sale mẫu được hoàn, available 86 → 90 trên capacity 90; campaign,
offer và các điều kiện coupon giữ nguyên. Không bịa lại lịch sử nhập kho/thu tiền.

Đã xóa 5 giỏ Redis thuộc đúng nhóm tài khoản mẫu, giữ nguyên 14 key ngoài nhóm.
Không suy đoán các key cũ ngoài phạm vi là rác để xóa thêm. Các snapshot/metadata
của tài khoản được giữ vẫn được bảo vệ, không tự biến thành giao dịch mới.

Đã gỡ 7 bảng biên nhận import và schema migration rỗng, 3 cột publish marker cũ,
estimated_delivery_legacy và schema fulfillment rỗng. Model/query Order hiện chỉ
có trạng thái hiện hành; lịch sử và publisher dùng OrderEventRepository. Đã gỡ
đường đọc/phát cũ, helper backfill một lần và nâng cấp demo cũ trong Seeder.

Các V1/V2 và những migration đã áp dụng vẫn là lịch sử, giữ nguyên checksum.
Cấu trúc hiện tại xem ở ERD/file dump mới, không suy ra từ riêng một file V1.
Bản sao trước dọn và mã cũ nằm trong ZIP lịch sử, nhánh
sample-cleanup-20261217-068eac0d; dump mới ở D:\PostgreSQL là trạng thái sau dọn.

## Ranh giới sở hữu

| Service / database | Schema và dữ liệu sở hữu | ERD |
| --- | --- | --- |
| Auth / `ecommerce_auth` | `account`: users; `session`: refresh_sessions; `recovery`: password_reset_challenges | [Auth](erd/auth.md) |
| Catalog / `ecommerce_catalog` | `product`: products/sizes/colors; `flash_sale`: campaigns/offers; `storefront`: danh mục/ảnh/banner/cấu hình | [Catalog](erd/catalog.md) |
| Inventory / `ecommerce_inventory` | `inventory`: variants/reservations/batches/stock/warehouse ledger; `flash_sale`: allocations/holds; `catalog_ref`: bản đọc sản phẩm/campaign | [Inventory](erd/inventory.md) |
| Payment / `ecommerce_payment` | `payment`: COD, order_context, attempts, webhook_receipts, refunds, outbox | [Payment](erd/payment.md) |
| Customer / `ecommerce_customer` | `customer`: user cha/khóa giao dịch; `address`: shipping_addresses; `wishlist`: wishlist_items | [Customer](erd/customer.md) |
| Order / `ecommerce_order` | `ordering`: orders/items/order_events; `promotion`: promotions/claims; `payment`: bản đọc COD/online và inbox sự kiện | [Order](erd/order.md) |
| Notification / `ecommerce_notification` | `inbox`: notifications | [Notification](erd/notification.md) |

Cart dùng Redis, Gateway định tuyến và không có database. Java đặt package theo
feature; `fulfillment` trong Order giữ logic vận hành giao hàng, lịch sử của nó
được ghi chung trong `ordering.order_events`. Không tạo bảng chỉ để lấp một module.

FK chỉ nằm trong cùng database, kể cả FK giữa các schema. User/product/order ID
ở service khác là tham chiếu logic qua API/Kafka, đối soát bằng công cụ `Check`.
`customer.customer_users` không chép hồ sơ Auth. Order lưu snapshot sản phẩm,
giá, người nhận và địa chỉ để lịch sử không đổi khi Catalog/Customer thay đổi.

`public.flyway_schema_history` là lịch sử kỹ thuật. `product.product_details`
là view runtime ghép các size/màu có thứ tự, không phải bản sao sản phẩm.

## Luồng tổng thể

```mermaid
flowchart LR
    A[Tài khoản] --> B[Xem / tìm sản phẩm]
    B --> C[Chọn size / màu]
    C --> D[Giỏ Redis]
    D --> E[Địa chỉ / giao hàng / coupon]
    E --> F[Báo giá server]
    F --> G[Đơn PENDING]
    G --> H{Giữ kho và quota}
    H -->|Thành công| I[CONFIRMED]
    H -->|Thiếu hàng / sale lỗi| J[CANCELLED]
    I --> K[PROCESSING]
    K --> L[SHIPPED]
    L --> M[Thu COD / DELIVERED]
    M --> N[Chốt tồn kho]
    I --> O[Kafka / thông báo]
    J --> O
    K --> O
    L --> O
    M --> O
```

Khách chưa đăng nhập được xem catalog/Flash Sale và dùng luồng Auth. JWT xác
định chủ sở hữu giỏ/địa chỉ/wishlist/đơn/thông báo; API không nhận userId client
làm quyền truy cập. Quản trị dữ liệu và vận hành giao hàng yêu cầu role ADMIN.

### Tài khoản và dữ liệu khách hàng

- Đăng ký chuẩn hóa email, unique không phân biệt hoa thường, băm mật khẩu và
  cấp role CUSTOMER. Admin bootstrap là cấu hình opt-in riêng, không có đăng ký
  ADMIN công khai. Hồ sơ tên/số điện thoại nằm ở Auth.
- Refresh token chỉ lưu hash. Rotate tiêu thụ phiên cũ và tạo phiên mới trong
  một transaction; logout thu hồi refresh token. Access JWT đã phát có thể còn
  hiệu lực đến hết TTL, hiện chưa có thu hồi access token tức thời.
- Reset dùng mã 8 chữ số lưu HMAC, mặc định 10 phút, tối đa 5 lần sai, gửi lại
  cách nhau ít nhất 1 phút. Thành công đổi mật khẩu/tiêu thụ mã/thu hồi refresh
  trong một transaction. Sai mã phải commit số lần thử; gửi email lỗi bỏ mã mới.
- Customer khóa theo user khi sửa địa chỉ, tối đa 10 địa chỉ; partial unique
  bảo đảm tối đa một mặc định, service bảo đảm có mặc định khi danh sách còn mục.
- Wishlist unique `(user_id,product_id)`, tối đa 100 mục. Sản phẩm ngừng bán trả
  `available=false`; khách vẫn đọc/xóa được mục. Catalog mất kết nối là lỗi thử
  lại, không giả thành sản phẩm bị xóa.

### Chuẩn bị sản phẩm và tồn kho

Admin tạo sản phẩm nháp → khai báo size/màu → tạo đúng tổ hợp có bán → nhập tồn
→ thêm ảnh/thông tin → active. Một biến thể unique `(product_id,size,color)`;
FK ghép kiểm tra size/màu thuộc sản phẩm. Không mặc định mọi tổ hợp đều bán.

Ngừng bán sản phẩm hoặc từng biến thể dùng cờ active. Không xóa option đang được
biến thể tham chiếu. ProductRepository thay option trong transaction với FK
DEFERRABLE, nên giữ/reorder option hợp lệ không bị lỗi giữa bước xóa và chèn lại.

Nhập/điều chỉnh tồn khóa biến thể và ghi ledger cùng transaction, có lý do,
người thực hiện, operation key chống lặp. Số lượng khả dụng không âm. Ledger
append-only; thao tác SQL trực tiếp thay available cũng được trigger ghi nhận.

Brand/category vẫn là thuộc tính sản phẩm, ảnh chính đáp ứng app hiện có.
`rating/review_count/sold_count` là dữ liệu catalog đã có; chưa có bảng review
hay worker tự tăng sold_count, không dùng các chỉ số đó làm sổ kế toán.

### Giỏ và báo giá

Redis key `cart:user:<userId>`, TTL mặc định 30 ngày sau thay đổi. Dòng giỏ gồm
ID, sản phẩm, size/màu, quantity 1–99 và revision. JSON giỏ cũ thiếu revision
được đọc như revision 0. WATCH/MULTI retry có giới hạn chống ghi đè đồng thời.

Giá/tên/ảnh tải lại từ Catalog; thêm giỏ chưa giữ hàng/quota. Item ngừng bán trả
available=false và không được checkout. Xóa giỏ không phụ thuộc Catalog.

Quote tính lại tiền hàng/phí giao/coupon và trả quoteFingerprint. Client mới gửi
fingerprint cùng expectedCartItems gồm id/quantity/revision khi tạo đơn. Server
tính lại rồi trả 409 nếu khác; không lấy giá client làm nguồn sự thật. Fingerprint
không giữ giá/kho. Hai trường mới còn tùy chọn để client cũ tiếp tục hoạt động;
client cũ không gửi fingerprint chưa có bảo vệ xác nhận lại thay đổi báo giá.

Worker chỉ consume dòng có ID và revision khớp snapshot đơn. Dòng vừa sửa được
giữ lại; unique active `(user_id,cart_item_id,cart_item_revision)` chặn mua trùng
một phiên bản và cho phép mua phiên bản mới sau khi khách xác nhận.

### Đơn hàng và khuyến mãi

```mermaid
sequenceDiagram
    actor U as Khách
    participant O as Order
    participant C as Cart / Catalog
    participant I as Inventory
    participant P as PostgreSQL Order
    participant K as Kafka / Notification
    U->>O: POST orders + key + snapshot / fingerprint
    O->>C: Tải giỏ và giá server ngoài transaction
    O->>P: Khóa request / coupon; commit đơn + items + claim + event
    O-->>U: 201 PENDING
    O->>I: Worker giữ toàn bộ kho + quota trong transaction Inventory
    O->>P: CONFIRMED hoặc CANCELLED; lỗi tạm thời thì retry
    O->>C: Consume đúng revision khi giữ thành công
    O->>K: Phát event đã commit, có thể phát lại cùng ID
```

Order ID suy ra từ user + Idempotency-Key. Cùng key/cùng body trả đơn cũ; khác
body trả 409. Transaction khóa request và đọc lại đơn **trước** kiểm tra lượt
coupon, nên hai request đồng thời cùng key vẫn trả cùng đơn khi chỉ còn một lượt.
Giỏ và HTTP được đọc ngoài transaction; khóa coupon, kiểm tra lại điều kiện,
insert đơn/items và claim cùng commit/rollback. Mọi coupon được ghi claim kể cả
không giới hạn. Một order tối đa một claim, có FK nội bộ tới order.

Coupon PERCENT/FIXED/SHIPPING kiểm tra active, thời gian, min subtotal, trần giảm,
lượt toàn cục/tài khoản. Một coupon/đơn và cho kết hợp Flash Sale như trước.
Hủy/từ chối đơn hoàn claim và giảm counter trong transaction thay trạng thái.
Worker reconcile vẫn đối soát; gửi lại request không chiếm thêm lượt.

Mất phản hồi: giữ key, tra `/orders/by-request/{key}`. Nếu chưa thấy, abandon
trả ORDER_FOUND hoặc ghi ABANDONED để chặn POST đến muộn. Marker không có item,
COD hoặc notification, không hiện lịch sử mua hàng. Không đổi key chỉ vì timeout.

Snapshot tiền dùng NUMERIC/BigDecimal. DB kiểm tra subtotal item = quantity ×
unit_price, total = subtotal + shipping_fee − discount; deferred constraint
trigger kiểm tra tổng items bằng subtotal đơn lúc commit, ngoại lệ ABANDONED.
Currency VND được lưu rõ ràng; không làm tròn/sửa tiền lịch sử để ép qua kiểm tra.

### Giữ kho, Flash Sale và phục hồi

Kho/quota thuộc cùng Inventory và cùng transaction: tất cả dòng cùng thành công
hoặc rollback. Khóa theo batch/order trước, variant theo ID tăng, allocation theo
ID tăng. Batch giữ fingerprint toàn bộ lines và trạng thái cuối bền vững.

| Lệnh | Chưa có batch | RESERVED | RELEASED / FINALIZED |
| --- | --- | --- | --- |
| Reserve | Tạo batch, giữ kho/quota | Cùng nội dung không trừ lại; khác nội dung trả 409 | Từ chối request đến muộn |
| Release | Ghi tombstone RELEASED | Hoàn đúng holds, bỏ holds, đóng RELEASED | RELEASED không cộng lại; FINALIZED từ chối hoàn |
| Finalize | Trả xung đột | Bỏ holds, đóng FINALIZED, không cộng available | FINALIZED idempotent; RELEASED từ chối |

Batch chỉ đóng khi không còn holds. Order worker dùng claim ID/lease 30 giây,
chỉ claim hiện hành được xác nhận/từ chối. Timeout/5xx retry cùng order; lỗi
nghiệp vụ chuyển CANCELLED/REJECTED và hoàn coupon. Worker đóng batch bị từ chối
và ghi rejection_reconciled_at sau ACK, để Inventory mất kết nối không làm mất
công việc ngăn request đến muộn. Giỏ không bị xóa khi thiếu hàng.

Campaign sở hữu offers; allocation giữ capacity/available riêng với tồn vật lý.
Chọn giá sale hợp lệ thấp nhất, hòa giá theo campaign ID. Worker kiểm tra lại
thời gian và giá snapshot khi reserve; 201/quote chưa giữ quota. Admin kích hoạt
campaign tạo allocation còn thiếu, không reset lượt đã dùng. Thay đổi điều kiện
chương trình đã dùng bằng đợt/code mới và vô hiệu hóa đợt cũ; chưa có sửa quota
đang bán hoặc cập nhật điều kiện coupon đã sử dụng qua API.

### Giao hàng và thu COD

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> CONFIRMED: Giữ thành công
    PENDING --> CANCELLED: Thiếu hàng / sale lỗi / khách hủy
    CONFIRMED --> CANCELLED: Khách hủy
    CONFIRMED --> PROCESSING: Admin chuẩn bị
    PROCESSING --> SHIPPED: Có mã vận đơn
    SHIPPED --> DELIVERED: COD đã thu hoặc online PAID
    CANCELLED --> [*]
    DELIVERED --> [*]
```

Khách chỉ hủy PENDING/CONFIRMED. Hủy thành RELEASE_PENDING rồi RELEASED sau hoàn
kho/quota; thiếu hàng dùng REJECTED. DELIVERED có thể tạm RESERVED trước worker
chuyển FINALIZED; chốt không cộng lại tồn hay lượt sale.

Payment giữ một bản ghi `payment.cod_collections` trên mỗi đơn COD: amount_due bằng total,
NOT_COLLECTED → COLLECTED hoặc VOID khi hủy. API giao thành công cần số tiền đúng,
tham chiếu và ADMIN. Payment ghi bằng chứng thu trước; Order xác minh phản hồi,
ghi bản đọc COD rồi đổi DELIVERED và event trong transaction Order. Nếu mất phản
hồi giữa hai service, cùng tham chiếu thu tiền trả lại bằng chứng cũ để đồng bộ
tiếp, không thu lại. Retry cùng
kết quả không thu hai lần. Đây là xác nhận thu tiền, chưa phải đối soát chuyển
tiền từ hãng vận chuyển. Đơn cũ thiếu chứng cứ có legacy_unverified=true, không
suy ra đã thu chỉ vì trạng thái DELIVERED.

ETA lưu DATE, API trả YYYY-MM-DD. EXPRESS hiện 30.000đ, STANDARD/STORE_PICKUP 0đ.
Chưa tích hợp hãng vận chuyển tự động hoặc quản lý điểm nhận; STORE_PICKUP cần
luồng vận hành điểm nhận trước khi dùng thực tế. Giao thất bại/đổi trả sau SHIPPED
chưa có endpoint nghiệp vụ riêng, không tự đổi thành DELIVERED hoặc hoàn kho.

### Lịch sử, Kafka và thông báo

ordering.order_events hợp nhất lịch sử/outbox, thay bảng fulfillment events cũ.
Ghi trạng thái trước/sau, sequence, tác nhân, lý do, timestamp và payload bất biến
cùng transaction nghiệp vụ; chỉ metadata phát sự kiện được cập nhật.

Publisher claim event cần phát nhỏ nhất chưa hoàn thành của từng order bằng lease,
SKIP LOCKED và claim token. Sau ACK mới đánh dấu published; lỗi backoff rồi retry.
Không phát event tiếp theo cùng order khi event trước đang chờ; order khác vẫn
xử lý. Kafka key là order ID. Timeout có thể phát lại, không hứa exactly-once.

Giữ contract ORDER_CREATED cho thông báo đơn đã CONFIRMED; các mốc PROCESSING,
SHIPPED, DELIVERED, CANCELLED dùng type tương ứng. Notification dùng event ID làm
PK, phát lại không nhân bản hoặc reset read. App đọc notification qua API, mở
đơn qua Order để lấy trạng thái chính thức. Snapshot migration/ABANDONED không phát.
DLT/replay tự động cho message độc hoặc nghiệp vụ thông báo marketing chưa có API.

## Những bảng được bổ sung/hợp nhất

| Bảng | Dữ liệu / ràng buộc |
| --- | --- |
| inventory.reservation_batches | order_id PK, fingerprint, state, legacy_import, timestamps; FK cha cho stock/sale holds. Không FK sang Order DB. |
| inventory.stock_movements | Variant/batch FK, operation_key unique, loại/số lượng/delta/tồn sau, tác nhân/lý do/thời điểm; append-only. |
| payment.cod_collections | Order PK/FK, tiền phải thu/đã thu, currency, status, reference/người/thời điểm thu, legacy_unverified; CHECK bằng chứng theo trạng thái. |
| ordering.order_events | Event PK, order FK, unique order/sequence, trạng thái/tác nhân/lý do/payload, version; lease/retry/published metadata. Hợp nhất từ bảng cũ, không có hai log lâu dài. |

Bản nâng cấp đơn quản trị/kho đã áp dụng lên DB chính ngày23/12/2026 sau khi
người dùng phê duyệt: Auth V7, Catalog V11, Customer V8, Order V7, Notification V5
(38 migration,64 bảng: Auth7/Catalog25/Customer16/Order11/Notification5). Catalog
V10/V11 và Order V7 đã chạy; chỉ tạo Kho mặc định cho tồn/hold hiện có.216 tests
backend đạt. Năm backup DB chính được restore đối chiếu trước rollout; sau nạp7
dịch vụ, dữ liệu trên các cột cũ của52 bảng khớp toàn bộ.140 biến thể có140 số dư
kho; sai lệch available/hold, số âm và các kiểm tra toàn vẹn đều bằng0.24 kiểm tra
HTTP sau triển khai đạt; canonical ERD được sinh từ schema chính đã nâng cấp.
Backup hiện hành trong frontend .dart_tool/admin-e2e/
pre-upgrade-backup-20261223T085246Z; log/metadata cùng thư mục, không đưa vào Git.
Xem docs/admin-order-warehouse-api.md.

Mốc lịch sử trước nâng cấp: sau tích hợp media/review/return/admin ngày22/12
có57 bảng vật lý, gồm cả
Flyway và bảng khóa/audit: Auth7, Catalog20, Customer16, Order9, Notification5.
ERD được sinh lại từ schema đang chạy trong docs/erd. Các bảng mới chi tiết ở
[admin-platform-api.md](admin-platform-api.md), [media-api.md](media-api.md),
[reviews-api.md](reviews-api.md) và [returns-api.md](returns-api.md).
Các cột active của variant, currency/rejection marker của order, revision của item
và DATE ETA phục vụ trực tiếp các luồng trên. Không thêm database/service mới.

## Triển khai Flyway và bảo toàn dữ liệu

Bộ hiện tại: Auth V7, Catalog V11, Customer V8, Order V7, Notification V5, tổng
38 migration. Đợt dọn17/12 trước đó có26 file; media/review/return và admin dùng
phiên bản mới bổ sung, không viết lại SQL đã áp dụng. Phiên bản kế tiếp tương ứng
8/12/9/8/6. Không sửa V1/V2, clean/repair hoặc xóa lịch sử Flyway. Các dump đã
publish trong D:\PostgreSQL là bản lịch sử trước các thay đổi mới, cần migrate
và kiểm tra trên DB rỗng khi khôi phục; đợt này không publish dump mới.

Dữ liệu mẫu bị loại bằng manifest cố định 34 user ID/66 order ID, không đặt
DELETE theo miền email vào migration chung cho mọi môi trường. Diễn tập trên
bản khôi phục trước; mọi dữ liệu ngoài tập này, cấu hình và dữ liệu sản phẩm
được kiểm chứng bằng 24 tập hash đầy đủ. Catalog hoàn stock/quota và bỏ holds
trong transaction; Order xóa đúng dependent events/items/COD/claims; Customer,
Notification và cuối cùng Auth chỉ xóa theo các ID đã chốt. Ràng buộc FK vẫn bật.
Chính sách immutable event được nới đúng transaction dọn mẫu rồi bật lại; ledger
kho giữ nguyên bảo vệ append-only, ghi điều chỉnh thật thay vì sửa lịch sử.

Khi triển khai bình thường:

1. Dừng ghi, backup và verify restore; lưu dữ liệu/định danh DB cần bảo vệ.
2. Restore thử sang database tên riêng và chạy Flyway bằng JAR mới.
3. Đối chiếu schema, hàng dữ liệu dự kiến giữ, tiền/kho/quota và kiểm thử API.
4. Áp dụng chính, đối chiếu lại, cập nhật ERD và xuất dump mới có verify restore.
5. Archive bản trước thay đổi trong một ZIP đã kiểm tra hash; dọn đúng tài nguyên
   tạm đã ghi tên/OID. Không restore đè lên dữ liệu mới phát sinh.

```powershell
.\scripts\migrate-databases.ps1 -PostgresPrefix ecommerce_rehearsal_example_ -BackupDirectory .local-runtime\before-upgrade
```

Migrate tắt worker/seed/Auth cleanup/Kafka listener/bootstrap và dừng các process
nó tạo. Không còn helper tự nhập dữ liệu import cũ khi chạy migrate. Worker mặc
định bật khi khởi động app bình thường; environment của caller được trả lại.

## SQL chỉ có một nguồn quản lý

Mỗi service giữ các migration tại `src/main/resources/db/migration/V*__*.sql`.
Các phiên bản đã chạy phải giữ nguyên. Thay đổi tiếp theo thêm phiên bản mới,
không sửa checksum hay chạy lại toàn bộ file khởi tạo lên database có dữ liệu.

Migration tổ chức module dùng `ALTER TABLE ... SET SCHEMA`, giữ nguyên ID, dữ liệu,
khóa, index và liên kết. Hàm/trigger của Order dùng tên bảng có schema đầy đủ.
Mã JDBC cũng dùng tên như `product.products`, `ordering.orders`, không phụ thuộc
vào `search_path` của phiên pgAdmin.

Không duy trì thêm bản SQL tổng hợp để sửa tay hoặc truy vấn xem nhanh. File SQL
được sinh bằng công cụ PostgreSQL; ERD là tài liệu thiết kế. Lệnh Backup giữ cách
sắp xếp dễ đọc ở các lần xuất tiếp theo, không cần chỉnh từng file bằng tay.

```powershell
# Tạo các database còn thiếu; Flyway tạo/cập nhật schema khi service khởi động.
.\scripts\database.ps1 -Action Initialize

# Áp dụng Flyway bằng JAR hiện tại, tạm tắt worker/seed/cleanup trong lần chuẩn bị.
.\scripts\migrate-databases.ps1

# Xem bảng/số dòng và kiểm tra liên kết giữa service.
.\scripts\database.ps1 -Action Status
.\scripts\database.ps1 -Action Check

# Cập nhật ERD từ cấu trúc sau khi migration đã được áp dụng.
.\scripts\database.ps1 -Action ERD -Directory docs\erd
```

## Seed data tách khỏi migration

Seed mặc định tắt. Các Seeder nằm trong module nghiệp vụ, không đặt INSERT dữ
liệu mẫu vào migration. Tài khoản vận hành vẫn là cơ chế opt-in riêng, không có
endpoint đăng ký tài khoản quản trị công khai.

Chỉ chạy seed trong môi trường demo/test riêng có database và Redis riêng. Không chạy lại trên bộ database chính vừa dọn: 8 sản phẩm và cấu hình hiện hữu đã được giữ. Sau khi build JAR và bật hạ tầng của môi trường demo, có thể tạo catalog mẫu:

```powershell
.\scripts\seed-data.ps1 -Catalog
```

Lệnh chạy Catalog tạm trên cổng 8382 rồi tự dừng, thêm sản phẩm khi catalog trống
và thêm tồn kho/quota còn thiếu; không reset số lượng/quota đã sử dụng. Để thêm
khách hàng, địa chỉ, wishlist, giỏ và đơn mẫu, khởi động đủ bảy service của môi trường demo rồi chạy:

```powershell
# DEMO_SEED_PASSWORD đặt trong .env, 8-72 ký tự; không commit.
.\scripts\seed-data.ps1 -Users 5 -OrdersPerUser 2
```

Mỗi batch khách hàng mới dùng email miền `example.test`. Chạy batch mới sẽ tạo
thêm bản ghi qua API thật, gồm xử lý tồn kho và thông báo Kafka.

## Backup và restore

Để có lịch chạy, nhiều phiên bản, Redis và cảnh báo, dùng
[backup tự động](automatic-backup.md). Các lệnh bên dưới là công cụ xuất/restore
SQL thủ công; mỗi bản SQL có thêm `database-manifest.json` dùng để kiểm chứng.

```powershell
.\scripts\database.ps1 -Action Backup -Directory D:\PostgreSQL

# Restore thử vào database MỚI TRỐNG. Công cụ từ chối ghi đè database đã có bảng.
.\scripts\database.ps1 -Action Restore -File D:\PostgreSQL\ecommerce_catalog.sql -TargetDatabase ecommerce_catalog_restore
```

Backup dùng `pg_dump`/`pg_restore` chuẩn trong container cùng phiên bản server,
giữ đủ schema, bảng, dữ liệu, view/hàm/trigger và lịch sử Flyway, bỏ owner/quyền
phụ thuộc máy. Archive nhị phân chỉ là file tạm trong container; file xuất cuối
cùng vẫn là SQL văn bản, một file cho mỗi service.

Thứ tự đọc: **SET cần thiết → schema → bảng/cột và view → dữ liệu → khóa/index
→ hàm trigger → trigger và các khóa ngoại còn lại**. Công cụ điều chỉnh mục lục
TOC của `pg_restore`, không cắt/dò nội dung SQL hay sửa thân hàm/dữ liệu. Các hàm
thông thường cần cho default/view giữ thứ tự phụ thuộc; hiện các hàm nghiệp vụ
của Catalog/Order đều là hàm trigger nên nằm sau phần bảng. SET vẫn ở đầu để
thiết lập đúng phiên khôi phục. Không sửa migration đã áp dụng hoặc checksum.

Trước khi xuất cả bộ, mỗi file được khôi phục thử trong database tạm và đối chiếu
toàn bộ cấu trúc/nội dung mọi bảng. Database tạm tự xóa sau kiểm tra. Các service
có snapshot riêng; nếu nguồn đổi trong lúc backup, công cụ dừng để chạy lại.

Năm file `ecommerce_<service>.sql` trong `D:\PostgreSQL` chỉ dùng sao lưu/khôi phục.
Các lệnh SET/ALTER và lệnh psql trong dump thuộc định dạng công cụ PostgreSQL;
dùng lệnh Restore ở trên. Để xem thiết kế, đọc migration/ERD. Để xem dữ liệu trong
pgAdmin, mở đúng database → Schemas → module → Tables → View/Edit Data → All Rows.

## Kiểm thử

`run-business-tests.ps1` chạy unit/JDBC/Flyway và build JAR. Mỗi suite JDBC có
database tạm riêng để kiểm tra tất cả schema module; cleanup kiểm tra tên và OID.
`run-order-integration.ps1` kiểm tra toàn bộ API, concurrency, quota và delivery
trên năm database tạm, Redis/Kafka/Mailpit. Database/giỏ test tự dọn khi kết thúc;
dùng `-KeepData` nếu cần giữ để điều tra. Các smoke/recovery script còn lại là
thành phần kiểm thử được sử dụng, không phải bản sao SQL.
