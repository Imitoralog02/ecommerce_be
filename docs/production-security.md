# Bảo vệ HTTP và cấu hình backend production

**Cập nhật dev:**7 service đã được thay bằng bản có guard mới, giữ nguyên dữ
liệu/phiên và nghiệm thu8 checkpoint trên emulator. Xem [báo cáo rollout](dev-backend-rollout.md).
Staging/production thực tế chưa triển khai; vẫn cần secret, origin và mạng riêng.

Áp dụng cho bảy service Java sau khi build và khởi động lại bằng artifact mới.
Không tự triển khai hoặc đổi secret của dịch vụ đang chạy. Profile `production`
(alias `prod`) và `staging` bật kiểm tra nghiêm ngặt; mặc định local vẫn dùng
cấu hình dev. Không trộn staging/production với dev/test/local hoặc với nhau.

## Secret bắt buộc, kiểm tra trước khi kết nối DB

`http-guard` là thư viện chung của Gateway và shared-kernel, không kéo cơ chế
đăng nhập Spring Security vào Gateway. EnvironmentPostProcessor chạy sau khi
đọc cấu hình, trước khởi tạo datasource/Flyway và listener HTTP.
Vai trò bảo mật được nhận diện theo executable service trên classpath;
đổi `spring.application.name` khi triển khai không làm mất limiter/secret guard.

| Service | Secret bắt buộc |
| --- | --- |
| Gateway | Redis password |
| Auth | JWT, password-reset secret riêng, DB password, Redis password |
| Catalog, Order | JWT, internal API key riêng, DB password, Redis password |
| Cart | JWT, internal API key riêng, Redis password |
| Customer, Notification | JWT, DB password, Redis password |

JWT/reset/internal tối thiểu32 ký tự; DB/Redis tối thiểu16. Chặn chuỗi rỗng,
placeholder, development default, whitespace/control hoặc lặp quá ít ký tự.
Reset/internal không được trùng JWT. Đây là kiểm tra cấu hình, không phải đo
entropy; hãy dùng secret ngẫu nhiên từ password/secret manager và tách từng
môi trường. JWT phải thống nhất giữa các service cùng môi trường, không dùng
chung với staging. Lỗi chỉ ghi tên cấu hình, không ghi giá trị secret.

DB hỗ trợ `<SERVICE>_DB_PASSWORD` riêng; dev vẫn fallback `POSTGRES_PASSWORD`
như trước. Không đổi password của volume đang có chỉ bằng sửa file env. Tạo
user/DB quyền hạn phù hợp và kế hoạch xoay secret riêng; đổi JWT sẽ ảnh hưởng
phiên hiện tại. SMTP/TLS email, Kafka ACL/TLS và quản lý quyền database chưa
được triển khai trong thay đổi này.

## CORS

`CORS_ALLOWED_ORIGINS` là danh sách origin chính xác, ví dụ
`https://admin.your-domain.tld,https://shop.your-domain.tld`. Không dùng `*`,
`null`, đường dẫn, query/fragment, credentials hoặc dấu `/` cuối. Staging/
production bắt buộc HTTPS và chặn localhost/emulator. Thiếu danh sách không
được tự rơi về dev. Dev chỉ cho `http://localhost:5173,http://127.0.0.1:5173`;
nếu dùng Flutter Web ở cổng khác phải khai báo origin rõ ràng.

Preflight chạy trước body/rate/auth/proxy. Origin không được phép nhận403 và
không chuyển upstream. Cho Authorization, Content-Type, Idempotency-Key;
expose Retry-After để giao diện xử lý429. Không bật credentials/cookie CORS.
App Android và request không có Origin vẫn hoạt động; CORS không thay thế
authentication/authorization hay firewall.

## Rate limit đăng nhập/đăng ký

| Cấu hình | Mặc định |
| --- | --- |
| AUTH_RATE_LOGIN_LIMIT / AUTH_RATE_LOGIN_WINDOW_SECONDS | 10 lần /60 giây/IP |
| AUTH_RATE_REGISTER_LIMIT / AUTH_RATE_REGISTER_WINDOW_SECONDS | 5 lần /600 giây/IP |
| AUTH_RATE_NAMESPACE | neora:http:v1; tự thêm dev/staging/production và service |
| AUTH_RATE_LIMIT_ENABLED | true; production/staging không cho tắt |

Đếm mọi POST login/register, kể cả thất bại hoặc thành công, trước controller.
Quota độc lập theo endpoint và Gateway/Auth, không cộng đôi cùng counter khi
request đi qua cả hai. Redis Lua nguyên tử dùng chung giữa các replica, TTL
tính từ lần đầu; request bị từ chối không kéo dài hạn khóa. Hết cửa sổ được thử
lại. Trả429 JSON `AUTH_RATE_LIMITED`, header Retry-After. Cửa sổ cố định có thể
cho burst ở ranh giới; đây không phải WAF hoặc chống DDoS toàn diện. Nhiều người
chung NAT dùng chung quota, cần điều chỉnh theo traffic thực tế.

