# Portal quản trị · Phần 1

Màn hình đăng nhập và tra nhật ký ra vào, dùng API backend hiện có.

## Chạy

Khởi động PostgreSQL và backend theo [hướng dẫn backend](../backend/README.md). Sau đó:

```powershell
cd portal
npm ci
npm run dev
```

Mở `http://localhost:5173`. Vite chuyển tiếp `/api` đến backend ở `http://localhost:8080`. Tài khoản demo và cách tạo hai lượt vào/ra nằm trong hướng dẫn backend. Nếu đổi cổng backend, sửa địa chỉ proxy trong `vite.config.ts`.

Để kiểm tra bản build, chạy `npm run build`.

## Kiểm tra mốc tuần 1

1. Chạy trình tích hợp của backend trên cùng CSDL và ghi lại `cardId` cùng hai `eventId`.
2. Đăng nhập portal, nhập `cardId` vào bộ lọc và tra cứu.
3. Đối chiếu từng `eventId`, chiều, cổng và kết quả với đầu ra trình tích hợp.

Portal hiển thị giờ Việt Nam. Phiên đăng nhập nằm trong bộ nhớ tab, tải lại trang cần đăng nhập lại.
