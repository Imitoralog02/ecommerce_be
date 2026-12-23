# Flutter ↔ Backend API v1 (MVP)

Flutter chỉ gọi gateway `/api/v1`. Các service nội bộ không phải endpoint của app. Payload tiền tệ dùng số VND (backend `BigDecimal`), không gửi giá tính ở client làm nguồn sự thật.

## Phạm vi có API thật

| Màn hình/chức năng | Backend | Ghi chú hợp đồng |
|---|---|---|
| Đăng ký/đăng nhập/hồ sơ | `/auth/register`, `/auth/login`, `/auth/refresh`, `/auth/logout`, `GET/PUT /me` | Login/register trả `accessToken`, `refreshToken`, `expiresIn`, `refreshExpiresIn`, `user`. `PUT /me` hiện cập nhật `fullName`, `phone`; email không chỉnh tại đây. |
| Đặt lại mật khẩu | `POST /auth/password-reset/request`, `POST /auth/password-reset/confirm` | Request nhận `email`, luôn trả `204` với email hợp lệ. Confirm nhận `email`, `code` 8 chữ số, `newPassword`; trả `204` khi thành công, `400` khi mã sai/hết hạn. Mã gửi qua email, hạn 10 phút, tối đa 5 lần sai, giới hạn gửi lại 1 phút. Sau thành công app xóa phiên cũ và chuyển về đăng nhập. |
| Catalog | `/products`, `/products/featured`, `/products/{id}`, `/categories`, `/products/{id}/availability` | Size/màu gửi đúng chuỗi `availableSizes`/`colorNames`; màu hex ở `availableColors`. Ảnh demo là đường dẫn asset Flutter. |
| Flash Sale | `GET /flash-sales/active` | Trả chiến dịch đang diễn ra cùng sản phẩm và giá sale. Cùng giá này được trả bởi `/products` và dùng khi giỏ hàng tải lại sản phẩm; đơn COD luôn tính lại theo giỏ server. |
| Giỏ hàng | `/cart`, `/cart/items`, `/cart/items/{itemId}` | Dùng itemId/revision do backend trả; tiền là dữ liệu server. Item có available=false vẫn xóa được, không được checkout. Tranh chấp Redis kéo dài trả 409 để tải lại. |
| Sổ địa chỉ và wishlist | `/addresses`, `/wishlist` | Địa chỉ có các trường `streetAddress`, `ward`, `district`, `city`; không gửi `fullAddress` đã ghép. Mỗi tài khoản có tối đa một địa chỉ mặc định; nếu đổi mặc định đồng thời có thể nhận `409` và cần tải lại danh sách. Wishlist dùng cập nhật nguyên tử, giới hạn 100 sản phẩm và trả `409` khi đầy hoặc tranh chấp liên tiếp. |
| Checkout COD | `POST /orders/quote`, `POST /orders`, `GET /orders/by-request/{key}`, `POST /orders/by-request/{key}/abandon`, `GET /orders/{id}`, `PATCH /orders/{id}/cancel` | Tạo đơn yêu cầu `Idempotency-Key` ổn định và lưu key theo tài khoản cho đến khi xác minh được kết quả. `GET /orders/by-request/{key}` trả `404` nếu chưa tìm thấy đơn. Chỉ `paymentType=CASH_ON_DELIVERY`; `couponCode` tùy chọn được server kiểm tra và tính lại khi tạo đơn. |
| Mã ưu đãi | `GET /promotions` | Trả các mã đang có hiệu lực cùng `available`, `remainingUses` theo tài khoản đăng nhập. Checkout dùng danh sách này để gợi ý mã, vẫn kiểm tra lại qua `/orders/quote`. |
| Vận hành đơn | `PATCH /orders/{id}/fulfillment` | Chỉ ADMIN. CONFIRMED → PROCESSING → SHIPPED → DELIVERED. SHIPPED cần trackingNumber; DELIVERED cần codCollection.amount/reference. estimatedDelivery là YYYY-MM-DD. Trả 409 nếu trạng thái xung đột/chưa giữ hàng. |
| Lịch sử và COD | `GET /orders/{id}/events`, `GET /orders/{id}/payment` | Chỉ chủ đơn hoặc ADMIN. Event trả eventId/sequence/eventType/fromStatus/toStatus/actorType/actorId/reasonCode/occurredAt. Payment trả amountDue/amountCollected/currency/status/collectionReference/collectedBy/collectedAt/legacyUnverified. |
| Thông báo | `/notifications`, `/notifications/{id}/read` | Backend có `type`, `title`, `message`, `referenceId`, `read`, `createdAt`; icon và nhãn thời gian do Flutter trình bày. |