Tạo user hàng loạt trong dev có thể gặp429. Script `seed-data.ps1` mặc định
tạo12 user nên cần backend QA riêng với register quota phù hợp trước khi chạy;
không tự tắt limiter hoặc retry mù trên dữ liệu chính. Runner integration có
database UUID riêng tắt limiter trong dev để tập trung nghiệm thu nghiệp vụ;
bộ test hardening riêng vẫn bật limiter thật. Production/staging luôn chặn tắt.

Redis lỗi trả503 `AUTH_LIMITER_UNAVAILABLE` cho login/register, Retry-After5;
không dùng counter RAM hoặc tự bỏ qua rate limit. Xem sản phẩm công khai,
refresh/logout không phụ thuộc bộ đếm này. Password-reset vẫn có cơ chế cooldown/
giới hạn challenge hiện có; không tuyên bố đã thêm rate limit mọi API Auth.

Redis cần password thật khi chạy strict profile; `REDIS_USERNAME` tùy ACL,
`REDIS_SSL_ENABLED` bật TLS khi hạ tầng hỗ trợ. Không cấu hình TLS=true vào
Redis local không TLS. Đặt Redis trong mạng riêng, giới hạn truy cập; Lua chỉ
thao tác một key để tương thích Redis Cluster. Không chia sẻ Redis staging với
production dù namespace đã tách. Prefix namespace riêng giúp vận hành, không
đưa email/password/token vào key hay log.

## Xác định IP phía sau proxy

`server.forward-headers-strategy=none` bắt buộc trong strict profile. Bộ lọc tự
đọc socket peer và chỉ dùng X-Forwarded-For khi peer nằm trong
`HTTP_TRUSTED_PROXIES` (IP/CIDR số, hỗ trợ IPv4/IPv6). Duyệt chuỗi từ phải qua
trái và dừng ở hop không tin cậy đầu tiên; header lỗi/quá dài rơi về socket.
Không cho trust toàn Internet `/0`; không resolve hostname do client cung cấp.

Cấu hình **riêng cho từng service**: Gateway tin IP reverse proxy/LB, Auth tin
IP Gateway. Gateway thay XFF bằng một IP đã xác minh, không relay header người
dùng. Nếu để trống, vẫn an toàn nhưng Auth có thể gom mọi người dùng qua Gateway
vào một quota. Không trust một subnet có máy client không kiểm soát. Reverse
proxy tại biên phải xóa/ghi đè header forwarding từ Internet; không công khai
cổng Auth hoặc các service nội bộ để bypass Gateway.

Ví dụ Nginx cùng máy với Gateway (đặt trong server HTTPS đã có certificate):

```nginx
location /api/ {
    client_max_body_size 10m;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-For $remote_addr;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_pass http://127.0.0.1:8080;
}
```

Gateway có thể trust `127.0.0.1,::1` **chỉ khi proxy thực sự ở đó**; Auth phải
trust đúng địa chỉ Gateway mà socket của nó nhìn thấy. Với container/LB khác,
điền IP/CIDR mạng riêng thực tế, không sao chép ví dụ loopback một cách máy móc.

## Giới hạn request

