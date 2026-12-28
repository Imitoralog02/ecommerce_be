# Công việc tiếp theo sau nghiệm thu bốn nhóm admin

**Cập nhật bảo mật backend:** đã bổ sung kiểm tra secret bắt buộc trước DB cho
production/staging, CORS allowlist, rate limit Redis tại Gateway/Auth và giới hạn
body/header, gồm chunked/multipart. Có template và runner bảo mật không cho
skip test. Đã cập nhật7 service dev, nghiệm thu8 bước Auth/catalog trên emulator
và giữ nguyên dữ liệu/phiên; xem [rollout](dev-backend-rollout.md).
Phần còn lại của R02 là cấp secret/
origin/IP proxy thật, triển khai mạng riêng/TLS và smoke trên staging. Xem
[cấu hình và kiểm chứng](production-security.md).

**Cập nhật môi trường/release:** R01 đã hoàn tất cấu hình client Android/admin,
flavor/API theo môi trường và khóa ký release riêng, không fallback debug.
435 Flutter tests,138 admin tests và13 kiểm tra Gradle đạt; build release ký
bằng khóa tạm đã xác minh, không cài/phân phối, khóa/APK thử đã xóa. Chưa có URL
HTTPS/keystore thật theo lựa chọn của người dùng; còn triển khai staging,
smoke thiết bị và iOS nếu phát hành. Xem [thiết lập](environments-and-android-signing.md).

**Cập nhật phiên admin:** R06 đã hoàn tất refresh/reauth giữ form và logout
thu hồi refresh server.131 React tests và37 Auth tests không skip đạt; xem
[hợp đồng phiên](admin-session-lifecycle.md) và giới hạn access JWT theo TTL.
Checkout native sau P1 và runner isolation cũng đã xử lý, chi tiết ở
[checkout](post-p1-checkout.md) và [runner](native-runner-isolation.md).

**Cập nhật sau triển khai P1:** A01–A05 đã sửa và áp dụng local. Auth36,
Order65, Customer62 tests đạt, không skip; Flutter426 và Admin105 tests đạt,
analyze/lint/build sạch. Home dùng catalog công khai không chờ phiên; lịch sử
lưu snapshot thật trên thiết bị; báo cáo mặc định BUSINESS loại hai tài khoản
QA chuyên biệt, giữ chứng từ/audit. Chi tiết hợp đồng, kiểm chứng, backup và
giới hạn ở [báo cáo P1](p1-fixes.md). Bảng P1 bên dưới giữ phát hiện tại thời
điểm audit; công việc tiếp theo là P2, không phải sửa lại A01–A05.

Rà soát mã ngày25/12/2026 UTC trên ba checkout:
backend `D:/app/srcvscode/ecommerce_be`, app Flutter
`D:/app/admin/AndroidStudioProject/ecommerce_fe`, admin React
`D:/app/srcvscode/ecommerce_admin`.

Đây là rà soát tĩnh kết hợp bằng chứng nghiệm thu trước, không phải lần chạy
toàn bộ test/load test hoặc tái hiện lỗi trên dữ liệu chính. Không sửa mã ứng
dụng, khởi động lại dịch vụ hay ghi nghiệp vụ trong lượt này. Những rủi ro khi
lỗi hạ tầng dưới đây cần được tái hiện bằng database/fixture riêng trước sửa.

Checkout/giỏ/yêu thích, đánh giá/đổi trả/ticket, COD và bốn nhóm admin đã có API
và bằng chứng nghiệm thu trong phạm vi ghi ở `admin-acceptance.md`. Không đưa
chúng trở lại danh sách “chưa có API”. Hạng/điểm thủ công ở admin cũng đã có;
không đồng nghĩa đã có ví xu/tự tích/đổi điểm cho khách hàng.

## P1 — sửa sớm các lỗi và rủi ro nhất quán