Ở chế độ API thật, số điện thoại tài khoản được đọc/ghi qua `GET/PUT /me` trong `ecommerce_auth / account.users`; số điện thoại người nhận và địa chỉ được đọc/ghi qua `/addresses` trong `ecommerce_customer / address.shipping_addresses`. Checkout dùng địa chỉ được chọn và lưu bản chụp người nhận vào đơn hàng. Danh sách địa phương trong Flutter chỉ là gợi ý; người dùng có thể nhập địa phương khác, và API lưu chính chuỗi đã nhập.

Khuyến mãi COD nằm trong `ecommerce_order / promotion.promotions`. Dữ liệu demo `NEORA10`, `NEORA30K`, `FREESHIP` chỉ được thêm nếu chưa tồn tại; đặt `PROMOTION_DEMO_SEED=false` để tắt. Mỗi mã demo tối đa 1.000 lượt tổng cộng và một lượt cho mỗi tài khoản. Seeder chỉ chèn mã còn thiếu khi được bật, không sửa định nghĩa đang có; bộ đối soát runtime tính lại lượt từ claim của các đơn còn hiệu lực. `POST /orders/quote` nhận `{"shippingType":"EXPRESS","couponCode":"NEORA10"}` và trả `subtotal`, `shippingFee`, `discount`, `total`, `currency`. `POST /orders` dùng cùng mã, tính lại theo giỏ hiện tại và trả `couponCode` trên đơn. Tạo đơn/items và giữ lượt cùng transaction PostgreSQL với khóa request/coupon; đổi trạng thái hủy/từ chối hoàn lượt nguyên tử. Worker định kỳ vẫn đối soát. Mã hết hạn, không đủ giá trị tối thiểu hoặc không phù hợp cách giao hàng trả lỗi 400; mã hết lượt trả 409.

Chiến dịch Flash Sale nằm trong PostgreSQL `ecommerce_catalog / flash_sale.flash_sales`; từng ưu đãi nằm trong `flash_sale_offers` với `campaign_id`, `product_id`, `sale_price`, `quota`. API giữ nguyên `startsAt`, `endsAt`, `active` và danh sách sản phẩm. Offer cũ chưa có quota dùng mặc định 20 lượt. Giá sale hợp lệ phải lớn hơn 0 và thấp hơn giá thường; Catalog trả `price`, `originalPrice`, `flashSaleId`, `flashSaleRemaining`. Khi hết lượt, Catalog trả giá thường và bỏ sản phẩm khỏi danh sách sale.

Cart và Order không dùng giá client làm nguồn sự thật. Đơn lưu `flashSaleId`; worker giữ tồn kho và lượt Flash Sale trong cùng một transaction PostgreSQL, hoàn lượt khi hủy và chốt lượt khi giao xong. `flash_sale_allocations` lưu `capacity`, `available`, khóa `id` dạng `campaignId:productId`; các lượt giữ nằm trong `flash_sale_reservations`. Admin kích hoạt tạo allocation còn thiếu; luồng đọc vẫn khởi tạo cho chiến dịch demo/legacy. Không tự đặt lại hạn mức đã dùng. Dữ liệu demo `demo_week` được tạo một lần, có hiệu lực 7 ngày; đặt `FLASH_SALE_DEMO_SEED=false` để tắt. Đợt mới cần chiến dịch/ưu đãi hợp lệ trong PostgreSQL. Màn Flutter chế độ API thật tiếp tục tải lại danh sách mỗi 15 giây và kiểm tra giá mới nhất khi mở chi tiết.

