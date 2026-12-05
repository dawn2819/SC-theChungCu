# Backend — Hệ thống thẻ ra vào chung cư

Backend Java 17 / Spring Boot 3 / PostgreSQL triển khai theo [đặc tả OpenAPI](../docs/openapi.yaml), [lược đồ CSDL](../docs/luocDoCSDL.md) và [giao tiếp thẻ](../docs/giaoTiepThe.md).

## Yêu cầu môi trường

- **JDK 17** (`JAVA_HOME` trỏ tới JDK 17; Maven Wrapper `./mvnw` hoặc `.\mvnw.cmd` đã kèm sẵn).
- **PostgreSQL 16** (chạy qua Docker Compose hoặc PostgreSQL cài cục bộ).

## Chạy nhanh cục bộ

1. Khởi động PostgreSQL bằng Docker:
   ```powershell
   cd backend
   docker compose up -d
   ```

2. Chạy ứng dụng Spring Boot (Flyway tự động chạy migration `V1__init_schema.sql` và nạp seed demo khi `APP_DEMO_SEED_ENABLED=true`):
   ```powershell
   .\mvnw.cmd spring-boot:run
   ```

API lắng nghe mặc định ở `http://localhost:8080/api/v1`.

## Tài khoản và dữ liệu demo mặc định (`app.demo-seed.enabled=true`)

Xem [`.env.example`](./.env.example) để tùy chỉnh qua biến môi trường hoặc tệp `.env` (không commit `.env` hay khóa riêng lên Git).

- **Quản trị viên:** `admin-demo` / mật khẩu mặc định `DemoAdmin@2026` (ghi đè qua `APP_DEMO_ADMIN_PASSWORD`).
- **Hai cổng:**
  - `GATE-01`: `X-Gate-Key` mặc định `demo-gate-01-secret-key-32-bytes!`
  - `GATE-02`: `X-Gate-Key` mặc định `demo-gate-02-secret-key-32-bytes!`
- **Hai thẻ mẫu:** `DEMO-CARD-01` (`ACTIVE`) và `DEMO-CARD-02` (`LOCKED`).
- **Khóa ký lệnh mở khóa PIN (`SC1-UNBLOCK`):** cấu hình PKCS#8 PEM qua `APP_MANAGEMENT_PRIVATE_KEY_PEM`. Nếu để trống ở môi trường dev, hệ thống tự sinh cặp khóa P-256 tạm trong RAM và in khóa công khai SPKI PEM ra log lúc khởi động để nạp vào applet.

Tại trạm cấp thẻ, đăng nhập quản trị rồi gọi `GET /api/v1/cards/management-public-key` với Bearer token. Dùng khóa `publicKeyPem` trả về để cá nhân hóa applet trước khi bàn giao thẻ. Khi cấu hình `APP_MANAGEMENT_PRIVATE_KEY_PEM`, API tự dẫn xuất khóa công khai tương ứng. Với khóa dev sinh tạm, cần cấp lại khóa cho thẻ sau mỗi lần backend khởi động lại nếu muốn thử chức năng mở khóa PIN.

Kịch bản tích hợp cũng thử nhập sai PIN ba lần, lấy lệnh mở khóa từ đúng cổng, chuyển lệnh xuống applet và gửi biên nhận có chữ ký về API. Ngày 05/12/2026, kịch bản này đạt trên jCardSim với PostgreSQL 16. Desktop của Duy cần gọi API khóa công khai khi cá nhân hóa thẻ để chạy cùng luồng trên giao diện.

## Chạy kiểm thử

```powershell
.\mvnw.cmd test
```

Với Docker, bộ test chạy trên PostgreSQL tạm qua Testcontainers. Để chọn PostgreSQL cục bộ, truyền các thuộc tính JVM `test.db.url`, `test.db.user` và `test.db.password`. Tài khoản test cần quyền tạo schema. Mỗi lần chạy dùng một schema riêng và dọn schema đó khi kết thúc.

## Quẹt vào/ra với applet của Tấn

Chạy backend theo mục trên. Trong cửa sổ PowerShell thứ hai, đặt `JAVA_HOME` tới JDK 17 và mở thư mục gốc của kho trên nhánh Đằng. Nếu đã có thư mục applet cùng bản jCardSim đã dựng, chuyển thẳng đến lệnh cuối và truyền đường dẫn thư mục đó. Để dựng từ đầu với phiên bản đã tích hợp, dùng các lệnh sau.

```powershell
git fetch origin
git worktree add --detach ../SC-applet-demo c3b1dca
Push-Location ../SC-applet-demo/applet
.\tools\build-jcardsim.ps1
Pop-Location
.\backend\integration\run.ps1 -AppletDir ../SC-applet-demo/applet -ApiBase http://localhost:8080/api/v1
```

Trình chạy dùng tài khoản demo và khóa thiết bị của `GATE-01`. Nếu backend đã đổi cấu hình, đặt `APP_DEMO_ADMIN_USERNAME`, `APP_DEMO_ADMIN_PASSWORD` và `APP_DEMO_GATE1_KEY` tương ứng trong cửa sổ chạy thử. Mỗi lần chạy sẽ đăng ký một thẻ `SIM-…` mới vào CSDL demo.

Trình chạy yêu cầu API phát thử thách mới cho từng chiều, thử ký trước khi nhập PIN để kiểm tra thẻ từ chối, rồi xác thực PIN và ký trên applet. Mỗi chữ ký được gửi hai lần. Lần đầu phải cho phép mở, lần gửi lại phải trả `openDoor=false`. Cuối cùng trình chạy truy vấn nhật ký theo mã thẻ và đối chiếu đúng hai `eventId` với hai chiều. Duy có thể dùng luồng này để nối đầu đọc. Phúc dùng mã thẻ và hai mã lượt in ra để tra trên portal khi dùng chung CSDL.

Lần chạy đối chiếu ngày 04/12/2026 dùng applet tại `c3b1dca`, JDK 17, jCardSim và PostgreSQL 16 tạm. Với thẻ `SIM-cc1ca166-63ff-4c37`, API và truy vấn trực tiếp CSDL đều cho đúng hai bản ghi:

| Chiều | eventId | Quyết định | Gửi lại |
| --- | --- | --- | --- |
| IN | `f706f306-1006-4598-979f-9b1831b1ed9f` | ALLOW / GRANTED | openDoor=false |
| OUT | `8f1cbb19-4076-411f-8170-33bbb53a6cc0` | ALLOW / GRANTED | openDoor=false |

Phép thử bao phủ từ APDU trên giả lập đến nhật ký qua HTTP. Chạy lại để có mã lượt trên môi trường của nhóm. Mốc desktop, đầu đọc và hiển thị portal cần một lần nghiệm thu chung riêng.
