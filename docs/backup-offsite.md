# Backup ngoài máy và email cảnh báo

Công cụ bổ sung cho [backup tự động](automatic-backup.md): mã hóa bản backup bằng
restic, lưu nhiều phiên bản trên S3 tương thích hoặc thư mục UNC của **máy khác**,
tải lại và khôi phục đủ 5 database cùng Redis trên tài nguyên tạm trước khi đánh
dấu bản ngoài máy đã kiểm chứng. Không khôi phục đè database đang sử dụng.

Hiện chưa có kho, tài khoản SMTP và email nhận thật. Template được tạo với cả hai
kênh **tắt**. Kiểm thử kho local và SMTP loopback chỉ chứng minh hoạt động của
công cụ; không chứng minh đã có bản ngoài máy hoặc thư đến người nhận thật.

## Chuẩn bị

Dùng PowerShell 7.2 trở lên trên Windows, Node.js 20 trở lên và Docker đang chạy.
Thực hiện tại thư mục backend. Nếu `pwsh` chưa nằm trong PATH, mở bằng
`& 'C:\Program Files\PowerShell\7\pwsh.exe'` trước.

```powershell
.\scripts\install-backup-tools.ps1
.\scripts\backup.ps1 -Action ConfigureDelivery
.\scripts\backup.ps1 -Action Status
```

Installer tải restic 0.20.0 từ GitHub chính thức, đối chiếu SHA256 đã ghim, cài
riêng vào `.local-runtime/backup-tools`, không đổi PATH hay service. Nodemailer
được cài từ lockfile trong `scripts/backup-delivery`. Những thư mục runtime,
backup và thông tin riêng không được commit.

Mặc định cấu hình tại `.local-db-backups/automatic/delivery.json`. Với backup root
khác, thêm `-BackupRoot 'D:\Backup-Neora'` vào **tất cả** lệnh `backup.ps1`.
Không chạy Initialize lại trên root đang có. ConfigureDelivery từ chối ghi đè
file đã tồn tại. Giữ nguyên `config.json`, `owner.json` và lịch đang chạy.

## Tạo kho thật

Chọn một bucket S3 tương thích riêng cho backup, ở ngoài máy này. Bật chặn truy
cập công khai; tạo credential chỉ có quyền cần thiết trên bucket/prefix backup
(liệt kê, đọc, ghi và xóa để retention hoạt động). Không dùng tài khoản quản trị
cloud. Có thể bật versioning/lifecycle ở phía nhà cung cấp theo ngân sách;
retention restic không tự dọn các object version cũ do bucket versioning giữ lại.
Object Lock cần thiết kế riêng vì có thể chặn prune/xóa phiên bản.

Trong `delivery.json`, sửa các trường sau theo nhà cung cấp; không thêm mật khẩu
hay access key vào file này:

```json
{
  "offsite": {
    "enabled": false,
    "repository": "s3:https://s3.YOUR-PROVIDER.COM/YOUR-BUCKET/neora",
    "region": "YOUR-REGION",
    "keepVersions": 30
  }
}
```

