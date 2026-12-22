# Lược đồ CSDL thẻ ra vào chung cư

Đằng phụ trách CSDL **PostgreSQL**. Backend sở hữu quyền ghi. Desktop và portal sử dụng [hợp đồng OpenAPI](./openapi.yaml). Lược đồ dưới đây là căn cứ để Đằng viết migration, Duy đồng bộ đúng mã lượt và Phúc đối chiếu nhật ký.

## Quan hệ giữa các bảng

```mermaid
erDiagram
    admins ||--o{ admin_sessions : "đăng nhập"
    admins ||--o{ cards : "cấp thẻ"
    admins ||--o{ admin_actions : "thực hiện"
    admins ||--o{ pin_unblock_requests : "yêu cầu"
    cards ||--o{ admin_actions : "được quản trị"
    cards ||--o{ pin_unblock_requests : "nhận lệnh"
    gates ||--o{ pin_unblock_requests : "chuyển lệnh"
    gates ||--o{ challenges : "xin thử thách"
    cards ||--o{ challenges : "ký thử thách"
    gates ||--o{ access_events : "ghi nhận"
    challenges o|--o| access_events : "kết thúc lượt"
```

Mỗi lượt vật lý có một `event_id` do desktop sinh. Một lượt có thể bị từ chối tại cổng trước khi có thử thách. Một thử thách cũng có thể hết hạn khi người dùng rút thẻ, trước khi có quyết định. Log giữ được cả mã thẻ lạ để portal hiển thị lý do từ chối.

## Quy ước lưu trữ

- Khóa kỹ thuật dùng `uuid`. Riêng `card_id` và `gate_id` dùng `varchar(32)` để giữ nguyên định danh trong thông điệp ký. Backend phân biệt hoa/thường và chỉ nhận ký tự ASCII theo hợp đồng. Trong DB dùng `snake_case`, trong JSON dùng `camelCase`.
- Mọi thời điểm dùng `timestamptz`, API trả UTC. Portal đổi sang giờ địa phương khi hiển thị. Trường bắt buộc mặc định là `NOT NULL`. Các trường tùy chọn ghi rõ bên dưới.
- Các khóa ngoại giữ lịch sử khi thẻ hoặc tài khoản ngừng hoạt động. Đổi trạng thái thẻ hoặc vô hiệu hóa tài khoản/cổng thay cho xóa bản ghi đã được tham chiếu.
- Năm trường hồ sơ cư dân và bộ đếm sai PIN thuộc applet. DB lưu định danh kỹ thuật, khóa **công khai** và trạng thái quản trị. Khóa riêng quản trị dùng để ký lệnh mở khóa được cấu hình riêng của dịch vụ ký.

## Từ điển dữ liệu