Thông báo nằm trong PostgreSQL `ecommerce_notification / inbox.notifications`. Event ID là khóa duy nhất; nhận lại event Kafka không tạo bản ghi mới và không đặt lại trạng thái `read`. API danh sách và đánh dấu đã đọc giữ nguyên payload; cập nhật đã đọc được giới hạn theo user trong một câu SQL.

Catalog kiểm tra chiến dịch còn hiệu lực tại thời điểm worker giữ lượt. Đơn đang
`PENDING` có thể chuyển thành `CANCELLED`/`REJECTED` nếu Flash Sale hết hạn trước
khi giữ lượt thành công; app phải chờ kết quả đơn thay vì coi giá sale là đã chốt
khi nhận HTTP `201`.

## Ánh xạ trạng thái đơn

| Backend | Flutter hiện tại | Cách xử lý |
|---|---|---|
| `PENDING` + `inventoryState=PENDING` | `pendingConfirmation` | Đơn đang chờ giữ hàng; đọc lại `GET /orders/{id}`. Chưa hiển thị như đơn chắc chắn được chấp nhận. |
| `CONFIRMED` + `RESERVED` | `processing` | Đã giữ hàng và chấp nhận COD. |
| `CANCELLED` + `REJECTED` | `cancelled` | Thiếu hàng; giỏ không bị xóa. |
| `CANCELLED` + `RELEASE_PENDING` | `cancelled` | Người dùng đã hủy, backend đang hoàn kho. |
| `CANCELLED` + `RELEASED` | `cancelled` | Đã hoàn kho. |
| `PROCESSING`, `SHIPPED`, `DELIVERED` | `processing`, `shipping`, `delivered` | API vận hành chuyển trạng thái theo thứ tự; app đọc `trackingNumber`, `estimatedDelivery` khi backend cung cấp. |

Với đơn `DELIVERED`, `inventoryState` có thể tạm là `RESERVED` trong lúc worker chốt tồn kho, sau đó là `FINALIZED`. Trạng thái giao hàng trên app không phụ thuộc vào bước chốt tồn kho này.

Khi `POST /orders`, app gửi `expectedCartItems: [{"id": "<cartItemId>", "quantity": 1}]` lấy từ giỏ vừa tải. Backend trả `409` nếu giỏ đã đổi trước khi tạo đơn.

Client mới gửi thêm revision từng dòng và quoteFingerprint từ POST /orders/quote:

```json
{
  "shippingType": "STANDARD",
  "paymentType": "CASH_ON_DELIVERY",
  "recipientName": "Người nhận",
  "phone": "0901234567",
  "addressLine": "Địa chỉ đã xác nhận",
  "couponCode": null,
  "expectedCartItems": [{"id": "<cartItemId>", "quantity": 1, "revision": 0}],
  "quoteFingerprint": "<64 ký tự từ response quote>"
}
```

Nếu giá/sale/coupon/phí/số lượng/revision đổi, server trả 409 và app phải báo giá
lại để khách xác nhận. Không tự cập nhật fingerprint rồi gửi lại mà bỏ qua khách.
Các trường mới còn tùy chọn để tương thích client cũ; client không gửi fingerprint
chưa có bảo vệ xác nhận lại giá thay đổi. Retry cùng key phải giữ nguyên body và
fingerprint cũ; nếu đơn đã có thì trả snapshot cũ, không tính lại theo giỏ đã dọn.

Worker consume theo ID + revision đã chụp; giỏ Redis cũ thiếu revision đọc như 0.
Wishlist item unavailable trả product=null, available=false; UI cần xử lý trạng
thái này. Cart trả product placeholder và available=false, không cộng thành món
có thể mua. Không biến lỗi mạng Catalog thành unavailable.

Khi giao thành công, ADMIN gửi bằng chứng thu COD trong cùng request:

