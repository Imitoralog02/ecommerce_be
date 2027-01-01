# Quản lý 9 service dev trên Windows

Dùng PowerShell7.2+, Node20+ và JDK21. Không cần npm package hoặc Windows Service.
Compose vẫn quản lý PostgreSQL/Redis/Kafka/Mailpit riêng; bộ quản lý này chỉ
quản lý chín JVM của checkout backend, không xóa DB/volume/cache/tài khoản.
Danh sách chuẩn nằm trong `config/services.json`. Khi có
`.local-runtime/active-dev-services.json`, các lệnh mặc định chọn đúng thư mục
manager đã được kích hoạt và kiểm tra owner; `-StateDirectory` vẫn chọn rõ một
môi trường riêng. Không sửa state cũ hoặc snapshot môi trường để bỏ qua kiểm tra.

## Lệnh thường dùng

Tại thư mục ecommerce_be:

```powershell
.\scripts\dev-services.ps1 status
.\scripts\dev-services.ps1 start
.\scripts\dev-services.ps1 stop cart
.\scripts\dev-services.ps1 start cart
.\scripts\dev-services.ps1 restart auth
.\scripts\dev-services.ps1 restart
.\scripts\dev-services.ps1 rollback cart
.\scripts\dev-services.ps1 logs auth -Tail 80
.\scripts\dev-services.ps1 logs auth -Stream stderr -Tail 80
.\scripts\dev-services.ps1 logs -Stream events -Follow
.\scripts\dev-services.ps1 status -Json
```

Không ghi service thì áp dụng tất cả. Start lặp lại không thay PID đang chạy;
stop đặt ý định dừng trước khi gửi signal nên supervisor không tự bật lại.
Đóng terminal hoặc Ctrl+C ở lệnh theo dõi log không dừng supervisor nền.
Stop toàn bộ rồi `shutdown` nếu muốn tắt cả supervisor:

```powershell
.\scripts\dev-services.ps1 stop
.\scripts\dev-services.ps1 shutdown
```

Start sau đó sẽ khởi động lại supervisor và các service được yêu cầu. Sau khi
Windows reboot cần chạy start; chưa đăng ký Task Scheduler/autostart hệ điều hành.

## Release mới và rollback

```powershell
.\gradlew.bat bootJar
.\scripts\dev-services.ps1 release
```

Release sao chép đủ9 JAR vào snapshot riêng và trả một ReleaseId. Có thể dùng
`-ReleaseDirectory` với thư mục chứa các file `<name>-service.jar` hoặc
`<name>-service-0.1.0-SNAPSHOT.jar`. Import không thay process đang chạy. Khi đã
đọc ReleaseId thật từ output, triển khai bằng:

```powershell
.\scripts\dev-services.ps1 restart -ReleaseId <ReleaseId>
```

Nếu startup/health thất bại, bộ quản lý thử phục hồi release trước cho các service
đã thay. Mọi thất bại phục hồi được ghi rõ ở status/log, không giả báo thành công.
`rollback` mặc định chọn release khỏe trước đó của từng service; có thể chỉ rõ
`-ReleaseId`. Khi mới có một release, chưa có mốc trước để rollback. Lịch sử
chỉ đổi sau khi service đạt health và được xác nhận đúng PID sở hữu cổng.

Rollback chỉ đổi **code/JAR**. Hash các file migration SQL phải giống nhau giữa
hai release; nếu khác, cả deploy/rollback qua manager bị chặn trước khi stop.
Cần quy trình migration/backup tương thích riêng cho thay đổi schema. Không
restore database hoặc tự đảo Flyway để phục vụ rollback code.

JAR được kiểm tra SHA256 khi import/start/rollback và không bị build ghi đè.
Không sửa trực tiếp file trong thư mục release hoặc xóa release đang được dùng.

## Dữ liệu, cấu hình và nhận dạng process

State/log/release nằm trong `.local-runtime/dev-services/`, đã được Git ignore.
Manager có owner marker, lock và hàng đợi lệnh; các thao tác thay process được
xử lý tuần tự. Chỉ nhận đúng PID + thời điểm tạo + executable + command hash;
không kill theo tên java.exe, không kill process tree và không chiếm cổng lạ.

Manager giữ một snapshot `.env` riêng trong `environment.private.json` để JVM
tự phục hồi vẫn dùng đúng secret/config của generation ban đầu. Không in giá
trị dotenv, token hoặc nguyên command line trong status/event log. Chỉnh `.env`
không tự thay cấu hình đang chạy. Không chỉnh snapshot trực tiếp; thay cấu hình
là thao tác riêng cần kiểm tra tương thích phiên/secret trước khi tiếp quản lại.
`-EnvFile` dùng để chọn file dev khác khi khởi tạo instance mới; instance đang
chạy giữ file đã chọn. Không dùng cấu hình production/staging với manager dev.

JVM chạy profile dev, demo seed tắt. Auth chỉ tin loopback của Gateway; Gateway
không tin XFF tùy ý từ client. Không thay JWT/reset/internal secret khi restart
hoặc rollback. Cổng theo thứ tự Gateway8080/Auth8081/Catalog8082/Cart8083/
Order8084/Notification8085/Customer8086/Inventory8087/Payment8088.