| Loại | Mặc định | Cấu hình |
| --- | --- | --- |
| Auth /api/v1/auth/** | 32KiB | HTTP_MAX_AUTH_BYTES |
| Body thông thường, kể cả API nội bộ | 1MiB | HTTP_MAX_REQUEST_BYTES |
| Media/catalog-images | 10MiB tổng body | HTTP_MAX_MEDIA_BYTES |
| Multipart tại Catalog/Customer | 8MiB/file,9MiB/request | spring.servlet.multipart.* |
| Header HTTP | 16KiB | server.max-http-request-header-size |

Reject Content-Length vượt hạn trước khi đọc body; nếu chunked/không biết độ
dài, đọc tối đa limit+1 rồi trả413, không chuyển upstream/controller. Body hợp
lệ giữ nguyên bytes, Content-Type và Idempotency-Key. Chặn compressed request
body bằng415; chỉ cho multipart ở endpoint ảnh. Multipart tại service dùng
giới hạn parser servlet riêng, vì getParts không đọc qua wrapper JSON; policy
chặn multipart không giới hạn hoặc lớn hơn media bound. Media bound tối thiểu
9MiB để giữ hợp đồng upload hiện có; các bound khác phải dương, tối đa32MiB.

Cần đặt giới hạn ở reverse proxy nữa để chặn sớm trên mạng; app filter không
thay thế giới hạn connection/traffic của hạ tầng. Tomcat có giới hạn drain body
2MiB và connection timeout10 giây mặc định; upload rất lớn có thể bị đóng kết
nối khi client tiếp tục gửi sau khi bị từ chối.

## Thiết lập và chạy

Template [.env.production.example](../.env.production.example) cố ý để secret
và origin trống, hostname là mẫu. File này không thể chạy production ngay.

```powershell
if (-not (Test-Path .env.production)) { Copy-Item .env.production.example .env.production }
```

Điền hạ tầng và secret riêng, cấp secret cho **từng service** qua secret manager/
container orchestrator hoặc biến môi trường process. File thật được Git ignore.
Java -jar không tự đọc dotenv. Khi thử thủ công bằng PowerShell, nạp file riêng
vào terminal riêng, không echo/Get-Content để hiển thị secret ra log/chat:

```powershell
Get-Content -LiteralPath .env.production | ForEach-Object {
    if ($_ -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') {
        [Environment]::SetEnvironmentVariable($matches[1], $matches[2].Trim(), 'Process')
    }
}
.\gradlew.bat bootJar
java -jar gateway-service/build/libs/gateway-service-0.1.0-SNAPSHOT.jar
```

Các service khác chạy bằng JAR tương ứng, trong mạng riêng. BootRun tự đọc
`.env` chỉ cho dev; strict profile bỏ nạp file này. Nếu profile strict được
kích hoạt gián tiếp sau khi dotenv dev đã nạp thì startup bị chặn, không dùng
secret local. Có thể tắt auto dotenv rõ ràng bằng `-PloadLocalEnv=false`.
Không chạy profile production vào database dev; phải provision DB/users trước.

## Kiểm thử

Unit và HTTP integration kiểm tra secret fail-fast, CORS/preflight trước proxy,
IP spoof/trusted chain, multipart/body fixed+chunked, quota/TTL/concurrency,
Redis lỗi và khả năng xem sản phẩm. Redis integration chỉ chạy khi có
`GUARD_REDIS_TEST_PORT` trỏ **instance QA riêng bind127.0.0.1**, không dùng
production. Database tests dùng database UUID riêng và tự xóa theo OID.

Chạy hạ tầng PostgreSQL dev trước, rồi dùng runner tạo Redis tạm trên cổng
loopback ngẫu nhiên, không volume. Runner kiểm tra không có suite bị skip,
khôi phục biến môi trường và chỉ dừng đúng container nó đã tạo:

```powershell
pwsh -File scripts/test-http-security.ps1
```

Runner dùng `AUTH_TEST_DB_*` nếu có; nếu không, đọc POSTGRES_PASSWORD local và
dùng PostgreSQL dev để tạo database UUID tạm. Cần quyền CREATE DATABASE; không
đưa credentials production vào runner. Không gọi API hoặc sửa bảng nghiệp vụ
của database chính. CI có thể cấp instance PostgreSQL và các biến test riêng.

Tham khảo [Spring Redis scripting](https://docs.spring.io/spring-data/redis/reference/redis/scripting.html)
và [Spring Boot proxy/filter](https://docs.spring.io/spring-boot/4.1/how-to/webserver.html).

## Kết quả nghiệm thu local

- 304 tests toàn backend đạt, không skip/fail; riêng runner bảo mật104 tests.
- HTTP thật qua Gateway và trực tiếp Auth: CORS,429/Retry-After,413 fixed/chunked,
  upload multipart, Redis lỗi503, public catalog và spoofed IP đều được kiểm tra.
- Redis thực: hai limiter chia sẻ chính xác quota khi40 request đồng thời và
  TTL hết hạn cho phép thử lại; namespace khác nhau giữa dev/staging/production.
- Cả7 JAR đã build riêng; thiếu secret trong production dừng trước DB/listener,
  kể cả khi đổi spring.application.name. Gateway QA production với cấu hình hợp
  lệ cho preflight HTTPS đã khai báo, từ chối origin lạ và localhost dev.
- BootRun production không đọc .env dev. Lượt bổ sung guard ban đầu chỉ build/
  kiểm thử riêng; lượt tiếp theo đã cập nhật7 service dev và nghiệm thu emulator
  theo báo cáo rollout, giữ nguyên secret/dữ liệu. Chưa triển khai production/staging thật.

Bằng chứng trong thư mục ignored `.local-runtime/production-hardening/` gồm
tổng hợp test, log build/runner, kiểm chứng JAR và health. Artifact JAR kiểm chứng
nằm riêng trong `artifacts/`, không ghi đè `*/build/libs` hiện tại. Không công
khai log/credentials/backup riêng; cung cấp secret thực qua cơ chế triển khai.