| Bảng | Trường chính | Ràng buộc |
| --- | --- | --- |
| `admins` | `admin_id uuid`, `username text`, `password_hash text`, `enabled boolean`, `created_at timestamptz` | PK `admin_id`. Tên đăng nhập duy nhất sau chuẩn hóa chữ thường. Lưu chuỗi băm mật khẩu bằng Argon2id kèm salt và tham số. Tài khoản trong bảng có vai trò quản trị. |
| `admin_sessions` | `token_hash bytea`, `admin_id uuid`, `issued_at`, `expires_at`, `revoked_at` tùy chọn | PK là SHA-256 của bearer token ngẫu nhiên. FK tới `admins`. Hết hạn sau thời điểm phát. Mỗi yêu cầu quản trị kiểm tra phiên còn hạn, chưa thu hồi và tài khoản còn hoạt động. |
| `gates` | `gate_id varchar(32)`, `display_name text`, `api_key_hash bytea`, `enabled boolean` | PK `gate_id`. SHA-256 của bí mật ngẫu nhiên `X-Gate-Key` là duy nhất, dài 32 byte. Khi nhận yêu cầu, backend suy ra cổng từ bí mật này. |
| `cards` | `card_id varchar(32)`, `algorithm text`, `public_key_spki bytea`, `key_fingerprint bytea`, `status text`, `issued_by uuid`, `issued_at`, `status_changed_at`, `last_unblock_seq bigint`, `floor smallint`, `room varchar(16)`, `member_no smallint` tùy chọn (cùng có hoặc cùng trống), `household_head boolean` | PK `card_id`. Mỗi người một thẻ; mã cư dân là `room` ghép `member_no`, duy nhất và không dùng lại; mỗi phòng tối đa một chủ hộ. Lưu thêm `resident_name varchar(96)` để ban quản lý tra cứu; số điện thoại và biển số chỉ nằm trên thẻ. Trạng thái `CANCELLED` là hủy vĩnh viễn. FK `issued_by → admins`. Khóa công khai nhận theo SPKI PEM, giải mã về DER chuẩn, kiểm tra là RSA từ 1024 bit hoặc ECDSA P-256, tính SHA-256 của DER làm fingerprint duy nhất. Thuật toán `RSA_SHA256` cho thẻ mới (từ migration V7), `ECDSA_P256_SHA256` cho thẻ cấp trước đó; thuật toán khai báo phải khớp loại khóa. Trạng thái `ACTIVE/LOCKED`. Số thứ tự lệnh ban đầu 0 và tối đa 4294967295. |
| `household_challenges` | `challenge_id uuid`, `head_card_id`, `action text`, `target_card_id` tùy chọn, `payload text`, `expires_at`, `used_at` tùy chọn | Thử thách để thẻ chủ hộ ký khi thêm thành viên (`ADD_MEMBER`) hoặc khóa thẻ thành viên (`LOCK_MEMBER`). Hạn 5 phút, dùng một lần. |
| `manual_opens` | `request_id uuid`, `card_id`, `gate_id`, `direction`, `reason`, `requested_by`, `requested_at`, `expires_at`, `opened_at` tùy chọn | Lệnh mở cửa khẩn cấp. Cổng nhận một lần trong 60 giây; lúc nhận mới ghi `access_events` với nguồn `MANAGER`, lý do `MANUAL_OPEN`. |
| `challenges` | `challenge_id uuid`, `event_id uuid`, `card_id`, `gate_id`, `direction text`, `nonce bytea`, `issued_at`, `expires_at`, `used_at` tùy chọn | PK `challenge_id`. Duy nhất `event_id` và `nonce`. FK tới `cards`, `gates`. Nonce 32 byte do backend sinh, API mã hóa base64url bỏ padding. Chiều `IN/OUT`. Hạn dùng bằng thời điểm phát cộng 60 giây. `used_at` ghi thời điểm chốt lượt, kể cả quyết định từ chối. |
| `access_events` | `event_id uuid`, `presented_card_id varchar(32)`, `gate_id`, `direction`, `challenge_id uuid` tùy chọn, `occurred_at`, `received_at`, `source text`, `result text`, `reason_code text`, `request_hash bytea` | PK `event_id`. FK tới `gates`. Mã thẻ xuất trình là ảnh chụp định danh để lưu được lượt thẻ chưa cấp. Nếu có `challenge_id`, dùng FK ghép `(challenge_id, event_id) → challenges(challenge_id, event_id)` để sự kiện chỉ tham chiếu thử thách đã cấp cho lượt đó. |
| `admin_actions` | `action_id uuid`, `admin_id`, `card_id`, `action text`, `before_status text` tùy chọn, `after_status text` tùy chọn, `unblock_request_id uuid` tùy chọn, `created_at` | PK `action_id`. FK tới `admins`, `cards`, `pin_unblock_requests`. Dùng `ISSUE_CARD`, `LOCK_CARD`, `UNLOCK_CARD`, `REQUEST_PIN_UNBLOCK`. Ghi cùng giao dịch với thay đổi. |
| `pin_unblock_requests` | `request_id uuid`, `card_id`, `target_gate_id`, `requested_by uuid`, `sequence bigint`, `status text`, `command_signature bytea`, `requested_at`, `receipt_signature bytea` và `completed_at` tùy chọn | PK `request_id`. FK tới `cards`, `gates`, `admins`. Duy nhất `(card_id, sequence)`. Trạng thái `PENDING/SUCCEEDED/FAILED`. Hai trường xác nhận để trống khi chờ, bắt buộc có khi hoàn tất. Chữ ký lưu byte DER, API dùng base64 chuẩn. |