| ID | Công việc | Bằng chứng và tác động | Điều kiện nghiệm thu |
| --- | --- | --- | --- |
| A01 | Vô hiệu toàn bộ phiên cũ sau đặt lại mật khẩu | `PasswordResetService.java:97` chỉ revoke refresh; `UserAccountRepository.java:61` đổi hash/thời điểm, không tăng `security_version`, trong khi `AccountPolicyService.java:20` dùng version để thu hồi access. Access token còn hạn có thể tiếp tục hợp lệ sau reset. Phát hiện qua mã, chưa thử reset trên main. | Reset thành công trong transaction đổi mật khẩu + tăng phiên + revoke refresh. Access/refresh cũ bị401 ở Auth và downstream; đăng nhập mới được. Test DB riêng cả rollback/concurrency. |
| A02 | Giao dịch nguyên tử cho đăng ký | `AuthService.java:31` insert user rồi cấp access/refresh, không có outer transaction; repository JDBC cũng không bao transaction toàn luồng. Nếu tạo phiên thất bại sau insert, tài khoản có thể đã tồn tại dù HTTP thất bại. Đây là nhánh lỗi hạ tầng còn cần test, khác lỗi frontend sau đăng ký đã sửa. | Chọn hợp đồng rõ: account+session commit cùng nhau, hoặc registration chỉ tạo account và login riêng. Lỗi chèn session không để lại trạng thái mập mờ; retry/email trùng thông báo đúng. |
| A03 | Home API dùng dữ liệu thật/cache thật và không chờ refresh phiên | App `home_viewmodel.dart:68,88,108` khởi tạo/catch bằng mock catalog; sau tải sản phẩm còn await restoreSession trước cập nhật state. Có nhãn “sản phẩm mẫu”, nhưng dữ liệu có thể lệch catalog thật và nhánh refresh chậm có thể trì hoãn cập nhật trang khách. | Khách chưa login thấy catalog thật ngay khi có; refresh chậm/lỗi không chặn public data. Lỗi API hiển thị retry hoặc cache thật có thời điểm; demo tách cấu hình. Giá/tồn chỉ từ backend khi mua. |
| A04 | Sửa khôi phục lịch sử đã xem | `main.dart` truyền mock catalog vào `MockRecentlyViewedRepository`; repository `:7` seed4 món và `:10–14` chỉ khôi phục ID có trong catalog mẫu. Sản phẩm admin tạo mới ngoài tập này sẽ bị loại khi mở lại. | Thiết bị mới không có lịch sử tự sinh; xem sản phẩm mới rồi đóng/mở vẫn còn đúng ID. Quy định lưu theo thiết bị/tài khoản, giới hạn số mục, xử lý sản phẩm đã ẩn/xóa, không seed lại sau clear. Local vẫn chấp nhận được cho MVP. |
| A05 | Tách QA khỏi báo cáo kinh doanh | Các đơn/biên nhận/hoàn tiền QA được giữ đúng yêu cầu audit. `WorkspaceReportsController.java:33–62` tổng hợp theo trạng thái/ngày, chưa có marker/filter test; báo cáo có thể chứa tiền/số đơn thử. Ẩn sản phẩm không loại lịch sử khỏi báo cáo. | Có phân loại test rõ ràng và filter thống nhất qua Order/COD/refund/CRM/product-sales/export; mặc định kinh doanh loại test, audit vẫn truy xuất được. Đánh dấu đúng allowlist QA sau backup; không xóa hay sửa số tiền/lịch sử cũ, không dùng regex tên làm quy tắc lâu dài. |

## P2 — hoàn thành trước phát hành/vận hành thực tế

