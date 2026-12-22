# Kế hoạch làm lại giao diện

Trạng thái: đã duyệt và làm xong ngày 11/12/2026. Mục 1 mô tả giao diện cũ. Chưa thử với đầu đọc và thẻ thật.

## 1. Hiện trạng

### Desktop (`desktop/src/vn/chungcu/desktop/DesktopApp.java`)

- Một cửa sổ gộp ba vai trò: quản trị cấp thẻ, cổng ra vào, cư dân đổi PIN.
- Dùng giao diện Swing mặc định (Metal), các ô nhập kéo giãn hết bề ngang, nhiều khoảng trống thừa.
- Lộ thuật ngữ kỹ thuật: `GET_INFO`, `POST /cards`, `X-Gate-Key`, `maCD`, `80 50`, Event ID.
- Địa chỉ API, mật khẩu admin và khóa cổng điền sẵn ngay trên màn hình.
- Nút bị mờ mà không cho biết phải làm gì trước. Kết quả báo bằng hộp thoại bật lên.
- Đăng nhập, đăng ký thẻ và đồng bộ ngoại tuyến gọi mạng trên luồng giao diện, nên có thể treo cửa sổ.
- Toàn bộ nằm trong một hàm `main` hơn 800 dòng.

### Web portal (`portal/src`)

- Thiếu chức năng đã phân công trong `phanCong.md`: khóa/mở khóa thẻ và tạo, theo dõi yêu cầu mở khóa PIN. Backend đã có API.
- Tiêu đề và khoảng cách chiếm gần nửa màn hình trước khi thấy dữ liệu.
- Ở bề ngang 800px, nút "Tra cứu" tràn khỏi khung lọc và bảng bị cắt.
- Hiện mã thô (`PIN_INVALID`, UUID). Không biết thẻ của ai, phòng nào.

## 2. Ý tưởng mới

Tách theo người dùng. Mỗi màn hình trả lời đúng một câu hỏi.

| Ứng dụng | Người dùng | Câu hỏi |
| --- | --- | --- |
| **Cổng** (desktop, toàn màn hình) | Cư dân | Tôi có được vào không? |
| **Quầy cấp thẻ** (desktop) | Lễ tân, quản lý | Cấp thẻ cho người này thế nào? |
| **Trang quản lý** (web) | Ban quản lý | Hôm nay có gì bất thường? |

### Cổng

Không tab, không form. Bốn trạng thái nối tiếp:

1. Chờ: "Đưa thẻ vào đầu đọc", đồng hồ, chọn chiều Vào/Ra bằng hai nút lớn.
2. Nhập PIN: sáu chấm và bàn phím số, đủ sáu số thì tự gửi.
3. Kết quả: nền xanh "Mời vào" hoặc nền đỏ kèm lý do bằng tiếng Việt và việc cần làm.
4. Tự về màn hình chờ sau vài giây.

Đổi PIN là một nút nhỏ ở màn hình chờ. Nhật ký APDU/HTTP, khóa cổng, địa chỉ API và nút giả lập nằm trong ngăn "Kỹ thuật" (F12), vẫn mở được khi demo cho giảng viên.

### Quầy cấp thẻ

Đăng nhập trước, sau đó là quy trình bốn bước: cắm thẻ → nhập thông tin cư dân → đặt PIN → xác nhận (ghi thẻ và đăng ký lên hệ thống trong một lần bấm). Lỗi hiện ngay tại bước đang làm.

### Trang quản lý

Thanh bên gồm ba mục:

- **Tổng quan:** số lượt hôm nay, số lượt bị từ chối, thẻ đang bị khóa PIN, các lượt mới nhất tự cập nhật.
- **Thẻ:** bảng có tìm kiếm; bấm một thẻ mở ngăn chi tiết với Khóa, Mở khóa, Mở khóa PIN và tiến trình yêu cầu.
- **Nhật ký:** lọc nhanh (Hôm nay, 7 ngày, Chỉ từ chối), lý do bằng tiếng Việt, mã lượt chỉ hiện khi bấm vào dòng.

### Hệ thiết kế chung