### Ràng buộc quyết định và chỉ mục

| Quy tắc | Cách thể hiện trong PostgreSQL |
| --- | --- |
| Một lượt chỉ có một kết quả cuối | PK `access_events.event_id`. Thử thách có unique `(challenge_id, event_id)` để làm đích của FK ghép. Log chỉ thêm bản ghi, không sửa kết quả đã chốt. |
| Lượt được phép mở cửa | `result=ALLOW` chỉ hợp lệ khi `source=SERVER`, `reason_code=GRANTED` và có thử thách. Mỗi dòng `DENY` phải có lý do từ chối thuộc OpenAPI. Lượt báo từ `GATE` chỉ nhận kết quả `DENY` với lý do do cổng quan sát. |
| Phục vụ trang lịch sử | Chỉ mục `(occurred_at DESC, event_id DESC)`, `(presented_card_id, occurred_at DESC)` và `(gate_id, occurred_at DESC)`. Nếu nhiều lượt cùng thời điểm, dùng `event_id` để giữ thứ tự ổn định khi phân trang. |
| Tìm lệnh đang chờ | Chỉ mục duy nhất có điều kiện trên `card_id` khi `status=PENDING`. Chỉ mục `(target_gate_id, status, requested_at)` cho cổng lấy lệnh. |

## Logic giao dịch để triển khai