| ID | Công việc | Hiện trạng | Điều kiện nghiệm thu |
| --- | --- | --- | --- |
| R01 | Triển khai và nghiệm thu staging/release thực tế | Đã tách dev/staging/production, API/ảnh đồng bộ, chặn cấu hình nondev sai, ký release riêng; build release thử và QA chuyển chế độ đã đạt. Người dùng chưa có endpoint HTTPS/upload key thật. | Cung cấp URL/keystore thật theo template, deploy backend/reverse proxy, tăng build number và build AAB/APK phát hành; smoke trên thiết bị riêng. iOS schemes/signing/ATS và kiểm thử Mac/iPhone nếu phát hành iOS. |
| R02 | Triển khai cấu hình bảo mật production | Đã có guard secret bắt buộc, CORS chính xác, Redis rate limit login/register, giới hạn fixed/chunked/multipart và kiểm chứng HTTP429/413. Dev fallback không được sử dụng trong strict profile. Chưa có hạ tầng/secret production thực tế; Compose hiện tại vẫn là dev. | Cấp secret, origins và trusted proxy đúng mạng thực tế; chỉ công khai Gateway/reverse proxy, cô lập DB/Redis/Kafka, thiết lập TLS/ACL và smoke staging. Chạy runner bảo mật cùng CI và nghiệm thu hành vi frontend429/413 trên môi trường đã triển khai. |
| R03 | Email khôi phục dùng địa chỉ thật | Dev SMTP là Mailpit; đăng ký mới kiểm tra cú pháp/trùng email, chưa có xác minh sở hữu email trong mã được rà. | SMTP giao thư thật, sender/domain/TLS và cấu hình tách môi trường; thử phát thư/thư lỗi/expired code/không lộ tài khoản. Quyết định thêm verify-email và resend có giới hạn; email giả không được hứa khôi phục ngoài Mailpit dev. |
| R04 | Vận hành staging/production, backup và cảnh báo | Bộ quản lý7 JVM dev đã có start/stop/status/restart/rollback, log xoay, readiness và tự phục hồi có giới hạn; xem [hướng dẫn](dev-service-manager.md). Backup/restore kiểm chứng đã có. | Còn scheduler/retention/backup ra nơi khác, restore drill định kỳ và cảnh báo service down, đơn pending, tồn/hold lệch, outbox/Kafka backlog, gửi mail lỗi. Staging/production cần supervisor/deployment riêng; admin dùng static build/reverse proxy. Dev manager chưa đăng ký tự chạy khi Windows reboot. |
| R05 | CI thiết bị/E2E và nhánh lỗi | Đã thêm workflow riêng cho backend/admin: Node24/Java21, Checkstyle/ESLint/TS,307 Java tests với PG/Redis tạm,138 React tests và build7 JAR/staging/production; không skip/fail. Workflow đã push, cả Backend CI và Admin CI hosted trên GitHub đều success; logs thật xác nhận counts. Xem [CI](ci.md). | Còn smoke checkout/API với Kafka thật có fixture an toàn, native/release/iOS và thiết bị thật: camera/gallery/quyền từ chối, app bị kill, mạng yếu/mất/kết nối lại, đổi tài khoản, checkout retry, phông lớn/reader. Không dùng main làm fixture. Required checks/branch protection và staging device smoke cần nghiệm thu trên GitHub/môi trường triển khai. |
| R06 | Vòng đời phiên admin | Admin chỉ dùng access token sessionStorage; hết JWT mặc định30 phút nhận401 và quay login; chưa có refresh flow. Logout tại `AdminPage.tsx:13` chỉ clear local; login nhận refresh từ Auth nhưng không quản lý trong DTO/flow. | Chọn chủ đích phiên: cảnh báo hết hạn/khôi phục form hoặc refresh an toàn; logout thu hồi phiên server theo hợp đồng đã chọn. Giữ receipt không chứa PII, tránh mất/double-submit khi hết phiên, role revoke vẫn có hiệu lực ngay. Không giải quyết bằng kéo dài TTL tùy tiện. |

## P3 — hoàn thiện UX và khả năng mở rộng

