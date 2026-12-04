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

## Chạy kiểm thử

```powershell
.\mvnw.cmd test
```
