# Nghiệm thu checkout native sau P1

**Cập nhật runner sau đợt này:** workflow an toàn đã được sửa và kiểm chứng ở
cả nhánh pass/fail; dùng `tools/run-android-integration.ps1` trong frontend.
Xem [bản sửa isolation](native-runner-isolation.md). Sự cố mất local data bên
dưới là lịch sử của đợt checkout, không bị xóa khỏi báo cáo.

## Phạm vi

Kiểm thử Android Pixel_6_API_35, emulator5554, Gateway8080 và mã `main.dart`
sau P1. Dùng tài khoản QA CUSTOMER chuyên biệt đã có marker trong Auth/Order/
Customer. APK kiểm thử có package `.e2e`; sự cố cleanup runner được ghi bên
dưới. Không dùng token
OWNER, không đổi quyền hay mật khẩu. Có opt-in `E2E_MAIN_ACCEPTANCE` và fixture
qua file riêng không đưa vào Git. Không chạy seed/reset database.

Backup mới cả5 DB trước ghi đơn, restore kiểm chứng schema/tables/rows:
`.local-runtime/post-p1-checkout/backup-20261225T194719Z`.

Sản phẩm có sẵn được chọn ngoài giỏ QA gốc: `prod_catalog_163`, S/Họa tiết,
399.000đ và `prod_catalog_164`, S/Xám,429.000đ; tồn mỗi biến thể20. Không bật
lại sản phẩm/voucher/Flash Sale QA đã ẩn. Giỏ QA gốc1 dòng,1 địa chỉ,4 đơn;
baseline kinh doanh2 đơn/COD0, QA4 đơn/COD130.000.

## Hai lỗi tái hiện và bản sửa

1. Bấm đặt hàng liên tiếp tạo đúng một đơn nhưng callback lần hai nhận `null`
   từ guard ViewModel và hiện thông báo thất bại chung trên màn xác nhận thành
   công. `CheckoutScreen._processPayment` giờ bỏ qua lần gọi khi đang xử lý;
   giữ nguyên guard ViewModel và idempotency backend.
2. Backend cho hủy PENDING/CONFIRMED khi inventory PENDING/RESERVED, nhưng app
   gom CONFIRMED/PROCESSING thành “Chờ lấy hàng” và chỉ hiện nút hủy cho trạng
   thái chờ xác nhận. API mapper giờ giữ riêng `cancellationAllowed` dựa trên
   hai trường thật; `OrderEntity.canCancel` và màn chi tiết dùng quyền này.
   PROCESSING/SHIPPED/DELIVERED/CANCELLED/ABANDONED không được mở nhầm quyền.
   Backend tiếp tục kiểm tra trạng thái và xử lý race tại thời điểm gửi.

Thay đổi ở frontend: `lib/features/checkout/presentation/views/checkout_screen.dart`,
`lib/core/network/api_models.dart`, `lib/features/orders/domain/entities/order_entity.dart`,
`lib/features/orders/presentation/views/order_detail_screen.dart`.

## Bài kiểm thử

`integration_test/post_p1_checkout_test.dart` dùng app/providers/repositories
thật, không mock HTTP hay giá/tồn. Điều hướng trực tiếp đến màn sản phẩm/giỏ/
chi tiết bằng navigator của app; tương tác thêm hàng, tăng/giảm, chọn dòng,
đổi giao hàng, đặt/hủy bằng Flutter integration_test trên emulator. Mã coupon
sai đi qua ViewModel và API quote thật. Đây không phải kiểm thử mọi tap từ
trang chủ hoặc mọi nhánh hậu mãi/OWNER.