1. **Cấp thẻ.** Kiểm tra phiên quản trị, xác thực định dạng khóa, thêm thẻ và ghi lịch sử cấp phát trong một giao dịch. Nếu mã thẻ hoặc fingerprint đã thuộc bản ghi khác, trả xung đột. Chỉ sau commit mới thông báo cấp phát thành công.
2. **Phát thử thách.** Sau khi nhận diện cổng, backend khóa xử lý theo `event_id`. Với lượt mới, thẻ lạ hoặc bị khóa dẫn đến ghi `DENY` và trả 403. Thẻ hợp lệ được cấp thử thách gắn với mã thẻ, cổng và chiều. Khi gọi lại đúng cùng ngữ cảnh, thử thách còn hạn được trả như cũ, thử thách hết hạn được chốt `DENY/CHALLENGE_EXPIRED`. Xin cấp lại cho lượt đã chốt hoặc đổi ngữ cảnh nhận HTTP 409. Duy sinh mã mới khi bắt đầu lượt vật lý mới. Backend dùng cùng một cơ chế tuần tự hóa cho phát, xác minh và đồng bộ, ví dụ khóa tư vấn theo giao dịch của PostgreSQL với khóa dẫn xuất ổn định từ UUID.
3. **Xác minh và ghi log.** Khóa theo `event_id`, nhận diện cổng, đối chiếu mã lượt và dữ liệu đã ràng buộc. Khi xử lý lượt mới, khóa bản ghi thử thách và bản ghi thẻ, kiểm tra lại hạn dùng, trạng thái thẻ, xác minh chữ ký bằng khóa đã cấp. Đánh dấu thử thách đã dùng và ghi quyết định trong cùng giao dịch. Nếu portal khóa thẻ ngay trước bước kiểm tra trạng thái thì kết quả phải là `DENY`. Backend chỉ gửi quyết định cho desktop sau commit. Lỗi ghi DB giữ cửa đóng.
4. **Gửi lại và xung đột.** `request_hash` là SHA-256 của loại thao tác, định danh cổng đã xác thực và các trường nghiệp vụ được mã hóa có độ dài rõ ràng theo thứ tự cố định, bao gồm chữ ký đã giải mã với yêu cầu xác minh. Bỏ qua khoảng trắng, trật tự thuộc tính JSON và thời điểm nhận phía server. Với đồng bộ, desktop giữ nguyên cả thời điểm xảy ra của sự kiện gốc. Khi gửi lại cùng yêu cầu xác minh cho một `event_id` đã chốt, đọc kết quả cũ và trả `openDoor=false`. Gửi lại cùng yêu cầu đồng bộ chỉ xác nhận đã nhận. Nếu dữ liệu khác, trả HTTP 409, giữ nguyên dòng gốc. Khi nhận thử thách cũ cho lượt mới, từ chối và để trống FK thử thách nếu ghi log từ chối cho lượt mới này.
5. **Đồng bộ sự kiện tại cổng.** Chỉ cổng đã xác thực mới đồng bộ sự kiện mang định danh của chính cổng. Lượt bị từ chối do sai PIN có thể đã có thử thách. Khi gắn với thử thách đang chờ, phải khớp thẻ, cổng, chiều và mã lượt trước khi kết thúc thử thách đó. Gửi lại sau mất mạng không được thay quyết định đã ghi ở server. Giữ cả thời điểm quẹt và thời điểm nhận để phân biệt log đến muộn.
6. **Khóa/mở thẻ quản trị.** Khóa bản ghi thẻ, đổi trạng thái và ghi `admin_actions` trong một giao dịch. Đây cũng là bản ghi mà bước xác minh phải khóa khi đưa ra quyết định. Thao tác đổi trạng thái không tự đặt lại bộ đếm PIN của applet.
7. **Mở khóa PIN tại thẻ.** Khóa bản ghi thẻ, kiểm tra một yêu cầu đang chờ, tăng số thứ tự theo thẻ và tạo lệnh đã ký cùng log quản trị. Mỗi thẻ dùng dãy số 1…4294967295, không quay vòng. Cổng đích lấy lệnh, chuyển xuống thẻ và gửi biên nhận do thẻ ký. Backend kiểm tra chữ ký thẻ, mã yêu cầu, mã thẻ, số thứ tự, kết quả và danh tính cổng trước khi chốt `SUCCEEDED` hoặc `FAILED`. Gửi lại cùng biên nhận chỉ trả trạng thái đã chốt. Biên nhận mâu thuẫn bị từ chối. Các byte ký chính xác được quy định trong OpenAPI.

## Dữ liệu demo và đối chiếu

| Dữ liệu | Dùng để kiểm tra |
| --- | --- |
| Một quản trị viên thử nghiệm và hai cổng `GATE-01`, `GATE-02` | Mỗi cổng có khóa truy cập riêng. Kiểm tra quyền theo cổng bằng cách yêu cầu `GATE-02` chuyển lệnh mở khóa PIN thuộc `GATE-01`. Khóa cổng và bearer token sinh lúc cấu hình môi trường demo. |
| `DEMO-CARD-01` đang hoạt động, `DEMO-CARD-02` đang khóa | Đăng ký hai khóa công khai khác nhau, xác nhận thẻ hoạt động ký hợp lệ, thẻ khóa bị từ chối. |
| Hai lượt hợp lệ, một vào và một ra, cùng các lượt bị khóa, sai PIN và mất mạng | Portal lọc được chiều, thẻ, cổng, kết quả và thời gian. Gửi cùng một lượt mất mạng hai lần vẫn cho đúng một bản ghi. |
| Một yêu cầu mở khóa PIN đang chờ | Portal còn hiển thị đang chờ sau khi desktop đã lấy lệnh. Chỉ cập nhật kết quả sau khi backend xác minh biên nhận đã ký từ đúng thẻ. |