Một bộ màu (nền trung tính, một màu nhấn xanh đậm, xanh/đỏ/vàng chỉ dùng cho trạng thái), một phông không chân hỗ trợ tiếng Việt, khoảng cách theo bội số 4px, cùng một cách gọi tên ở cả ba ứng dụng.

## 3. Công nghệ

- Desktop: viết lại bằng **JavaFX + CSS**, đúng quyết định đã ghi trong `phanCong.md`. Giữ nguyên `SmartCardService`, các lớp transport, `BackendApiClient`, `OfflineSyncManager`. Cần tải thêm thư viện OpenJFX.
- Web: giữ React + TypeScript, tách `main.tsx` thành các trang và thành phần.
- Phương án khác: chuyển cả giao diện desktop sang web, Java chỉ làm cầu nối thẻ ở localhost. Đẹp nhanh hơn nhưng phải bảo vệ cầu nối đó và đổi quyết định công nghệ của nhóm.

## 4. Các bước

| # | Việc | Xong khi |
| --- | --- | --- |
| 1 | Chốt hệ thiết kế, dựng khung JavaFX | Cửa sổ mẫu chạy với CSS chung |
| 2 | Màn hình Cổng | Quẹt vào/ra, sai PIN, khóa PIN, mất mạng đều đúng như bản cũ |
| 3 | Quầy cấp thẻ và đổi PIN | Cấp một thẻ mới rồi quẹt được ở cổng |
| 4 | Portal: bố cục mới, trang Thẻ có khóa/mở khóa | Khóa trên web có hiệu lực ở lượt quẹt kế tiếp |
| 5 | Portal: Tổng quan và Nhật ký | Không tràn ở 800px và trên điện thoại |
| 6 | Chạy lại bảng nghiệm thu trong `phanCong.md` | Đủ 6 ca |

Giữ `DesktopApp` cũ cho đến khi bước 3 đạt.

## 5. Cần quyết định

- **Lưu họ tên và số phòng ở backend khi cấp thẻ?** Hiện hồ sơ chỉ nằm mã hóa trên thẻ nên web chỉ hiện được mã thẻ. Nếu lưu, web dễ đọc hơn hẳn nhưng phải thêm cột CSDL, sửa API và chấp nhận dữ liệu cá nhân nằm trên máy chủ. Đề xuất: lưu đúng hai trường này.
- **Phối hợp nhóm:** `phanCong.md` giao desktop cho Hà Phương Duy, portal cho Tạ Đức Phúc, backend cho Vũ Văn Đằng. Nên báo họ trước khi viết lại.

## Điều chỉnh sau khi dùng thử (11/12/2026)

- Quầy dùng thanh menu bên trái: Cấp thẻ mới, Danh sách cư dân, Thẻ đang cắm, Chủ hộ khóa thẻ, Đầu đọc thẻ.
- Chỉ được có một thẻ giả lập chưa cấp; muốn tạo thẻ khác phải cấp hoặc xóa thẻ đó.
- Mỗi người một thẻ, mã cư dân đánh theo phòng (1204-01, 1204-02). Người đầu tiên của phòng là chủ hộ.
- Chủ hộ duyệt thẻ mới và khóa thẻ thành viên bằng thẻ + PIN; máy chủ kiểm chữ ký.
- Thay quyết định lưu họ tên ở máy chủ: họ tên chỉ nằm trên thẻ, chỉ hiện ở Quầy khi chủ thẻ nhập PIN.

## Theo yTuongTongQuat.md (đợt 1)

- Cổng một khe được thay bằng phần **Sử dụng thẻ**: mỗi thẻ một cửa sổ, hai cổng, cổng bận thì báo bận.
- **Quản lý thẻ**: một đầu đọc, một bảng cho đúng thẻ đang cắm; mở cửa khẩn cấp, xóa trắng, hủy vĩnh viễn.
- Máy chủ lưu lại họ tên chủ thẻ để web tra cứu. Quầy vẫn che cho tới khi chủ thẻ nhập PIN.
- Chưa làm: quyền theo điểm (thang máy, khu vực hạn chế), trạng thái chờ ghi và yêu cầu sửa hồ sơ, nhiều lý do khóa và khóa khi quét trùng, đặt lại PIN mặc định, ba chế độ nhật ký, xuất nhật ký.