Đây là đoạn minh họa, **không thay thế toàn bộ** template: giữ nguyên executable,
sha256, sourceOwner và các giới hạn. Cú pháp endpoint lấy từ nhà cung cấp, tham
khảo [cấu hình repository restic](https://restic.readthedocs.io/en/stable/030_preparing_a_new_repo.html).
Không dùng URL chứa access key, query ký sẵn hoặc tắt kiểm tra TLS. Công cụ từ
chối đường dẫn ổ đĩa local trong chế độ thật. UNC được hỗ trợ dạng
`\\BACKUP-SERVER\backups\neora`; quyền truy cập dùng Windows user chạy lịch.
Ổ USB hoặc thư mục khác trên cùng máy không được coi là backup ngoài máy.

Nhập secret qua dấu nhắc ẩn, không dán vào lệnh hoặc chat:

```powershell
.\scripts\backup.ps1 -Action SetSecret -SecretName RESTIC_PASSWORD
.\scripts\backup.ps1 -Action SetSecret -SecretName AWS_ACCESS_KEY_ID
.\scripts\backup.ps1 -Action SetSecret -SecretName AWS_SECRET_ACCESS_KEY
# Chỉ khi credential tạm của nhà cung cấp yêu cầu:
.\scripts\backup.ps1 -Action SetSecret -SecretName AWS_SESSION_TOKEN
.\scripts\backup.ps1 -Action InitializeRemote
```

UNC không cần AWS secrets. Mật khẩu restic tối thiểu 16 ký tự, nên dùng mật khẩu
ngẫu nhiên dài và lưu một bản trong password manager/kho khôi phục **ngoài máy**.
Secret trên máy được Windows DPAPI bảo vệ theo user hiện tại; file
`delivery.secrets.json` không đủ để phục hồi khi mất máy hoặc mất Windows user.
Mất mật khẩu restic đồng nghĩa mất khả năng đọc backup. Lưu riêng endpoint,
repositoryId, sourceOwner, prefix, cấu hình vận hành và cách cấp lại cloud access.

InitializeRemote chỉ tạo kho mới và ghim repositoryId; không tự nhận kho đã có,
không tự unlock. Sau khi thành công, đặt `offsite.enabled` thành `true`:

```powershell
.\scripts\backup.ps1 -Action Publish
.\scripts\backup.ps1 -Action VerifyRemote
.\scripts\backup.ps1 -Action Status
```

Publish dùng bản local thành công gần nhất. Run tiếp theo sẽ tự nối local backup
với upload, tải lại và restore kiểm chứng. Khi offsite lỗi, giữ bản local và con
trỏ bản remote tốt gần nhất; không chạy retention local trong lượt Run đó.
Lịch Run -IfDue retry cùng bản trong ngày nếu upload lỗi, tránh tạo dump mới chỉ
để gửi lại. Chỉ snapshot đúng owner, đã restore kiểm chứng mới được retention;
snapshot của namespace khác không bị forget. Kho dành riêng vẫn là lựa chọn nên dùng.
Dung lượng tải lại mặc định tối đa 20 GiB, timeout mỗi lệnh 600 giây; điều chỉnh
theo dữ liệu thực tế và thời gian restore. Không tự tăng giới hạn khi phát hiện lỗi.

## SMTP và người nhận

Cần **email người vận hành thật**, độc lập với email khách đăng ký. Cấu hình
`email` trong delivery.json theo SMTP được cấp:

```json
{
  "email": {
    "enabled": false,
    "host": "smtp.YOUR-PROVIDER.COM",
    "port": 587,
    "secure": false,
    "from": "backup@YOUR-DOMAIN.COM",
    "to": "operator@YOUR-DOMAIN.COM",
    "user": "YOUR-SMTP-USER"
  }
}
```

587 với `secure: false` bắt buộc STARTTLS; 465 dùng `secure: true` (TLS ngay).
Chứng chỉ phải hợp lệ, không tắt xác minh. Production yêu cầu SMTP authentication;
không chấp nhận email `.test`, `.invalid`, `.example` hoặc SMTP loopback. Cấu hình
SPF/DKIM/DMARC theo nhà cung cấp gửi. Xem [Nodemailer SMTP](https://nodemailer.com/smtp).

```powershell
.\scripts\backup.ps1 -Action SetSecret -SecretName SMTP_PASSWORD
# Sửa email.enabled thành true khi các trường đã là giá trị thật.
.\scripts\backup.ps1 -Action TestAlert
.\scripts\backup.ps1 -Action InstallMonitor
```

Chỉ coi nghiệm thu người nhận hoàn tất khi kiểm tra được hộp thư thật, cả thư rác.
`accepted` có nghĩa SMTP đã nhận thư cho địa chỉ đích, không đảm bảo vào inbox.
Thông báo chỉ có mã sự cố, thời gian, mã owner; không đính kèm dữ liệu, dump hay
secret. SMTP lỗi được giữ trong outbox, retry có backoff và Message-ID cố định;
không tạo thông báo trùng cho cùng sự cố mỗi lần Check. Sau khi thành công có
thông báo phục hồi; sự cố kéo dài nhắc lại sau 6 giờ mặc định.

SMTP không có giao dịch chung với file trạng thái: nếu process chết đúng sau khi
SMTP nhận nhưng trước khi ghi `sentAt`, retry có thể gửi lại cùng Message-ID.
Đổi host/from/to khi có thư chờ sẽ chặn gửi thư cũ sang đích mới; xử lý outbox có
chủ đích, không xóa để che lỗi. Không gọi TestAlert liên tục vì lệnh chủ động bỏ
qua thời gian backoff. Status cho biết pendingEmails; notifications.json lưu mã
lỗi đã làm sạch và lần thử tiếp theo. Không đăng file vận hành riêng lên GitHub.

## Lịch và theo dõi

Lịch backup cũ tiếp tục chạy ở giờ đã cấu hình. Monitor là task Windows riêng
`NEORA-BackupMonitor-<owner>`, chạy Check mỗi 30 phút, không cần Docker để phát
hiện backup local/remote quá 36 giờ hoặc trạng thái lỗi. Email lỗi khiến Check
trả mã khác 0; outbox sẽ được thử lại trong lượt monitor kế tiếp. Monitor không
tạo backup mới. Cần Windows user cài lịch đang đăng nhập và mạng/SMTP khả dụng.

```powershell
.\scripts\backup.ps1 -Action Check
.\scripts\backup.ps1 -Action Status
.\scripts\backup.ps1 -Action RemoveMonitor
```

Nếu cả máy tắt, mất mạng hoặc user đăng xuất, monitor trên máy không thể gửi
cảnh báo ngay. Theo dõi mất heartbeat từ bên ngoài là hạng mục triển khai riêng,
chưa được cấu hình ở đây. Khi chưa có email thật, không cài monitor giả để báo
đã có người nhận. Không cần sửa `.env` ứng dụng hay khởi động lại 7 backend service.

## Khôi phục trên máy mới và kiểm thử

Cài công cụ, Docker/PostgreSQL/Redis và tạo backup root mới. Tạo delivery template,
nhập lại secret từ kho khôi phục ngoài máy, điền endpoint/repositoryId của kho cũ,
`sourceOwner` là owner cũ, prefix trùng dữ liệu backup. Không InitializeRemote
trên kho đã có. Chỉ bật offsite sau khi kiểm tra các giá trị. VerifyRemote tải và
restore vào database/Redis UUID tạm rồi dọn, không ghi đè dữ liệu chính:

```powershell
.\scripts\backup.ps1 -Action VerifyRemote
# Có thể chọn phiên bản cụ thể bằng -Version <BackupId-hoặc-SnapshotId>
```

Root khôi phục có owner mới chỉ được kiểm chứng dữ liệu owner cũ, không Publish
vào namespace đó. Việc đưa dữ liệu phục hồi vào production cần cửa sổ bảo trì và
kế hoạch chuyển đổi riêng; lệnh này không tự chuyển database hay Redis chính.

Chạy kiểm thử đầy đủ trên fixture riêng:

```powershell
.\scripts\install-backup-tools.ps1 -IncludeTestTools
pwsh -NoProfile -File scripts/test-backup.ps1
pwsh -NoProfile -File scripts/test-backup-delivery-guards.ps1
pwsh -NoProfile -File scripts/test-backup-delivery.ps1
npm test --prefix scripts/backup-delivery
```

Delivery test dùng repository **local mô phỏng được mã hóa**, SMTP loopback,
5 database/Redis riêng; kiểm tra tải lại khi không còn bản local, sai mật khẩu,
hỏng dữ liệu, retry/dedup, retention giữ snapshot khác owner, lịch monitor và dọn
fixture. Chưa chạy tích hợp với nhà cung cấp S3/SMTP thật vì chưa được thiết lập.
CI Linux chạy SMTP unit tests không có email/kho ngoài; bộ PowerShell/Docker/
Windows Task Scheduler chạy riêng trên Windows dev.

Nghiệm thu trên máy hiện tại: 12/12 tình huống backup local, 12/12 tình huống
delivery, 14 kiểm tra cấu hình/lịch monitor và 7/7 SMTP tests đạt. Bản backup thật
cũng đã Verify thành công bằng 5 database và Redis tạm; tài nguyên fixture đã
dọn. Cả offsite và email trong template thật vẫn tắt, chưa có kiểm chứng với kho
cloud hay người nhận thực tế.
