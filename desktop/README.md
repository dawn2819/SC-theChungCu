# Desktop: sử dụng thẻ và quản lý thẻ

Cần JDK 17 trở lên, jCardSim (`applet\tools\build-jcardsim.ps1`) và JavaFX (tải một lần):

```powershell
.\desktop\tai-javafx.ps1
```

Bật backend trước (`backend\chay-local.ps1`), rồi chạy từ thư mục gốc của kho:

```powershell
.\desktop\run.ps1
```

Cửa sổ đầu tiên cho chọn một trong hai phần. `-App gate` mở thẳng Sử dụng thẻ, `-App desk` mở thẳng Quản lý thẻ.

- **Sử dụng thẻ:** danh sách thẻ đã cấp; **Mở hành động** mở cửa sổ riêng của thẻ để quét ở Cổng chính hoặc Cổng phụ, xem tên, đổi PIN. Mỗi cổng nhận một thẻ tại một thời điểm.
- **Quản lý thẻ:** một đầu đọc ở trên cùng. Đang cắm thẻ thì chỉ hiện bảng của thẻ đó; rút ra mới dùng được danh sách cư dân và tạo thẻ mới. PIN ban đầu của thẻ giả lập là `123456`.
- Thẻ giả lập **đã cấp** được lưu ở `%USERPROFILE%\.sc-thechungcu\sim-cards` (có cả khóa riêng, chỉ dùng cho giả lập). Thẻ trắng chưa cấp mất khi đóng ứng dụng.
- Lệnh mở cửa khẩn cấp chỉ được nhận khi ứng dụng desktop đang chạy; quá 60 giây thì hết hạn.
- Cấu hình qua biến môi trường `SC_API_URL`, `SC_GATE_KEY`, `SC_GATE2_KEY`; mặc định là bộ demo của backend.