```json
{"status":"DELIVERED","codCollection":{"amount":459000,"reference":"COD-RECEIPT-001"}}
```

Amount phải bằng total đơn, không phải giá client tính lại. Cùng số tiền/tham
chiếu được retry an toàn. Hủy đơn chưa thu chuyển payment thành VOID. Dữ liệu cũ
thiếu chứng cứ có legacyUnverified=true; không hiển thị như đã thu tiền chắc chắn.

## API quản trị dữ liệu

Các đường dẫn dưới đây đi qua Gateway và yêu cầu JWT ADMIN. Chưa có endpoint
công khai tự cấp quyền ADMIN. Payload chi tiết theo các request record trong
feature tương ứng; controller dùng Bean Validation và ràng buộc database.

| API | Hành vi |
| --- | --- |
| GET `/admin/products`, GET `/admin/products/{id}` | Xem cả sản phẩm nháp/ngừng bán. |
| POST `/admin/products`, PUT `/admin/products/{id}` | Tạo nháp/cập nhật sản phẩm. Gửi pieceNumber/title/brand/category/price/sizes/colors và heroPiece/active; color có name/code hex. Active cần ảnh và ít nhất một biến thể active; stats/createdAt cũ được giữ. |
| GET/POST `/admin/products/{id}/variants` | Xem/tạo tổ hợp size/color đã khai báo; tạo tồn 0, không reset tổ hợp đã có. |
| PATCH `/admin/products/{id}/variants/active` | Body size/color/active, ngừng bán riêng biến thể. |
| POST `/admin/products/{id}/stock-adjustments` | Header Idempotency-Key 8–128 ký tự chữ/số/_/-. Body size/color/delta/reason; retry cùng key không cộng/trừ hai lần, đổi nội dung trả 409. |
| GET `/admin/products/{id}/stock-movements?page=0&size=100` | Nhật ký mới nhất, tối đa 200 dòng/trang; operationKey/kind/quantity/deltaAvailable/availableAfter/actorType/actorId/reason/occurredAt. |
| GET/POST `/admin/flash-sales` | Tạo campaign gồm title/startsAt/endsAt/active/offers(productId,salePrice,quota). Giá sale thấp hơn giá thường, quota 1–1.000.000. |
| PATCH `/admin/flash-sales/{id}/active` | Bật/tắt; bật tạo allocation thiếu, không đặt lại lượt cũ. |
| GET/POST `/admin/promotions` | Tạo code/title/type/value/minSubtotal/maxDiscount/startsAt/endsAt/active/maxTotalUses/maxUsesPerUser; type PERCENT/FIXED/SHIPPING. |
| PATCH `/admin/promotions/{code}/active` | Bật/tắt code, giữ claims/counters. Thay điều kiện chương trình đã dùng bằng campaign/code mới. |

Các lỗi dữ liệu đang được tham chiếu/trùng khóa/ràng buộc trả 409 DATA_CONFLICT,
không trả chi tiết SQL. Không xóa sản phẩm đã được biến thể/Flash Sale tham chiếu;
dùng cờ active và giữ snapshot đơn cũ.

`POST /orders` trả `201` với đơn `PENDING`, **không phải** xác nhận đã giữ được hàng. Sau khi có `id`, app phải theo dõi trạng thái hoặc cho người dùng xem lịch sử đơn. Nếu mất phản hồi, giữ key và tra cứu `GET /orders/by-request/{key}` trước. Khi cần đặt lại mà tra cứu vẫn `404`, gọi `POST /orders/by-request/{key}/abandon`: response `ORDER_FOUND` kèm `order` nghĩa là đơn cũ đã được tạo; `ABANDONED` nghĩa là backend đã chặn key cũ và app có thể tạo key mới. Marker `ABANDONED` không hiện trong lịch sử đơn. Nếu thao tác này lỗi, app giữ key và chưa tạo đơn mới.

## Chưa nối vào API thật

