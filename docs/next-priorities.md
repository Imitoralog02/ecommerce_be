# Công việc ưu tiên sau rollout đồng bộ hồ sơ

Rà soát source, Git và bằng chứng local của backend `6b2c5b5`, Flutter
`b41e002`, admin `018faca`. Chỉ đọc mã/cấu hình/trạng thái lưu; không chạy lại
test, kiểm thử UI, thay phiên, ghi nghiệp vụ, deploy hay kiểm tra CI mới.
Kết quả test/CI/nghiệm thu dưới đây thuộc các tác vụ trước.

Cập nhật sau rà soát: **mục 1 đã hoàn tất**. Readiness Docker và runtime lịch
đã sửa; task thật trả0, backup mới và Verify khôi phục5DB/Redis vào tài nguyên
tạm đạt, cảnh báo cũ được giải quyết.7scenario readiness và12scenario backup
đạt; dữ liệu/app/phiên giữ nguyên và fixture đã dọn. Xem
[backup tự động](automatic-backup.md). Chi tiết lỗi cũ trong bảng là lịch sử;
ưu tiên tiếp theo hiện là mục2 → 3 → 4.

## Những phần đã hoàn tất

- Backend và app thường đã cập nhật hồ sơ ngày sinh/giới tính; Auth V10 đã áp
  dụng, 7 service khỏe ở đợt nghiệm thu. QA A/B và restart đạt; app thường khôi
  phục cùng tài khoản, giữ 3 ví/xu, giao dịch và dữ liệu local.
- Commit/push hồ sơ và hosted CI backend/Flutter đã đạt: 332 backend tests,
  483 Flutter tests, 9 runner guards, 7 JAR và debug APK.
- Admin dọn mock đã nghiệm thu, xuất bản và có CI thành công; không còn là
  công việc chờ làm. Các nhóm phân quyền/kho/ưu đãi/banner và phiên admin đã có.
- Checkout, giỏ/wishlist, Home public, nâng cấp local và phân tách báo cáo QA
  đã có nghiệm thu trước. Duy trì regression khi sửa tiếp.

## Ưu tiên đề xuất

