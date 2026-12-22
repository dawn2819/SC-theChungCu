# Portal quản trị

Ba trang: Tổng quan (số liệu hôm nay, thẻ cần xử lý), Thẻ (tìm theo tên, phòng; khóa, mở khóa, mở khóa PIN) và Nhật ký.

## Chạy

Khởi động PostgreSQL và backend theo [hướng dẫn backend](../backend/README.md). Sau đó:

```powershell
cd portal
npm ci
npm run dev
```

Mở `http://localhost:5173`. Vite chuyển tiếp `/api` đến backend ở `http://localhost:8080`. Tài khoản demo và cách tạo hai lượt vào/ra nằm trong hướng dẫn backend. Nếu backend chạy trên cổng khác, đặt biến môi trường `PORTAL_BACKEND_URL` trước khi chạy `npm run dev`.

Để kiểm tra bản build, chạy `npm run build`.

## Kiểm tra mốc tuần 1

1. Chạy trình tích hợp của backend trên cùng CSDL và ghi lại `cardId` cùng hai `eventId`.
2. Đăng nhập portal, vào trang Nhật ký và nhập đầy đủ `cardId` vào ô Mã thẻ.
3. Đối chiếu từng `eventId`, chiều, cổng và kết quả với đầu ra trình tích hợp.

Portal hiển thị giờ Việt Nam. Bộ lọc thời gian nhận giờ Việt Nam và gửi UTC tới backend. Mốc bắt đầu được tính trong khoảng, mốc kết thúc nằm ngoài khoảng. Phiên đăng nhập nằm trong bộ nhớ tab, tải lại trang cần đăng nhập lại.
