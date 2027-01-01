# Backup tự động trên Windows dev

Backup ngoài máy mã hóa và email cảnh báo: xem [hướng dẫn thiết lập](backup-offsite.md).
Hai kênh mặc định tắt cho đến khi có kho và người nhận SMTP thật.

`scripts/backup.ps1` quản lý các bản backup có phiên bản của 7 database PostgreSQL
và Redis. Ảnh upload nằm trong `media.images.payload` của Customer nên đã đi
theo PostgreSQL. Công cụ chỉ đọc nguồn, restore vào database/container riêng,
không restart JVM, thay secret, logout hay restore lên dữ liệu đang sử dụng.

## Cấu hình và lệnh vận hành

Yêu cầu PowerShell7.2+, Docker Desktop và Compose của checkout này. Khởi tạo:

```powershell
.\scripts\backup.ps1 -Action Initialize
.\scripts\backup.ps1 -Action Run
.\scripts\backup.ps1 -Action InstallSchedule
.\scripts\backup.ps1 -Action Status
```

Mặc định lưu tại `.local-db-backups/automatic/`, chạy 02:00 theo giờ Windows và
giữ 14 bản thành công gần nhất. Mỗi bản có timestamp UTC + ID ngẫu nhiên, 5 SQL,
Redis RDB, manifest SHA256/kích thước và fingerprint schema/bảng/sequence.
Không ghi đè 5 SQL của phiên bản trước. Thư mục backup đã được Git ignore.

Chọn thời gian/số bản/thư mục khác trong lần Initialize đầu:

```powershell
.\scripts\backup.ps1 -Action Initialize -BackupRoot 'D:\Backup-Neora' -DailyAt '03:00' -KeepVersions 21
```

Các lệnh sau phải dùng cùng `-BackupRoot` nếu đã đổi. Thư mục phải mới/trống hoặc
có owner marker đúng checkout; công cụ từ chối nhận thư mục đang có dữ liệu lạ.
`config.json` không chứa password/token, giữ Docker executable/context được chọn.
`dockerReadyTimeoutSeconds` mặc định 300 giây (cho phép 1–900). Cấu hình cũ
chưa có trường này vẫn dùng mặc định. Trước dump/restore, công cụ chờ engine
trong context đã pin; mỗi lệnh probe bị giới hạn tối đa 10 giây. CLI treo chỉ
bị dừng đúng process probe, không kill/restart Docker Engine hoặc container.

Với máy dev dùng Docker Desktop, có thể thêm đường dẫn tuyệt đối
`dockerDesktopExecutable` tới `C:\Program Files\Docker\Docker\Docker Desktop.exe`
vào config đã có owner. Chỉ hỗ trợ context `desktop-linux`. Khi probe đầu tiên
thất bại, công cụ yêu cầu mở Desktop tối đa một lần, ở chế độ thu nhỏ và chỉ
khi chưa có process Desktop tại đường dẫn đó. Engine đang khỏe không bị tác
động; không đổi cài đặt autostart Windows/Docker và không tự chạy Compose up.
Không cấu hình launcher thì chỉ chờ; hết hạn vẫn trả lỗi và giữ bản tốt cũ.
Có thể chỉnh `dailyAt`/`keepVersions` trong config; cài lại schedule khi đổi giờ.
Không đổi owner hoặc prefix để vượt kiểm tra. `.env` và khóa ký cần được giữ bằng
quy trình quản lý secret riêng; công cụ không chép chúng vào dump.

```powershell
# Kiểm tra bản mới nhất hoặc một ID lấy từ Status.
.\scripts\backup.ps1 -Action Verify
.\scripts\backup.ps1 -Action Verify -Version <BackupId>

# Áp dụng retention; chỉ xóa phiên bản thuộc owner, đã hoàn chỉnh và qua hash.
.\scripts\backup.ps1 -Action Prune

# Gỡ lịch, giữ nguyên các bản backup.
.\scripts\backup.ps1 -Action RemoveSchedule
```

Kho mặc định cùng ổ với dự án. Muốn bảo vệ khi mất ổ/máy, dùng vị trí lưu riêng
hoặc chuyển các **thư mục phiên bản hoàn chỉnh** sang kho ngoài máy có kiểm soát
truy cập. Chưa tự đồng bộ cloud/email/webhook khi chưa có nơi nhận được cấu hình.
Dump chứa dữ liệu cá nhân/password hash/phiên, không upload Git hoặc chia sẻ công khai.

