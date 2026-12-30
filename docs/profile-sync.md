# Đồng bộ hồ sơ người dùng

## Hợp đồng API

`GET /api/v1/me` và `PUT /api/v1/me` dùng tài khoản từ access token.
Client không chọn người dùng bằng `id` trong body. Phản hồi hồ sơ và trường
`user` trong đăng nhập/refresh có thêm hai trường nullable:

| Trường | Giá trị |
| --- | --- |
| `birthday` | Ngày ISO `YYYY-MM-DD`, ví dụ `2000-02-29`, hoặc `null` |
| `gender` | `FEMALE`, `MALE`, `OTHER`, hoặc `null` |

Ví dụ cập nhật:

```http
PUT /api/v1/me
Content-Type: application/json
Authorization: Bearer <access-token>

{"fullName":"Nguyen A","phone":null,"birthday":"2000-02-29","gender":"FEMALE"}
```

`fullName` vẫn bắt buộc, tối đa 100 ký tự; `phone` tối đa 20 ký tự.
Hai trường mới phân biệt **không gửi** (giữ giá trị cũ, tương thích client cũ)
với **gửi null** (xóa riêng trường đó). Ngày phải tồn tại trên lịch và không
ở tương lai; giới tính phải thuộc enum. JSON/ngày/enum sai trả HTTP 400,
không thay đổi hồ sơ và không bị hiểu thành hết phiên đăng nhập.

SQL cập nhật chỉ sửa hồ sơ của principal hiện tại. Không ghi lại mật khẩu,
role, security version hay refresh session. Dữ liệu ngày sinh/giới tính cũ
trên thiết bị không có chủ sở hữu xác định sẽ không tự nhập lên tài khoản.

## Migration và triển khai

Flyway `V10__customer_profile_details.sql` thêm hai cột nullable và CHECK vào
`account.users`. Tài khoản cũ khởi đầu với hai giá trị null, không backfill.
Không cần reset database hoặc đăng xuất người dùng. Khi triển khai, cập nhật
Auth service trước để Flyway áp dụng V10, sau đó mới phát hành Flutter mới.
Các service khác dùng shared-kernel nhận thêm xử lý lỗi JSON HTTP 400.

Nghiệm thu này chỉ dùng database và app QA riêng. V10 **chưa được áp dụng
vào database thường**; service và APK thường chưa được cập nhật. Không chạy
SQL thủ công hay khôi phục token cũ để triển khai thay đổi này.

## Nghiệm thu đã thực hiện

- Backend: 332 test / 75 suite, không skip/fail; Checkstyle và build 7 JAR đạt,
  dùng PostgreSQL/Redis kiểm thử riêng. Có 7 test HTTP/PostgreSQL mới cho
  lưu/đọc, nullable/omitted, validation, phân quyền và bảo toàn thông tin phiên.
- Flutter: 483 unit/widget test đạt; analyzer sạch; 9 guard của native runner đạt.
- Emulator: app `.e2e` dùng backend QA 7 service. Tài khoản A/B lưu ngày sinh,
  giới tính riêng qua form thật, đổi qua lại và đọc từ client khác đúng dữ liệu.
  Force-stop rồi mở lại cùng APK giữ UID, khôi phục đăng nhập và hồ sơ đúng.
- Fixture ví/xu, giao dịch và dữ liệu local cũ không đổi qua cả hai lần chạy.
  App QA được gỡ và stack/container QA được dọn sau nghiệm thu.
- Đối chiếu app thường: package/UID/lần cài/file local/ví/xu không đổi;
  68 bảng nghiệp vụ, giỏ hàng, mọi phiên gốc, 7 process/health, `.env` và
  các APK build sẵn đều giữ nguyên.

Bằng chứng riêng tư nằm trong `.local-runtime/profile-sync/`, chọn lần chạy
bằng `current.txt`; không đưa credential, log thô, APK hay snapshot lên Git.
Các kết quả trên là nghiệm thu local trước khi xuất bản mã. Kết quả GitHub
Actions cần đối chiếu riêng theo đúng SHA commit; push không triển khai runtime.