- Home công khai tải catalog thật khi chưa đăng nhập, không nhánh hàng mẫu.
- Khách thêm vào giỏ được chuyển login; đăng nhập đúng QA CUSTOMER.
- Thêm hai biến thể, tăng2 rồi giảm1; dữ liệu giỏ server và frontend khớp.
- Chỉ chọn sản phẩm399.000; giỏ cũ và dòng429.000 chưa chọn không bị mua.
- Tiêu chuẩn phí0; hỏa tốc30.000; mã sai bị từ chối và báo giá phục hồi.
- Subtotal399.000, giảm0, phí30.000, tổng429.000 và fingerprint khớp server.
- Bấm đặt hai lần chỉ tạo một đơn, không thông báo thất bại giả; xác nhận COD.
- Sau CONFIRMED: chỉ dòng mua rời giỏ, stock20→19; COD NOT_COLLECTED.
- Chi tiết/nhật ký và nút hủy đồng bộ; hủy bằng app → CANCELLED/COD VOID,
  stock19→20, không thu tiền, giữ nguyên dòng chưa mua.
- Cleanup chỉ xóa dòng giỏ mới của bài test và hủy đúng đơn mới của QA khi cần;
  so giỏ gốc cảID/quantity/revision, địa chỉ và đơn cũ; giữ đơn/audit mới.

`test/checkout_submission_regression_test.dart`: bấm liên tiếp trong lúc request
chờ không báo lỗi giả,35 tổ hợp status/inventory, màn CONFIRMED có hủy và
PROCESSING không có hủy. Bốn ca hồi quy và **toàn bộ430 Flutter tests đạt**;
analyze và build APK thường đạt. Lần native đầu tái hiện thiếu nút hủy và đã
cleanup qua QA API. Lượt native sau sửa **đạt trong1 phút04 giây**, gồm bấm
đặt hai lần không báo lỗi giả và hủy trên app.

## Đối chiếu cuối và sự cố runner

API độc lập xác nhận đúng một đơn mới ở mỗi lần chạy, giá399.000 + phí30.000
=429.000, CANCELLED/inventory RELEASED/COD VOID, thu0. Cả hai biến thể tồn20
trở lại, giỏ QA gốc khớp cả revision, địa chỉ và mọi đơn cũ giữ nguyên. Hai
đơn mới CANCELLED và sự kiện/ledger/inbox QA được giữ lại làm bằng chứng.

Restore5 DB tham chiếu và so từng dòng cũ trên**69 bảng**: **0 mất,0 thay đổi**.
Các DB tham chiếu đã dọn theo guard tên/OID. Integrity/ledger/closed holds/
payment đều đạt. BUSINESS giữ2 đơn/COD0, digest các đơn kinh doanh không đổi;
QA tăng4→6 đơn, COD130.000 trước đó không tăng. Không thu tiền hay giao hàng.

**Sự cố môi trường kiểm thử:** Flutter runner cài đúng APK `.e2e` nhưng dùng
application ID gốc khi cleanup, làm package app thường bị gỡ. Lượt sau log có
`adb uninstall ... com.ecommerce.app.ecommerce_fe` thất bại vì package đã vắng;
kiểm tra package trước cài lại chỉ còn `.e2e`. Vì vậy phiên/preferences/lịch sử
chỉ lưu trên máy của app thường đã mất; không được mô tả là bảo toàn storage.
Đã thông báo người dùng và cài lại APK thường từ source mới, dọn `.e2e`; backend
không mất dữ liệu. Chưa có backup local preferences để phục hồi. Không dùng lại
runner/property suffix hiện tại cho lần nghiệm thu nữa trước khi sửa nhận dạng
package của Flutter lifecycle hoặc chuyển sang quy trình instrumentation có
application ID/flavor rõ ràng và kiểm tra backup dữ liệu app trước chạy.
Hai wrapper local của lượt này đã khóa ngay đầu để tránh chạy lại nhầm.
APK thường SHA256 `42B509F40E85CC0F6E726EEEB4840BDEA4F65C0CA944B570A1D86162B1630216`,
đã xác minh package gốc/NÉORA; chỉ package thường còn cài, Home khách hiển thị
không lỗi. Bảy backend healthUP. Cần đăng nhập lại trên app thường.

## Bằng chứng

Local Git ignore `.local-runtime/post-p1-checkout`: backup.json/log, fixture.json,
baseline.private.json, first-native.log, native.log, regression.log,
flutter-analyze.log, flutter-tests.log, api-results.json, report-{before,after}.json,
preservation-results.json, current-integrity.log và artifact metadata. Không
chia sẻ file private/defines có credentials, token hoặc dump database.