## Lịch chạy và báo lỗi

Task tên `NEORA-Backup-<owner>` thuộc Windows user đã cài, quyền Limited,
Interactive; không lưu mật khẩu Windows. Docker Desktop phải chạy trong user đó.
InstallSchedule ưu tiên `C:\Program Files\PowerShell\7\pwsh.exe` nếu đã cài,
tránh phụ thuộc đường dẫn PowerShell trong một phiên bản ứng dụng Codex. Nếu
chưa có, dùng executable của process hiện tại. Cài lại lịch giữ kiểm tra owner,
script/arguments/working directory và executable đã ghi nhận; không nhận task lạ.
Lịch hằng ngày cộng một trigger sau đăng nhập 5 phút để chạy bù. `-IfDue` chỉ chạy
nếu chưa có bản thành công trong kỳ 02:00 gần nhất, tránh tạo bản trùng khi login.
Task bật StartWhenAvailable, IgnoreNew, thử lại 3 lần cách 15 phút, giới hạn 2 giờ.
Không cần mở terminal; task chạy PowerShell ẩn. Máy tắt/logoff hoặc Docker chưa
sẵn sàng thì không thể backup ngay; xem trạng thái và lần chạy tiếp theo.
Tham khảo [Task Scheduler settings](https://learn.microsoft.com/en-us/powershell/module/scheduledtasks/new-scheduledtasksettingsset).

Khi lỗi:

- Process trả exit1 để Task Scheduler báo LastTaskResult khác0 và thử lại.
- `alert.json` giữ lỗi chưa giải quyết, ID operation và đường dẫn log riêng.
- `status.json` giữ lastSuccess riêng với lastAttempt; một lần lỗi không xóa
  mốc thành công. Verify thành công không che lỗi Run chưa được xử lý.
- Ghi ERROR 48001 vào log Windows PowerShell nếu quyền Windows cho phép. Nếu
  không ghi được, có notification-warning; alert file/exit code vẫn tồn tại.
- Log operation giữ 60 file gần nhất; events JSONL xoay 1MB, giữ 4 archive.

`Status` hiển thị số phiên bản, tuổi bản mới nhất, cảnh báo quá36 giờ, lịch,
next run và last task result. Có thể đọc `alert.json` ngay cả khi Docker đang tắt.

## Kiểm tra khôi phục và dọn tài nguyên tạm

Mỗi Run dùng công cụ SQL hiện có (`database.ps1 -Action Backup`): dump từng DB,
restore thử vào DB mới, so schema và hash mọi bảng, kể cả BYTEA/Flyway, cùng
last_value/is_called của sequence. Nếu nguồn thay đổi trong lúc dump, dừng và
giữ bản tốt cũ. Sau đó xuất RDB nhị phân, kiểm tra checksum và tải bằng Redis
cùng image trong container read-only, network none, không mở cổng host.

Chỉ sau khi đủ 5 DB và Redis đạt mới publish thư mục hoàn chỉnh rồi retention.
Verify kiểm tra hash trước khi restore lại; database tạm tên UUID, cleanup xác
nhận OID/comment; container kiểm tra ID/owner/run label. Không drop database
nguồn, terminate session nguồn hoặc flush Redis. Các file tạm được xóa khi xong.
pg_dump cung cấp snapshot nhất quán **từng database**; các DB và Redis có thời
điểm riêng, đây không phải transaction snapshot toàn microservices hoặc PITR.
Xem [PostgreSQL pg_dump17](https://www.postgresql.org/docs/17/app-pgdump.html)
và [Redis CLI RDB](https://redis.io/docs/latest/develop/tools/cli/).

Khi một operation bị ngắt và còn pending, chạy:

```powershell
.\scripts\backup.ps1 -Action Cleanup
.\scripts\backup.ps1 -Action Run
```

Cleanup từ chối xóa nếu identity đã đổi; cần kiểm tra log thay vì sửa marker.
Sau khi ngắt cứng Windows/Docker, tài nguyên tạo dở chưa kịp ghi identity có thể
cần đối chiếu thủ công. Công cụ không đoán rồi xóa theo wildcard. Không xóa log
Windows toàn hệ thống chỉ để dọn một lần kiểm thử.

## Nghiệm thu khôi phục lịch sau lỗi Docker Engine

Đã chuyển task hiện tại sang PowerShell7 cài cố định, bật wait300s và launcher
Desktop được pin; giữ02:00,14phiên bản,trigger đăng nhập,retry3lần/15phút và
không chồng lệnh. Chạy task thật qua Task Scheduler trả LastTaskResult0, tạo
snapshot mới; cảnh báo Run cũ chỉ được giải quyết sau thành công thực tế.
Verify độc lập cùng snapshot khôi phục5DB và Redis vào tài nguyên tạm đạt.

7scenario readiness và12scenario backup đạt; thử cold-start/hang bằng fixture,
không tắt/restart Docker đang phục vụ app. Database/container/task/file thử đã
dọn. Đối chiếu68bảng nghiệp vụ,giỏ hàng,phiên gốc,app UID/file local/ví/xu,
7process backend,.env và APK build sẵn giữ nguyên. Biên bản riêng nằm tại
`.local-runtime/backup-recovery/current.txt`; backup tốt được giữ theo retention.
Các kết quả trên thuộc nghiệm thu local trước khi xuất bản mã. Offsite/email
người nhận vẫn chưa kích hoạt.

## Kiểm thử hồi quy

```powershell
pwsh -NoProfile -File scripts/test-backup.ps1
pwsh -NoProfile -File scripts/test-backup-readiness.ps1
```

Backend CI có job Windows riêng kiểm tra cú pháp các script/module backup và
chạy 7 tình huống readiness bằng child process/engine giả lập. Job không mở
Docker Desktop, không kết nối database và không cài lịch thật. Bộ 12 tình huống
restore/retention/Task Scheduler đầy đủ vẫn chạy riêng trên môi trường Windows
có Docker; không coi job readiness là nghiệm thu khôi phục toàn bộ dữ liệu.

Suite tạo 5 DB `ecommerce_bktest_<UUID>_*`, Redis không mạng/cổng và thư mục có
dấu cách. Kiểm tra versioning, restore/schema/sequence/trigger/Unicode/BYTEA,
hash sai, SQL restore lỗi, backup lỗi, alert, last good pointer, retention,
khóa đồng thời và task Windows thật. Test-mode không được dùng prefix main.
Trong finally, gỡ task thử, drop đúng DB theo OID/comment, xóa đúng container
theo label và thư mục theo owner. Không dùng database/Redis chính làm fixture.

## Nghiệm thu trên máy hiện tại

Đã đạt 12 tình huống fixture, cài task thật và chạy thành công (LastTaskResult 0).
Hiện có 2 bản backup thật; bản đầu đã được restore lại và đối chiếu trên DB/Redis
tạm. Trigger chạy bù cũng đã xác nhận bỏ qua khi đã có bản trong kỳ.

Đối chiếu nguồn: 68 bảng không đổi, tài khoản, giỏ hàng, 5 DB OID, `.env` và PID
cả 7 service giữ nguyên; các service vẫn UP. Một phiên CUSTOMER tự refresh bình
thường: chỉ consumed_at của row cũ đổi, có đúng một phiên kế nhiệm hoạt động và
secure storage của app cập nhật cùng thời điểm. UID/bản cài đặt/số file không đổi,
các file ngoài secure storage không ghi mới trong lúc kiểm thử; không restore đè.

Đã dọn DB/container/task/file fixture, file dump trong container và 10 volume
ẩn danh rỗng phát sinh trong khoảng thử; giữ volume cũ và mọi volume đang dùng.
Verifier Redis hiện dùng tmpfs cho `/data` và cleanup `docker rm -v` để tránh
để lại volume ẩn danh. Bằng chứng tổng hợp không chứa dữ liệu nghiệp vụ ở
`.local-runtime/backup-acceptance/acceptance.json`.

User Windows hiện tại không có quyền ghi Windows PowerShell Event Log. Cảnh báo
chính vẫn là `alert.json`, status/log và task exit code; không có email/webhook
tự gửi khi chưa cấu hình nơi nhận.