| ID | Công việc | Phạm vi cần làm |
| --- | --- | --- |
| U01 | Hồ sơ và lựa chọn thông báo có tác dụng thật | Tên/phone đã API. Birthday/gender còn local và bị load rỗng khi remoteProfile; các cờ notifyOrders/Promotions/Stylist chỉ đọc/ghi trong Settings, chưa áp vào inbox/dispatch. Chốt trường nào lưu server, trường nào ẩn; đồng bộ theo user. Đây không phải yêu cầu bắt buộc thêm FCM. |
| U02 | Quyền riêng tư và quản lý tài khoản | Đổi mật khẩu khi đang đăng nhập, yêu cầu xóa tài khoản và chính sách lưu/ẩn danh dữ liệu chưa có luồng hoàn chỉnh. Phân biệt xóa dữ liệu cá nhân với các chứng từ/audit phải giữ; sinh trắc học/2FA hiện bị khóa ở chế độ thật, chưa phải tích hợp thật. |
| U03 | Hạng/điểm khách hàng thống nhất với admin | Admin có hạng/điểm thủ công với audit/receipt. App remote dùng voucher thật, chưa có màn/API đọc hạng/điểm của chính mình. Nếu mở tính năng, thêm read model khách và quy tắc rõ, không ghép số demo thành số dư thật. Tự tích/đổi điểm là dự án nghiệp vụ riêng. |
| U04 | Phân trang và lọc catalog phía server | RemoteProductRepository `_loadPages` đọc hết trang, giá/màu/size/sort còn xử lý client. Với33 sản phẩm chưa là sự cố tải được đo; cần cursor/page/infinite scroll và API filters/sort trước khi catalog lớn. Test kết quả toàn cục, hủy request cũ và tải trang có biến động. |
| U05 | Bỏ nội dung hardcode còn gây hiểu nhầm | Profile vẫn “Outfit đã lưu:4 bản phối”; hình ảnh/search trending/lookbook/stylist một phần local. Nối dữ liệu thật hoặc ghi rõ/tắt theo release scope. Hoàn thiện ARB Việt/Anh, empty/error/retry, accessibility, keyboard/back/deep links và responsive admin trên thiết bị nhỏ. |
| U06 | Chuẩn hóa nghiệp vụ vận hành thủ công | Địa chỉ tỉnh/quận hiện nhập tự do; báo cáo khu vực chưa chuẩn mã địa phương. Đổi trả/đổi size chưa tự giữ hàng/tạo đơn đổi/restock; xác định kiểm hàng, phần hoàn, hàng hỏng/bán lại và đối soát COD trước tự động hóa. Luồng thủ công hiện có vẫn sử dụng được. |
| U07 | Đồng bộ tài liệu/hợp đồng | FRONTEND_ROADMAP/API_STATUS còn đếm test/checklist cũ; admin api-coverage còn nói chờ OWNER login dù4 nhóm đã đạt. Lấy PROJECT_CONTEXT và admin-acceptance làm mốc, cập nhật checklist; cân nhắc OpenAPI/schema/DTO sinh tự động và contract tests để giảm lệch camelCase/snake_case. Giữ các kịch bản QA tái lập được ngoài thư mục runtime ignored. |

## P4 — chỉ mở rộng khi có quyết định nghiệp vụ

- Thanh toán online/webhook/đối soát, kết nối hãng vận chuyển và push FCM/APNs:
  người dùng hiện đã chọn COD, giao vận thủ công, inbox trong app. Không coi đây
  là lỗi hoặc điều kiện bắt buộc để hoàn thiện phạm vi đang dùng.
- Loyalty tự tích/đổi điểm, ví thưởng/điểm danh; lookbook/outfit CMS; tìm kiếm
  ảnh/AI stylist/chat realtime; telemetry/funnel, giá vốn/lợi nhuận/ngân hàng.
  Mỗi nhóm cần nguồn dữ liệu, hợp đồng, phân quyền, privacy và tiêu chí riêng.

## Thứ tự triển khai đề xuất

Ba bước P1 đầu đã hoàn tất; tiếp tục từ bước4.

1. Auth A01+A02, kèm test lỗi trên DB riêng.
2. Home A03 và lịch sử A04, kiểm thử guest/refresh chậm/restart với sản phẩm mới.
3. Phân loại dữ liệu QA A05; giữ nguyên mọi bằng chứng nghiệp vụ/audit.
4. R01–R05 để có bản staging/release vận hành được; R06 tránh mất thao tác admin.
5. U01–U07 theo nhu cầu sử dụng; chỉ bắt đầu P4 khi được yêu cầu riêng.

Các kết quả34 backend/101 React và native API35 trước đó là bằng chứng lịch sử
của đợt nghiệm thu, không phải lần chạy mới trong audit này. Chưa có tải thực tế
hoặc kiểm chứng thiết bị thật/iOS để kết luận hệ thống đã sẵn sàng production.
