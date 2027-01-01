# Backend và admin CI

Backend và admin là hai Git repository riêng. Mỗi repo có workflow
`.github/workflows/ci.yml`, chạy khi push, pull request hoặc workflow_dispatch.
Không có bước deploy, cập nhật service dev hay dùng secret của cửa hàng.
Các file cần được commit/push lên đúng repository để GitHub chạy workflow.

## Backend

Workflow dùng Ubuntu24.04, Java21 và Node24. Các action chính thức ghim commit
SHA, GITHUB_TOKEN chỉ có contents:read, checkout không giữ credential. Các lượt
cũ cùng branch/PR được hủy khi có cập nhật mới. Báo cáo và JAR lưu artifact7 ngày.
Tham khảo [Gradle trên GitHub Actions](https://docs.gradle.org/current/userguide/github-actions.html).

Chạy cùng pipeline trên máy local:

```powershell
node --test scripts/ci/core.test.mjs scripts/dev-services/core.test.mjs
node scripts/ci/backend.mjs
```

Runner tự tạo PostgreSQL17/Redis7.4 riêng với tmpfs và cổng loopback ngẫu nhiên.
Không dùng Compose dev, không đọc `.env`, không dùng PostgreSQL5433/Redis6379
hiện tại. Password sinh riêng từng lượt, role `neora_ci_test` có CREATEDB nhưng
không SUPERUSER. Database điều khiển `neora_ci_control` có run marker; mỗi suite
tạo DB UUID, áp Flyway và tự dọn. Fixture CI kiểm tra URL/role/run marker trước
khi CREATE DATABASE. Input môi trường service/secret và Java options từ terminal
được loại khỏi process test, tránh mang cấu hình dev/production vào CI.
Các giá trị fallback datasource/Redis của Spring cũng trỏ vào CI; API nội bộ,
mail và Kafka mặc định bị chuyển sang cổng loopback đóng. Test cần HTTP phải
khai báo mock/server riêng. Sau suite, database điều khiển chỉ được còn marker,
không được dùng làm database ứng dụng chung.

Lệnh Gradle opt-in `-Pci=true` chạy `clean check bootJar`. Checkstyle kiểm tra
những cấu trúc dễ gây lỗi trên main/test/test fixtures; không ép định dạng lại
toàn dự án. Test skip/zero test làm build thất bại; sau Gradle, runner kiểm tra
lại JUnit, đủ mọi suite PostgreSQL/Redis có điều kiện và đủ9 boot JAR.
Không tái sử dụng kết quả test cached của lượt trước.

Biên dịch Java luôn bật `-Xlint:deprecation` và `-Xlint:unchecked`; CI thêm
`-Werror` để cảnh báo deprecated/unchecked không quay lại mà bị bỏ qua.
Runner dùng `--warning-mode=fail` để cảnh báo
deprecated của Gradle cũng làm build thất bại. Listener kiểm thử dùng
`addTestListener(TestListener)` và vẫn chặn test bị skip hoặc suite không chạy
test nào.

Toàn bộ output ở `.ci-build/`, kể cả cache project và báo cáo; không ghi đè
`*/build/classes`/`build/libs` mà các JVM bootRun đang dùng. Chạy local không
restart/deploy9 service. Các suite Kafka hiện dùng mock/client HTTP riêng theo
thiết kế sẵn; pipeline này không phải checkout E2E hoặc kiểm thử broker Kafka thật.

Container chỉ bị xóa khi ID/name/label run+repository khớp. `finally` cleanup
dùng `docker rm -v` trên đúng container; workflow có bước cleanup always. Không
Docker prune hoặc drop DB trên PostgreSQL dev. Nếu local bị ngắt cứng:

```powershell
node scripts/ci/backend.mjs cleanup
```

Cleanup từ chối khi runner vẫn hoạt động hoặc identity đã đổi. GitHub-hosted
runner là môi trường tạm; không chuyển job sang self-hosted máy có dữ liệu thật
nếu chưa thiết lập giới hạn riêng. Cần Docker và JDK21 khi chạy local.

## Admin

Workflow riêng tại checkout ecommerce_admin chạy:

```powershell
npm ci --no-audit --no-fund
node tools/ci.mjs
```

Runner thực hiện ESLint, TypeScript cho app/test/config CI, Vitest, kiểm tra JSON
report đủ assertion và không skip/todo/fail, rồi build staging/production. Có
JUnit và static build artifact. CI-only Vite/Vitest config tắt envDir, không đọc
`.env.local`, dùng `/api/v1`; fetch được mock theo setup test hiện có, không gọi
Gateway hoặc login tài khoản thật. AllowOnly và passWithNoTests đều false.

Giữ nguyên package.json/lock, Vite dev config và mã phiên hiện tại. Khi Vite đang
chạy, tránh npm ci ngay trên checkout đó vì npm ci thay node_modules; dùng một
checkout/bản sao sạch riêng. Lượt nghiệm thu local đã chạy cả install và pipeline
trên bản sao không có dotenv, giữ nguyên node_modules/Vite của checkout thật.

## Bằng chứng và giới hạn

Nghiệm thu local:10 Node helper tests backend,307 Java tests/67 suites không skip/
fail, Checkstyle sạch và7 JAR; admin npm ci cài218 package theo lock,138 Vitest
tests/17 files,3 Node report-guard tests, ESLint/TS và2 build đạt. Hai workflow
qua actionlint1.7.12 (binary chính thức đã kiểm tra SHA256). Thiếu hạ tầng CI bị
từ chối trước test. Kết quả hosted đầu tiên đã được xác nhận thành công trên Ubuntu (xem bên dưới).

Các output build còn cảnh báo đã có về Gradle deprecation và chunk admin hơn
500kB; không đổi cấu trúc ứng dụng để che cảnh báo. Test report/summary local nằm
trong `.ci-build` và `.local-runtime/ci-acceptance` (ignored); không upload dotenv,
dump dữ liệu/phiên hoặc log runtime của cửa hàng làm CI artifact.

Nếu cần chặn merge khi CI lỗi, owner repo có thể đặt các job làm required checks
trong ruleset/branch protection sau run đầu. Workflow tự chạy kiểm tra; không tự
thay cài đặt quyền GitHub. Staging HTTPS/device smoke và deploy vẫn là công việc
riêng theo roadmap.

## GitHub Actions đã nghiệm thu

Đã commit/push CI lên main của cả hai repo. Lượt hosted đầu tiên đều success:

| Repository | Commit CI | Run | Kết quả |
| --- | --- | --- | --- |
| Backend | `674d00d` | [Backend CI](https://github.com/Imitoralog02/ecommerce_be/actions/runs/52295758870) |307 tests/67 suites,0skip/fail, Checkstyle,7 JAR, cleanup và upload đạt |
| Admin | `5c50ac8` | [Admin CI](https://github.com/Imitoralog02/ecommerce_admin/actions/runs/52295759543) |138 tests/17 files, ESLint/TS, staging+production và upload đạt |

Đã kiểm tra job logs thật, không chỉ trạng thái local. Không phát hiện lỗi cần
sửa sau push. Các run mới của commit tiếp theo tự xuất hiện trong tab Actions;
link trên ghi nhận lượt nghiệm thu đầu tiên, không thay cho trạng thái branch
hiện tại. Công việc commit/push không chạy lại hoặc cập nhật service dev.