Action `adopt` nhận đủ chín process có sẵn bằng manifest PID/create/hash/JAR đã xác
minh và một thư mục release tương ứng. Adoption không restart process hoặc đổi
phiên. Sau đó restart có kiểm soát để chuyển log sang cấu hình managed. Không
adopt process chưa biết nguồn gốc hoặc sửa state để vượt kiểm tra identity.
`adopt` chỉ nhận JVM chạy JAR; process `bootRun` dùng classpath phải được xác
minh và dừng riêng trước khi manager start snapshot. Không dùng manifest PID
cũ hoặc kill toàn bộ Java/Gradle để chuyển chế độ chạy.

## Tự phục hồi và log

- JVM thoát ngoài yêu cầu stop được khởi động lại với cùng release/config.
  Backoff1,2,4,8… giây, tối đa30;5 lần lỗi trong5 phút thì dừng thử và báo failed.
  Sửa nguyên nhân, đọc stderr/app log rồi dùng start/restart để thử lại.
- Health trả503/DOWN thường do DB/Redis/Kafka: hiển thị degraded, không restart
  liên tục. HTTP endpoint mất kết nối nhiều lần liên tiếp có phục hồi giới hạn.
- Supervisor chết thì JVM và log file vẫn tồn tại. Lệnh start khôi phục supervisor
  và nhận lại process còn đúng identity, không tạo JVM trùng. Supervisor phải
  đang hoạt động để tự khởi động lại JVM bị lỗi; đây không phải cluster HA.
- Ưu tiên Ctrl+C khi console chỉ thuộc JVM và helper đã xác minh; nếu Windows
  không xử lý được, sau thời gian chờ dùng force-stop đúng handle đã kiểm tra.
  Restart có khoảng gián đoạn HTTP, không phải rolling HA/zero downtime.
- Log app do Logback xoay ở5MB, giữ history5 và giới hạn archive30MB mỗi service.
  Native stdout/stderr cũng được giới hạn/đổi file; events và bootstrap có retention.
  Log có thể chứa dữ liệu ứng dụng, không upload public snapshot/backup/log private.

## Kiểm thử bộ quản lý

```powershell
pwsh -File scripts/test-dev-services.ps1
```

Suite tạo7 JAR Java HTTP tối giản trên cổng8380–8386 và state riêng có dấu cách
trong đường dẫn. Không gọi hoặc kết nối DB/Redis/Kafka của cửa hàng. Kiểm tra
start idempotent, stop intent, crash recovery, degraded health, v1/v2 rollback,
startup hỏng phục hồi bản trước, migration/hash/PID/port lạ, log và circuit breaker.
Nếu cổng fixture đã dùng thì suite từ chối chạy; có thể chọn `-PortBase` khác.

Không dùng state thật hoặc main database làm fixture. Sau lỗi test, chỉ dọn đúng
process thuộc owner/launch marker và directory của lượt fixture đó.

Đã chạy trên Windows, PowerShell7.6.9, Node24.16.0 và JDK21.0.11:6 unit test và
12 tình huống lifecycle (13 TAP test tính cả parent) đều đạt, không skip/fail.
Fixture xác nhận JVM dừng graceful và vẫn append stderr sau khi xoay log,
bao gồm đường dẫn state có dấu cách và giá trị môi trường dạng ISO timestamp.

## Kết quả áp dụng cho cụm dev hiện có

Đã chuyển7 JVM Gradle hiện tại sang manager sau khi xác minh PID/entrypoint,
class/resource/migration và cấu hình. Cả7 service đạt UP; đã kiểm tra restart,
stop thủ công Cart không tự bật lại, Cart thoát ngoài lệnh được phục hồi và
rollback/khôi phục Cart thành công. Sáu PID khác giữ nguyên trong kiểm tra Cart.
Các lần dừng managed xử lý được graceful signal. Hai snapshot đầu của cụm thật
có cùng bytecode đã nghiệm thu; kiểm tra chuyển phiên bản khác nhau v1/v2 dùng
fixture riêng, không hạ phiên bản bảo mật của cửa hàng để thử rollback.

Backup5 DB đã restore kiểm chứng trên DB tạm trước chuyển đổi. Đối chiếu sau
cùng:68 bảng giữ fingerprint, chỉ bảng phiên thay đổi do canary QA mới; toàn bộ
tài khoản/phiên cũ/giỏ hàng, OID5 database, `.env` và snapshot app Android thường
không đổi. Access cấp trước chuyển vẫn hợp lệ, refresh cũ rotate được; profile
và giỏ QA đọc được, sản phẩm công khai trả200. Chỉ logout phiên canary mới.

Bằng chứng riêng nằm ở `.local-runtime/dev-manager-acceptance/`: kết quả test,
`lifecycle-receipt.json` và `final-verification.json`. Không dùng PID trong các
báo cáo làm PID hiện tại; luôn chạy status. Không đưa backup/token/log riêng lên Git.