| Thứ tự | Mức | Việc còn lại | Điều kiện hoàn tất |
| --- | --- | --- | --- |
| 1 | P1 | Khôi phục độ tin cậy của lịch backup tự động | State backup `automatic` ghi lần Run gần nhất thất bại lúc `2026-12-30T03:59:45Z`, alert chưa resolved; log cho thấy Docker Linux engine pipe không truy cập được. Lần thành công của lịch này là `2026-12-29T04:13:20Z`. Xác định điều kiện chạy Task Scheduler/Docker readiness/retry, chạy backup từ đúng ngữ cảnh lịch, restore vào DB/Redis tạm và cleanup; chỉ giải quyết alert sau backup thành công thực sự. Bản backup riêng trước rollout đã thành công lúc `2026-12-30T16:13:41Z`, không tự đồng nghĩa lịch automatic đã phục hồi. |
| 2 | P1 | Thống nhất quản lý generation 7 service hiện tại | Main runtime đang dùng state riêng của profile-rollout; state mặc định cũ dừng và facade PowerShell từng báo argument không hợp lệ. Đưa cách chọn active state và forward tham số vào lệnh chuẩn có guard, test trên fixture, không tạo JVM trùng hoặc nạp release/secret cũ. Ghi rõ kế hoạch rollback có V10; không bỏ kiểm tra migration hash. Autostart Windows là phần tùy chọn riêng. |
| 3 | P1 | Tùy chọn thông báo theo tài khoản và có tác dụng | Ba cờ orders/promotions/stylist chỉ được lưu trong SharedPreferences key chung, chỉ dùng trong Settings; API inbox hiện chưa có preference contract. Chốt cờ nào điều khiển gửi hay hiển thị, lưu theo user ở server, không tự gán dữ liệu local không rõ chủ. Kiểm tra A/B, mở lại, nhiều thiết bị, request cũ và chiến dịch theo lựa chọn. Không tự tắt thông báo nghiệp vụ bắt buộc. |
| 4 | P1 | Phân trang/lọc/sắp xếp catalog từ backend | Public API nhận keyword/category/page/size; Flutter `_loadPages` vẫn tải hết với 100 mục/request. Bổ sung filter/sort server phù hợp và UI tải từng trang, chặn response query cũ; kiểm tra kết quả toàn cục, trùng/thiếu, retry, thay bộ lọc và fixture dữ liệu lớn. Đây là rủi ro mở rộng, chưa phải lỗi tải production đã đo. |
| 5 | P2 | Native E2E có thể tái lập trong CI riêng | Fixture integration_test đã có nhưng workflow chỉ chạy unit/widget/guards/build. Đóng gói orchestrator ngoài thư mục runtime ignored, job manual/nightly có backend/emulator QA, kiểm tra package/key/owner, đổi tài khoản/restart/checkout/local upgrade và dọn khi fail. Không dùng app/database chính. |
| 6 | P2, trước khách thật | Staging HTTPS và Android release thực tế | Hiện Flutter chỉ có dev.json và example staging/production; cần URL/hạ tầng, dữ liệu/secret riêng và upload keystore thật. Triển khai/smoke môi trường staging, diễn tập migration/rollback và thiết bị riêng; không dùng key khác nâng cấp app dev đang giữ dữ liệu. |
| 7 | P2, trước khách thật | Backup ngoài máy và cảnh báo đến người thật | Cấu hình automatic hiện offsite.enabled=false, email.enabled=false. Chuẩn bị kho và người nhận, bật giao nhận thật, tải bản sao từ kho đó restore vào DB tạm; kiểm tra lỗi giao/khôi phục. SMTP cảnh báo vận hành tách biệt với OTP người dùng đang hoãn. |
| 8 | P2 | Giám sát vận hành và cảnh báo | Theo dõi service/dependency down, 5xx/latency, outbox/queue lag, hold/đơn treo và tuổi backup. Diễn tập bằng fixture và kênh nhận thật. Dev supervisor không thay thế mô hình vận hành production. |
| 9 | P2 | Vòng đời tài khoản | Bổ sung đổi mật khẩu khi đang login, quy tắc thu hồi phiên, yêu cầu xóa/ẩn danh và chính sách giữ chứng từ/audit. Password reset đã có; email verification/OTP SMTP tiếp tục hoãn. |
| 10 | P2 | Thiết bị thật, accessibility và UX release | Kiểm tra camera/gallery, từ chối quyền, mạng yếu, kill/reopen, font lớn, keyboard/back/deep link; Việt/Anh đầy đủ và admin trên màn nhỏ. Chạy release trên thiết bị riêng; iOS khi xác định phạm vi phát hành. |
| 11 | P3 | Tài liệu/API contract và quy trình nghiệp vụ | Sửa các checklist/test counts cũ trong roadmap/API coverage, chuẩn hóa DTO/OpenAPI/contract test; chốt địa chỉ, COD/refund/restock/đổi size. Đã có luồng thủ công, cần quy tắc trước khi tự động hóa thêm. |
| 12 | Theo phạm vi sản phẩm | Ví/xu thật và tích hợp ngoài | Ví hiện lưu local theo tài khoản, chưa có server ledger/đối soát. Nếu dùng như số dư thật phải thiết kế ledger và migration giữ lịch sử. Thanh toán online, hãng vận chuyển, FCM/APNs, loyalty tự động, CMS/AI tìm ảnh là nhóm mở rộng cần chốt riêng; COD/inbox hiện tại đã có. |

Không có bằng chứng mới trong lượt rà soát này để kết luận toàn bộ hệ thống đã
sẵn sàng production. Các mức ưu tiên là đánh giá từ hiện trạng, không phải lỗi
mới đã được tái hiện toàn bộ. Giữ nguyên dữ liệu/ví/xu/phiên; mọi kiểm thử tiếp
theo dùng QA cô lập. Mục1 đã nghiệm thu; ưu tiên tiếp mục2 → 3 → 4.

## Nguồn đối chiếu

- Backend `PROJECT_CONTEXT.md`, receipts ignored của profile-rollout và
  automatic backup (chỉ đọc cờ/trạng thái/log lỗi, không công bố credential).
- `scripts/dev-services.ps1`, `scripts/dev-services/manager.mjs`,
  `docs/dev-service-manager.md`, `docs/backup-offsite.md`.
- `CatalogController.java`, `NotificationController.java`, `CampaignController.java`,
  `AuthController.java` và migrations hiện có.
- Flutter `remote_repositories.dart`, `shared_preferences_settings_repository.dart`,
  `settings_viewmodel.dart`, `main.dart`, `.github/workflows/flutter-ci.yml`,
  `docs/mock-data-audit.md`, `docs/ci.md` và cấu hình môi trường.
- Admin Git/handoff, `docs/admin-browser-acceptance.md`,
  `docs/admin-real-data-audit.md`, `docs/demo-parity.md`.
