# Nghiệm thu bổ sung quản trị

Cập nhật 25/12/2026 UTC. Backend chính 8080–8086, admin 5173 dùng API thật.
**Đã hoàn tất cả bốn nhóm trên main**, gồm chuỗi cấp/đổi/thu hồi quyền nhân viên.

| Nhóm | Bằng chứng trên main |
| --- | --- |
| Chuyển kho | OWNER tạo kho QA, chuyển 2 đơn vị của duy nhất SKU `QA-d620443f367f`: mặc định 9→7, kho QA 0→2; chuyển trả 7→9 và 2→0. Tổng tồn giữ nguyên 9, held=0. Kho QA trống đã ngừng hoạt động; giữ nhật ký. |
| Voucher | OWNER bật đúng mã `QA-D620443F367F`, tài khoản QA checkout một sản phẩm 100.000, giảm tối đa 1.000, tổng 99.000. Retry cùng key chỉ có một đơn; hủy đơn → COD VOID, tồn 9, giỏ cũ giữ nguyên; total_uses trở lại 0. Mã đã tắt lại. |
| Flash Sale | OWNER bật chiến dịch QA một suất, giá 90.000; khách QA đặt đúng giá. Khi hết suất, API sản phẩm trở về giá thường 100.000. Hủy đơn trả đủ suất và tồn; COD VOID, giỏ cũ giữ nguyên. Chiến dịch và sản phẩm QA đã tắt/ẩn lại. |
| Banner/cấu hình | OWNER tạo banner QA nháp, bật → API storefront ẩn danh trả đúng HOME/thứ tự 9999, tắt → không còn công khai. Ngưỡng kho 5→6→5 đồng bộ qua API công khai; thương hiệu và liên hệ không đổi. |
| Quyền nhân viên | Người dùng thao tác OWNER; Gateway kiểm chứng CUSTOMER→SUPPORT→CATALOG→OPERATIONS→CUSTOMER. Phạm vi được phép/bị chặn đúng; token ADMIN cũ còn hạn bị401 ngay sau đổi/thu hồi; refresh token CATALOG/OPERATIONS cũ bị401. Sau thu hồi, đăng nhập CUSTOMER đọc /me và config công khai200, cả7 route admin đại diện403. Audit đủ4 bước; QA account còn nguyên, OWNER và tài khoản khác không đổi. |

Bộ kiểm thử đã đạt ở phần trước của cùng đợt nghiệm thu: **34 backend tests, không lỗi/bỏ qua** (31 dùng
PostgreSQL thật trên DB tạm, 3 PromotionService unit tests), **101 React tests**,
TypeScript/lint/build đạt. Ba ca backend mới bổ sung kiểm tra vòng đời quyền qua
HTTP, banner công khai/lịch/tắt và lưu/khôi phục cấu hình công khai. Chưa phát
hiện lỗi nghiệp vụ cần thay JAR hay migration qua các ca đã hoàn tất.

Vite đã dừng trước nghiệm thu, gây thông báo không kết nối trên tab cũ; đã khởi
động lại đúng 5173. Người dùng tự đăng nhập OWNER. Không đọc/trích token OWNER,
không reset mật khẩu, không dùng API nội bộ để giả danh OWNER.

Backup mới cả năm DB được restore và đối chiếu trước ghi QA:
`.local-runtime/admin-acceptance/backup-20261225T175113Z`.
Bằng chứng cục bộ, Git ignore: `backend-tests.log`, `admin-tests.log`,
`admin-lint.log`, `admin-build.log`, `purchase-{voucher,sale}-results.json`,
`banner-results.json`, `storefront-final.json`, `staff-results.json`.
Không chia sẻ `*.private.json`, fixture khách QA hoặc dump database.

Đối chiếu sau nghiệm thu: restore lại năm DB tham chiếu mới, so sánh toàn bộ
bản ghi cũ trên **66 bảng**: không mất dòng cũ; chỉ timestamp `updated_at` của
sản phẩm QA thay đổi, đã restore riêng Catalog để chứng minh đúng cột này.
Dữ liệu nghiệp vụ có sẵn khác giữ nguyên. Các DB tham chiếu đã dọn bằng guard
tên/OID. Kiểm tra toàn vẹn DB, ledger, giữ hàng và payment đều đạt. Bằng chứng:
`preservation-results.json`, `qa-proof.json`, `current-integrity.log`. Kết quả
66 bảng được lập trước thao tác quyền. Sau chuỗi quyền, đã restore thêm Auth
để đối chiếu: chỉ hai cột security_version(+4)/updated_at của đúng tài khoản QA
thay đổi; toàn bộ3 tài khoản khác, gồm OWNER, khớp nguyên bản. Audit đúng
STAFF_GRANT_SUPPORT → STAFF_UPDATE_CATALOG → STAFF_UPDATE_OPERATIONS → STAFF_REVOKE,
đều do OWNER đang hoạt động thực hiện. DB tham chiếu đã dọn theo tên/OID.

Hai đơn QA mới được giữ ở CANCELLED để đối chiếu; không thu tiền/chuyển tiền,
giao hàng thật, gửi thông báo khách thật hay thay tồn sản phẩm kinh doanh khác.
Không nghiệm thu lại Android/iOS trong lượt này; đối chiếu giá và storefront
dùng chính các endpoint app đang kết nối. Nghiệm thu native trước đây là bằng
chứng lịch sử, không tính là lần chạy mới.

Lượt tiếp tục quyền nhân viên có **44 request HTTP được ghi chi tiết** cho ba
bước đổi/thu hồi, ngoài kiểm chứng SUPPORT trước đó. Bằng chứng mới:
`staff-results.json`, `staff-watch.log`, `staff-preservation-results.json`.
Không chạy lại các suite34 backend/101 React vì không sửa mã ứng dụng.
Không còn bước chờ cho bốn nhóm này; chưa bao gồm nghiệm thu lại native hoặc
tất cả tính năng/nghiệp vụ ngoài phạm vi yêu cầu.
