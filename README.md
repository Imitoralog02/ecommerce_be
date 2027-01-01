# NÉORA Ecommerce Backend

Hướng dẫn chạy backend trên **Windows + PowerShell**. Các service Spring Boot
chạy trên máy bằng bộ quản lý dev hoặc Gradle; Docker Compose chạy PostgreSQL, Redis, Kafka và Mailpit.
Flutter gọi API qua **`http://localhost:8080/api/v1`**.

Các API quản trị và giới hạn mới được mô tả trong [docs/admin-platform-api.md](docs/admin-platform-api.md).
Nhân viên dùng OWNER/OPERATIONS/CATALOG/SUPPORT; khóa/đổi quyền thu hồi phiên.
Thông báo chiến dịch hiện chỉ vào hộp thư app, chưa tích hợp FCM/APNs.

Cấu hình production/staging bắt buộc secret riêng, CORS allowlist, rate limit
login/register dùng Redis và giới hạn body/header. Xem [hướng dẫn bảo mật và
triển khai](docs/production-security.md), template [.env.production.example](.env.production.example).
Các hướng dẫn localhost bên dưới dành cho dev; Java -jar không tự nạp dotenv.
Bộ 7 service trước khi tách đã được nghiệm thu Auth/catalog trên emulator;
[báo cáo rollout và bảo toàn dữ liệu](docs/dev-backend-rollout.md) ghi nhận JAR,
backup và kết quả lượt cập nhật. Build mới không tự restart process hiện tại.
Bộ quản lý [9 service dev](docs/dev-service-manager.md) cung cấp start/stop/status,
restart/rollback, log và tự phục hồi JVM; tự đọc và giữ cấu hình dotenv riêng.
Danh sách service/cổng/database được quản lý trong [config/services.json](config/services.json).
Inventory và Payment có database riêng; COD được giữ lại. Luồng SePay sandbox/Production,
cấu hình IPN và chuyển dữ liệu cũ xem [hướng dẫn Inventory/Payment](docs/inventory-payment.md).

## 1. Yêu cầu

- **JDK 21**, biến `JAVA_HOME` trỏ đến thư mục JDK, không trỏ vào thư mục `bin`.
- **Docker Desktop** đang chạy, dùng Linux containers và có lệnh `docker compose`.
- **PowerShell 7.2+** và **Node 20+** cho bộ quản lý service trong `scripts/`.
- Kết nối Internet cho lần đầu tải Gradle, thư viện Java và Docker images.

Không cần cài Gradle riêng: dự án có `gradlew.bat`. pgAdmin là công cụ xem database
tùy chọn; không cần khởi động thêm PostgreSQL cài trực tiếp trên Windows.

Mọi lệnh dưới đây chạy tại thư mục gốc dự án:

```powershell
Set-Location D:\app\srcvscode\ecommerce_be
java -version
& "$env:JAVA_HOME\bin\java.exe" -version
docker compose version
```

Hai lệnh Java phải hiển thị JDK 21. Nếu vừa sửa `JAVA_HOME` hoặc `PATH`, mở lại
terminal của VS Code trước khi tiếp tục.

## 2. Chuẩn bị cấu hình `.env`

Chỉ tạo `.env` khi chưa có để giữ cấu hình và mật khẩu đang sử dụng:

```powershell
if (-not (Test-Path -LiteralPath .env)) {
    Copy-Item .env.example .env
}
```

Mở `.env` và thay các giá trị `replace-with-...`:

| Biến | Cách cấu hình |
| --- | --- |
| `POSTGRES_PASSWORD` | Mật khẩu PostgreSQL; với volume đã có dữ liệu, dùng đúng mật khẩu lúc tạo volume. |
| `JWT_SECRET` | Chuỗi bí mật ít nhất 32 ký tự, dùng thống nhất giữa các service. |
| `INTERNAL_API_KEY` | Chuỗi bí mật riêng ít nhất 32 ký tự, dùng thống nhất cho API nội bộ. |

Giữ các URL/cổng mặc định trong [.env.example](.env.example) khi chạy theo hướng
dẫn này. Viết mỗi biến theo dạng `TEN_BIEN=gia_tri`, không thêm dấu nháy bao quanh
giá trị. `.env` được Git bỏ qua; không commit mật khẩu.

