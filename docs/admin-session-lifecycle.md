# Phiên đăng nhập admin: refresh, giữ form và logout

Đã áp dụng tại checkout React `D:/app/srcvscode/ecommerce_admin`; dùng các API
Auth hiện có qua Gateway. Không migration, đổi thuật toán/TTL token, đổi quyền
hay thay JAR backend. Backend chỉ bổ sung kiểm thử HTTP/PostgreSQL.

## Hành vi giao diện

- Login đọc đủ access/refresh/expiry/user từ `/auth/login`, kiểm tra role ADMIN
  và actor/scope thật qua `/admin/access` trước khi mở workspace. Login bị hủy,
  stale hoặc không có quyền thì thu hồi refresh đã nhận khi có thể.
- Token pair lưu trong `sessionStorage` của tab, không localStorage, không ghi
  mật khẩu hoặc body form. Phiên access-only cũ vẫn đọc được; sau `/admin/access`
  biết actor/scope có thể giữ form để đăng nhập lại khi token cũ hết hạn.
- `useAdminSession` trả khóa phiên giao diện ổn định, không phải Bearer để gửi
  trực tiếp. Mọi API riêng đi qua `adminHttp` để lấy access token hiện hành.
  Refresh đổi token mà không đổi khóa/remount editor hay xóa receipt.
- Trước hết hạn30 giây, khi tab focus gần hết hạn, hoặc khi API trả401, tự
  làm mới qua `/auth/refresh`. Nhiều request cùng chờ chỉ dùng một refresh.
  Lỗi mạng/5xx giữ form và có nút thử lại;403 không tự refresh.
- Sau401 rõ ràng, request được thử lại tối đa một lần với access mới, nguyên
  method/body/idempotency-key. Không tự retry ghi khi mất mạng/5xx hoặc khi
  đăng nhập lại. Body stream không replay tự động. Khi cần, dùng receipt hiện
  có để tra kết quả trước gửi lại; không tự tạo mã mới.
- Refresh hết hạn/bị thu hồi/response không hợp lệ: che và inert workspace,
  dừng request cũ, hiện đăng nhập lại. Form chỉ giữ trong RAM của tab. Cùng
  actor **và scope** thì tiếp tục form; tài khoản/quyền khác thì bỏ subtree cũ.
  Escape/Ctrl+K không được đóng editor phía sau lúc reauth. Reload/đóng tab
  không có cơ chế phục hồi body form; chỉ mã receipt đã có được lưu.
- Logout xóa phiên local và tháo dữ liệu riêng ngay, hủy request/blob theo các
  cleanup hiện có, gọi `/auth/logout` với refresh mới nhất. Nếu đang rotate,
  token trả muộn được thu hồi và không thể đăng nhập ngược trở lại. Nếu server
  chưa xác nhận, giữ danh sách token chờ revoke trong sessionStorage và báo
  rõ ở trang login, có nút thử lại. Không hiển thị thành công giả khi offline.
- Epoch/session guards chặn response cũ, callback cũ và login trả muộn ghi vào
  phiên khác. Một waiter abort không hủy shared refresh của request khác.

## Hợp đồng logout và giới hạn

**Logout hiện thu hồi refresh token của phiên/tab**, không tăng security_version
toàn tài khoản và không đăng xuất thiết bị khác. Access JWT đã cấp vẫn theo TTL
backend hiện hành; UI xóa nó ngay, nhưng API có thể chấp nhận bản JWT đã giữ ở
nơi khác đến hết hạn. Đây là hợp đồng có sẵn được test rõ, không khẳng định
logout đã vô hiệu tức thời mọi access JWT. Nếu yêu cầu thu hồi access theo từng
thiết bị ngay lập tức, cần thêm session-ID và kiểm tra/revoke tương ứng phía
server trong một phạm vi riêng. Reset mật khẩu/thu hồi staff vẫn dùng version
và revoke-all đã có, không giảm các bảo vệ đó.

Nếu đóng tab khi server chưa xác nhận logout, hàng đợi tab cũng mất; không hứa
thu hồi khi offline vô thời hạn. Không cất refresh ở localStorage để đổi lấy
retry sau đóng tab. Chống XSS/BFF/cookie HttpOnly và CSP thuộc phạm vi triển
khai tiếp theo, không mô tả sessionStorage là chống XSS.

Tham chiếu thiết kế: giữ rotation của backend theo
[RFC9700 §4.14](https://www.rfc-editor.org/rfc/rfc9700.html#section-4.14),
quản lý abort/retry theo
[Fetch API](https://developer.mozilla.org/en-US/docs/Web/API/Fetch_API/Using_Fetch).
Đây là ứng dụng API Auth hiện có, không tuyên bố triển khai toàn bộ OAuth/OIDC.

## Kiểm chứng

- **131 React/API/workflow tests đạt**, tăng26 ca từ105. Bao gồm concurrency401,
  retry đúngbody/key, không retry network/5xx/403, second401 không loop, aborted
  waiter, late response/token/login/logout, queue thu hồi lại, actor/scope đổi,
  legacy token, malformed refresh, background timer và editor sản phẩm thật.
- **37 Auth tests đạt,0 skip/fail**, PostgreSQL disposable DB. Ca HTTP mới:
  rotate→logout204→logout lại204→refresh401; token trước rotation401; session
  khác vẫn refresh được, security_version không đổi và access JWT giữ hợp đồngTTL.
- TypeScript, ESLint, build production và diff check đạt. Build có cảnh báo
  chunk chính khoảng504kB; không làm fail và chưa xử lý tối ưu bundle ở task này.
- Smoke Gateway main bằng QA **CUSTOMER** có sẵn: login/rotation/logout/replay
  rejection và other-session isolation đạt; `/admin/access`403;7healthUP và
  admin5173 HTTP200. Thu hồi mọi refresh QA mới. Hash mọi dòng account.users
  trước/sau giữ nguyên. Không dùng/trích token OWNER hoặc đổi quyền QA.
- Form/admin scope behavior kiểm chứng bằng React test và Auth thật cô lập;
  không tuyên bố đã đăng nhập/đăng xuất phiên OWNER trên trình duyệt người dùng.
  Backend/Admin khác và Flutter runtime không thay ở lượt này.

Các path chính: `src/api/adminSession.ts`, `adminHttp.ts`, `adminOrders.ts`,
`hooks/useAdminSession.ts`, `auth/AdminAccessProvider.tsx`, `App.tsx`,
`components/admin/{AdminSessionBoundary,AdminSignIn,AdminPage}`, logout returns;
tests `AdminSession.test.ts`, `AdminSessionUi.test.tsx` và fixture login hiện có.

Bằng chứng local ignored `.local-runtime/admin-session/`: `manifest.json`,
`tests-final.log`, `lint-final.log`, `build-final.log`, `auth-tests.log`,
`smoke-results.json`, `account-preservation.json`. Không chứa token main trong
báo cáo; không chia sẻ .env/fixture credentials/token pair hoặc sessionStorage.