- Thanh toán thẻ/Apple Pay/MoMo/ZaloPay và ví/coin/quà tặng: backend chưa hỗ trợ. Quên mật khẩu đã có API và email local qua Mailpit; khi phát hành cần cấu hình SMTP production. Voucher COD cơ bản đã có ở backend; ví voucher và các loại mã phức tạp trên app vẫn là demo. Ẩn/khóa các lựa chọn chưa hỗ trợ trước khi phát hành.
- Tích hợp đơn vị vận chuyển và ETA tự động, đánh giá, đổi trả, live chat, visual search và thông báo khuyến mãi chưa có endpoint/backend đầy đủ. Không biến mock thành giao dịch hoặc trạng thái thật.
- Chế độ API thật có ô nhập mã và danh sách mã đang có từ `GET /promotions` tại checkout; app gọi `POST /orders/quote` để kiểm tra và gửi cùng mã khi tạo đơn. Màn ví voucher đọc API và chỉ cho sao chép mã, không hiển thị xu/hạng/thao tác lưu voucher giả. Màn Flash Sale đọc API. Các mã demo phức tạp, lựa chọn thanh toán mẫu, nút đánh giá/đổi trả/chat ở chi tiết đơn và tìm kiếm ảnh chưa bật. Các màn demo còn lại cần được rà theo luồng phát hành trước khi công bố ứng dụng.
- Flutter đã dùng repository gọi API cho đăng nhập, catalog, giỏ, địa chỉ, wishlist, COD, lịch sử đơn và thông báo. Các tính năng còn lại trong danh sách này vẫn dùng mock hoặc lưu cục bộ; khi nối tiếp cần DTO/network data source và xử lý bất đồng bộ theo từng feature.

## Chọn một phần sản phẩm trong giỏ

- `POST /orders/quote` và `POST /orders` nhận `cartItemIds`: danh sách ID dòng giỏ
  muốn mua (1–200 phần tử, không trùng). Nếu bỏ trường này, API giữ hành vi cũ là
  lấy toàn bộ giỏ; danh sách rỗng không được hiểu là chọn tất cả.
- Quote, voucher, phí giao hàng và fingerprint chỉ tính các dòng được chọn.
  Không được tự bỏ qua dòng đã chọn nếu nó không còn trong giỏ: API trả 409 để
  người dùng tải lại/xác nhận. Dòng chưa chọn ngừng bán không chặn đơn này.
- `expectedCartItems` phải khớp các dòng được chọn, gồm quantity/revision hiện có;
  `quoteFingerprint` phải thuộc đúng tập sản phẩm và mức giá đã xác nhận.
- Lựa chọn tham gia fingerprint idempotency; đổi thứ tự cùng tập ID không tạo
  yêu cầu khác. Client cũ không gửi trường mới vẫn tương thích.
- Đơn chỉ ghi các dòng đã chọn; worker chỉ xóa các dòng đã mua theo ID/revision,
  giữ nguyên các món chưa chọn trong giỏ. Không xóa toàn bộ giỏ để mô phỏng chọn.

## Kiểm chứng bắt buộc trước khi thay provider

1. Chạy PostgreSQL, Redis, Kafka, Mailpit và các service; kiểm tra luồng qua gateway trên thiết bị/emulator.
2. Kiểm thử đầy đủ đăng nhập → thêm giỏ → quote → đặt COD → xác nhận/thiếu hàng → hủy → notification.
3. Thử gửi lại request với cùng key, gửi đồng thời nhiều thao tác trên một giỏ, restart service giữa lúc giữ hàng, và mất kết nối catalog/cart/Kafka.
4. Nạp tồn kho thật; `INVENTORY_DEMO_SEED_QUANTITY=20` chỉ dành cho catalog demo.

## Private image uploads

See [media-api.md](media-api.md) for authenticated multipart upload, private image reads, deletion, limits and Flutter integration.

## Verified product reviews

See [reviews-api.md](reviews-api.md) for delivered-order validation, photo consent/publication, pagination, voting and owner deletion.

## Return requests

See [returns-api.md](returns-api.md) for owned delivery eligibility, quantity/idempotency rules, private evidence, cancellation and audited manual admin processing.