Gradle tự nạp `.env` cho `bootRun`; các script migrate/test cũng đọc cấu hình này.
Biến môi trường đã có trong terminal có thể được ưu tiên hơn `.env`. Sau khi sửa
cấu hình, khởi động lại các service để chúng nhận giá trị mới.

## 3. Chạy hạ tầng

```powershell
docker compose up -d --wait
docker compose ps
```

Chờ bốn container đều `healthy` trước khi chạy Java:

| Hạ tầng | Địa chỉ trên máy |
| --- | --- |
| PostgreSQL 17 | `127.0.0.1:5433`, user `ecommerce` |
| Redis | `localhost:6379` |
| Kafka | `localhost:9092` |
| Mailpit | SMTP `localhost:1025`, giao diện [localhost:8025](http://localhost:8025) |

Mailpit nhận email phát triển, gồm mã đặt lại mật khẩu; mở giao diện Mailpit để
xem thư. Docker Compose **chưa khởi động các service Java**.

## 4. Build và chuẩn bị database

```powershell
.\gradlew.bat bootJar
.\scripts\database.ps1 -Action Initialize
```

`bootJar` tạo JAR cho các service. `Initialize` chỉ tạo database còn thiếu; không
xóa hoặc tạo lại database đang có. PostgreSQL trên volume mới cũng tự tạo bảy
database qua script trong `docker/postgres/`.

Chọn cách chuẩn bị dữ liệu phù hợp trước khi khởi động ứng dụng:

### Dùng database hiện tại hoặc tạo mới cấu trúc bằng Flyway

Với bộ database hiện tại của dự án, dùng cách này để giữ dữ liệu đang có:

```powershell
.\scripts\migrate-databases.ps1
```

Script áp dụng migration còn thiếu, không chạy lại phiên bản đã thành công.
Nó chuẩn bị bảy service có PostgreSQL trên các cổng bảo trì `8181`, `8182`, `8184`,
`8185`, `8186`, `8187`, `8188`, tắt worker/seed và **tự dừng khi hoàn tất**. Sau đó vẫn
cần khởi động ứng dụng theo bước 5. Log ở `.local-runtime/migration-<thời gian>/`.

Trước khi áp dụng **migration mới lên database có dữ liệu**, dừng các service đang
ghi và dùng tùy chọn sao lưu trước:

```powershell
$backupDirectory = Join-Path '.local-runtime' ('before-migration-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
.\scripts\migrate-databases.ps1 -BackupDirectory $backupDirectory
```

### Máy mới muốn khôi phục bộ dữ liệu đã sao lưu

Chỉ dùng cách này khi bảy database đích **còn trống, chưa chạy Flyway**. Thực hiện
sau `Initialize` và trước lệnh migrate phía trên. Bảy file SQL cần được chép sang
máy mới; các bản sao lưu riêng không nằm trong Git.

```powershell
$backupDirectory = 'D:\PostgreSQL'
foreach ($service in @('auth', 'catalog', 'customer', 'order', 'notification', 'inventory', 'payment')) {
    .\scripts\database.ps1 -Action Restore `
        -File (Join-Path $backupDirectory "ecommerce_$service.sql") `
        -TargetDatabase "ecommerce_$service"
}
.\scripts\migrate-databases.ps1
```

Restore từ chối ghi đè database đã có bảng. Với database đang dùng, bỏ qua nhánh
khôi phục này. Dump giữ cả cấu trúc, dữ liệu và lịch sử Flyway; không paste toàn
bộ SQL vào Query Tool hoặc đặt dump vào thư mục migration.
Bộ backup cũ chỉ có 5 database cần đi qua quy trình tách trong
[hướng dẫn Inventory/Payment](docs/inventory-payment.md#chuyển-bộ-database-cũ).

Seed mặc định tắt. Database tạo mới bằng Flyway có thể chưa có sản phẩm; Flyway
không tự chép tám sản phẩm từ máy đang dùng. Nếu đã có bộ dữ liệu hiện tại, giữ
nguyên các cờ seed `false` và `INVENTORY_DEMO_SEED_QUANTITY=0`. Chỉ dùng seed trên
môi trường demo/test riêng theo [hướng dẫn dữ liệu](docs/database.md#seed-data-tách-khỏi-migration).

## 5. Khởi động chín service

Dùng bộ quản lý sau khi Docker Compose và database đã sẵn sàng:

```powershell
# Lần đầu cần build và nhập snapshot; import không thay service đang chạy.
.\gradlew.bat bootJar
.\scripts\dev-services.ps1 release
.\scripts\dev-services.ps1 start
.\scripts\dev-services.ps1 status
.\scripts\dev-services.ps1 logs auth -Follow
```

Các lần sau dùng `start`, không cần build/import lại. Khi triển khai code mới,
import snapshot rồi `restart -ReleaseId <ReleaseId>` với ID nhận được từ output.
Xem [hướng dẫn đầy đủ](docs/dev-service-manager.md) về rollback, log, cấu hình
được giữ cố định và cách tiếp quản service có sẵn. Không chạy thêm `bootRun`
trên cùng cổng khi manager đang quản lý service.

Khi cần debug thủ công, dừng đúng service bằng manager trước, rồi mở terminal
riêng và chạy `bootRun` tương ứng. Lệnh này giữ terminal để hiển thị log:

Thoát `bootRun` bằng Ctrl+C trước khi dùng manager start lại service đó.

| Thứ tự | Service | Cổng | Lệnh trong terminal riêng |
| --- | --- | --- | --- |
| 1 | Auth | 8081 | `.\gradlew.bat :auth-service:bootRun` |
| 2 | Catalog | 8082 | `.\gradlew.bat :catalog-service:bootRun` |
| 3 | Inventory | 8087 | `.\gradlew.bat :inventory-service:bootRun` |
| 4 | Cart | 8083 | `.\gradlew.bat :cart-service:bootRun` |
| 5 | Order | 8084 | `.\gradlew.bat :order-service:bootRun` |
| 6 | Payment | 8088 | `.\gradlew.bat :payment-service:bootRun` |
| 7 | Notification | 8085 | `.\gradlew.bat :notification-service:bootRun` |
| 8 | Customer | 8086 | `.\gradlew.bat :customer-service:bootRun` |
| 9 | Gateway | 8080 | `.\gradlew.bat :gateway-service:bootRun` |

Các service PostgreSQL cũng tự kiểm tra/chạy Flyway khi khởi động bình thường.
Worker xử lý đơn hàng và sự kiện hoạt động trong các phiên chạy này.

## 6. Kiểm tra đã chạy thành công

Chạy `scripts/dev-services.ps1 status`, hoặc kiểm tra trực tiếp health của cả chín service:

```powershell
8080..8088 | ForEach-Object {
    $port = $_
    try {
        $health = Invoke-RestMethod "http://localhost:$port/actuator/health" -TimeoutSec 5
        [pscustomobject]@{ Port = $port; Status = $health.status }
    } catch {
        [pscustomobject]@{ Port = $port; Status = 'DOWN / chưa sẵn sàng' }
    }
} | Format-Table
```

Kết quả mong đợi: tất cả `UP`. Kiểm tra đọc sản phẩm qua Gateway:

```powershell
Invoke-RestMethod 'http://localhost:8080/api/v1/products?page=0&size=20'
```

App Flutter dùng base URL `http://localhost:8080/api/v1` khi chạy trên cùng máy.
Android Emulator dùng `http://10.0.2.2:8080/api/v1`. Thiết bị thật dùng địa chỉ LAN
của máy chạy backend, cùng mạng và được Windows Firewall cho phép kết nối cổng
8080. Không dùng `localhost` của điện thoại để gọi backend trên máy tính.

Các API cần đăng nhập nhận `Authorization: Bearer <accessToken>`. Xem endpoint,
body đăng ký/đăng nhập và luồng sử dụng trong [hợp đồng Flutter API](docs/flutter-api-contract.md).

## 7. Chạy lại và dừng dự án

Các lần chạy sau, nếu cấu hình và migration đã chuẩn bị xong:

1. Mở Docker Desktop, chạy `docker compose up -d --wait`.
2. Dùng manager `start`, hoặc mở chín terminal cho các lệnh `bootRun` ở bước 5.
3. Kiểm tra health và Gateway ở bước 6.

`bootRun` biên dịch mã cần thiết. Khi cập nhật mã nguồn rồi dùng script cần JAR
như migrate/integration, chạy lại `.\gradlew.bat bootJar` để có JAR mới.

Để dừng, nhấn `Ctrl+C` ở từng terminal Java, sau đó:

```powershell
docker compose stop
```

`stop` giữ container và dữ liệu để chạy lại. Nếu dùng `docker compose down`,
PostgreSQL/Redis vẫn được giữ qua volume khi không thêm `-v`; Kafka và Mailpit
hiện không gắn volume, dữ liệu trong hai container này không được giữ khi xóa
container. Không xóa volume PostgreSQL/Redis khi cần giữ dữ liệu hiện tại.

## 8. Xem database bằng pgAdmin

Đăng ký server với các giá trị sau:

| Thuộc tính | Giá trị |
| --- | --- |
| Host name/address | `127.0.0.1` |
| Port | **`5433`** |
| Maintenance database | `postgres` |
| Username | `ecommerce` |
| Password | Giá trị `POSTGRES_PASSWORD` trong `.env` đã dùng tạo volume |

| Service | Database | Schema nghiệp vụ |
| --- | --- | --- |
| Auth | `ecommerce_auth` | `account`, `session`, `recovery` |
| Catalog | `ecommerce_catalog` | `product`, `inventory`, `flash_sale` |
| Customer | `ecommerce_customer` | `customer`, `address`, `wishlist` |
| Order | `ecommerce_order` | `ordering`, `promotion`, `payment` |
| Notification | `ecommerce_notification` | `inbox` |

Gateway không có database; Cart dùng Redis. Trong pgAdmin: **Refresh → Databases
→ database service → Schemas → module → Tables → View/Edit Data → All Rows**.
`public.flyway_schema_history` là lịch sử migration, không chứa dữ liệu nghiệp vụ.

## 9. Sao lưu và kiểm thử

Xem bảng/số dòng, kiểm tra liên kết và xuất bản sao SQL đầy đủ:

```powershell
.\scripts\database.ps1 -Action Status
.\scripts\database.ps1 -Action Check
.\scripts\database.ps1 -Action Backup -Directory D:\PostgreSQL
.\scripts\database.ps1 -Action ERD -Directory docs\erd
```

Backup cập nhật bảy file `ecommerce_<service>.sql` trong thư mục đích sau khi
khôi phục thử và đối chiếu cấu trúc/mọi dòng. SQL giữ lịch sử Flyway và thứ tự
phụ thuộc của trigger. Để chạy theo lịch và giữ nhiều phiên bản, dùng
[backup tự động](docs/automatic-backup.md):

```powershell
.\scripts\backup.ps1 -Action Initialize
.\scripts\backup.ps1 -Action Run
.\scripts\backup.ps1 -Action InstallSchedule
.\scripts\backup.ps1 -Action Status
```

Lịch mặc định02:00,14 bản thành công, có retry/alert và kiểm tra khôi phục vào
DB/Redis tạm. Hướng dẫn backup thủ công bên trên vẫn dùng để xuất5 SQL đọc được.

Để thêm kho ngoài máy mã hóa, retention và email cảnh báo có retry, xem
[backup ngoài máy và SMTP](docs/backup-offsite.md). Template mặc định tắt;
cần cấu hình kho và email người nhận thật trước khi kích hoạt.

CI có runner riêng tạo PostgreSQL/Redis độc lập, không dùng hạ tầng hoặc dữ liệu
dev: `node scripts/ci/backend.mjs`. Xem [pipeline backend/admin](docs/ci.md).
Các runner thủ công bên dưới vẫn giữ hợp đồng trước đây; giữ hạ tầng Docker
Compose đang `healthy` trước khi chạy:

```powershell
# Unit + PostgreSQL integration + Flyway, đồng thời build JAR.
.\scripts\run-business-tests.ps1

# API integration trên bộ database tạm và các service tạm ở cổng 8280–8286.
.\scripts\run-order-integration.ps1
```

Các suite PostgreSQL/API tạo database kiểm thử riêng và tự dọn khi hoàn tất;
không dùng `-KeepData` nếu không cần giữ để điều tra. Không chạy `smoke-api.ps1`
như bước kiểm tra health trên dữ liệu cần giữ sạch: script đó tạo tài khoản và
giao dịch qua API đang được trỏ tới.

## 10. Lỗi thường gặp

| Lỗi | Cách kiểm tra/xử lý |
| --- | --- |
| `JAVA_HOME` trống, sai JDK hoặc không tìm được Java 21 | Trỏ `JAVA_HOME` đến JDK 21, cập nhật `PATH`, mở lại terminal và chạy hai lệnh kiểm tra Java ở bước 1. |
| PowerShell chặn file `.ps1` | Nếu chính sách máy cho phép, chạy `Set-ExecutionPolicy -Scope Process -ExecutionPolicy RemoteSigned` trong terminal hiện tại rồi chạy lại script. |
| Docker daemon/pipe không kết nối, ví dụ thiếu `dockerDesktopLinuxEngine` | Mở Docker Desktop và đợi engine sẵn sàng. Chạy `docker compose ps`, bảo đảm PostgreSQL, Redis, Kafka và Mailpit đều healthy trước khi chạy service Java. |
| `password authentication failed for user "ecommerce"` | Kiểm tra kết nối đúng `127.0.0.1:5433`, đúng mật khẩu của volume. Sửa `.env` không tự đổi mật khẩu trong PostgreSQL đã khởi tạo. |
| PostgreSQL `connection refused`, hoặc `flywayInitializer`/`UnsatisfiedDependencyException` kèm `Connection to 127.0.0.1:5433 refused` | Khởi động Docker Desktop rồi kiểm tra `docker compose ps`. Nếu các container đang dừng, chạy `docker compose start postgres redis kafka mailpit`, đợi healthy rồi chạy lại các service Java. Các URL JDBC trên máy dùng cổng 5433; lỗi kết nối này không yêu cầu sửa migration hoặc tạo lại database. |
| `Port ... already in use` | Dừng đúng phiên service cũ bằng `Ctrl+C`; kiểm tra PID bằng `Get-NetTCPConnection -State Listen -LocalPort 8081` với cổng đang lỗi. |
| `Build service JARs...` hoặc không tìm thấy JAR khi migrate/test | Chạy `.\gradlew.bat bootJar` từ thư mục gốc trước khi dùng script. |
| Flyway báo checksum/validation failed | Giữ nguyên file đã áp dụng, đối chiếu `flyway_schema_history`; thay đổi cấu trúc bằng migration mới theo [quy trình database](docs/database.md). |
| Gateway trả lỗi kết nối service | Kiểm tra health từng service; Gateway cần các service đích đang chạy, không chỉ các container Docker. |
| Không có sản phẩm trên database mới | Seed mặc định tắt. Chọn khôi phục bộ SQL trên database trống hoặc chuẩn bị dữ liệu trong môi trường demo riêng. |

Log manager nằm trong `.local-runtime/dev-services/logs/`; xem bằng action `logs`.
Log `bootRun` nằm trong terminal service. Log migrate/integration nằm trong
`.local-runtime/`; xem thêm log hạ tầng bằng:

```powershell
docker compose logs --tail 100 postgres redis kafka mailpit
```

## Tài liệu và tổ chức mã nguồn

- [Hợp đồng Flutter API](docs/flutter-api-contract.md).
- [Luồng nghiệp vụ, database, Flyway và backup/restore](docs/database.md).
- ERD: [Auth](docs/erd/auth.md), [Catalog](docs/erd/catalog.md),
  [Customer](docs/erd/customer.md), [Order](docs/erd/order.md),
  [Notification](docs/erd/notification.md).

Giữ microservices, database per service, schema per module và Java package theo
feature. `shared-events` chứa kiểu sự kiện dùng chung; `shared-kernel` chứa
security/error và fixture kiểm thử. Thay đổi cấu trúc bằng migration mới trong
service sở hữu dữ liệu, không sửa các V1/V2 đã áp dụng. `build/`, `bin/` và
`.gradle/` là output/cache được tạo lại khi build hoặc mở IDE.

## Ảnh cá nhân / Private image uploads

Customer service supports authenticated image upload/list/read/delete through Gateway. See [docs/media-api.md](docs/media-api.md) for the contract, limits and storage. Flutter exposes the private library in Profile > My images; review submission uses the separate verified review API; returns and public catalog image publication remain separate features.

## Đánh giá sản phẩm đã mua

Customer/Gateway hỗ trợ đánh giá từ đơn đã giao, ảnh công khai có đồng ý, thống kê/phân trang/lọc, bình chọn hữu ích và xóa đánh giá của mình. Xem [docs/reviews-api.md](docs/reviews-api.md). API đổi trả và xu thưởng là phần việc riêng.

Yêu cầu đổi trả/hoàn tiền, ảnh minh chứng riêng tư và xử lý ADMIN: [returns API](docs/returns-api.md). Đây là ghi nhận xử lý thủ công, chưa tự chuyển tiền/giao hàng/điều chỉnh tồn kho.
