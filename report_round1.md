# Báo cáo vòng 1 — Dự án thẻ ra vào chung cư

Ngày 04/12/2026 (UTC+7), **applet của Tấn và backend của Đằng đã được hợp nhất trên `main`**. Biên bản chạy trên giả lập ghi nhận hai lượt vào/ra qua API, mỗi lượt có một bản ghi riêng trong PostgreSQL. Để chốt mốc tuần 1, Duy còn cần trình diễn desktop nhận thẻ và Phúc cần hiển thị một sự kiện mẫu trên portal. [Commit hợp nhất](https://github.com/dawn2819/SC-theChungCu/commit/2acd51bce8864b810fd560575a10bf426df719cb) · [Kết quả chạy và hai mã sự kiện](https://github.com/dawn2819/SC-theChungCu/blob/2acd51bce8864b810fd560575a10bf426df719cb/backend/README.md) · [Mốc bàn giao của nhóm](https://github.com/dawn2819/SC-theChungCu/blob/36bfe091e600e63858a5d906ac2e7f3d6304af47/phanCong.md)

## Các nhánh tại lần kiểm tra trước khi hợp nhất

GitHub có **3 nhánh** tại thời điểm kiểm tra. Hai nhánh cá nhân đều chứa commit mới nhất của `main`. Bảng ghi nhận phần việc đã đẩy lên kho. [Danh sách nhánh](https://github.com/dawn2819/SC-theChungCu/branches) · [Phân công thành viên](https://github.com/dawn2819/SC-theChungCu/blob/36bfe091e600e63858a5d906ac2e7f3d6304af47/group.md)

| Nhánh | Commit cuối | Kết quả đối chiếu |
| --- | --- | --- |
| `main` | [`36bfe09`](https://github.com/dawn2819/SC-theChungCu/tree/36bfe091e600e63858a5d906ac2e7f3d6304af47) | Có phân công, kế hoạch, hướng dẫn Git, đặc tả OpenAPI, lược đồ CSDL và giao thức thẻ. Chưa có mã ứng dụng trên nhánh chính. |
| `tv/nguyen-dinh-tan` | [`c3b1dca`](https://github.com/dawn2819/SC-theChungCu/tree/c3b1dca2274cddabe95adf4da2213bc2b901b018/applet) | Đi trước `main` 2 commit. Có applet Java Card xử lý PIN, mã hóa hồ sơ, ký lượt quẹt và nhận lệnh mở khóa PIN. Có bảng APDU, bộ kiểm thử giả lập và mẫu chữ ký tuần 1. Chưa có PR. |
| `tv/vu-van-dang` | [`546f584`](https://github.com/dawn2819/SC-theChungCu/tree/546f5841850e43ea4b7c90e73f6613e8172ffe56/backend) | Đi trước `main` 1 commit. Có backend Spring Boot, migration PostgreSQL, dữ liệu demo và API cấp thẻ, xác minh lượt quẹt, tra nhật ký, khóa thẻ và mở khóa PIN. [PR #1](https://github.com/dawn2819/SC-theChungCu/pull/1) đang mở vào `main`. |
| `tv/ha-phuong-duy` (dự kiến) | — | Chưa thấy nhánh hoặc mã desktop trên ba nhánh đã kiểm tra. Chưa xác nhận được thao tác nhận thẻ qua đầu đọc. |
| `tv/ta-duc-phuc` (dự kiến) | — | Chưa thấy nhánh hoặc mã portal trên ba nhánh đã kiểm tra. Kế hoạch chung đã nêu các ca nghiệm thu, nhưng chưa có kết quả chạy qua giao diện web. |

## Kiểm thử và mức độ tích hợp

| Phép kiểm tra | Kết quả tại vòng 1 |
| --- | --- |
| Applet trên giả lập | Đã dựng lại jCardSim 3.0.5 theo nhánh của Tấn và chạy `applet/test.bat` bằng JDK 17. **235 kiểm tra đạt, 0 lỗi**, gồm khóa sau ba lần sai PIN, quyền ký một lần, đổi PIN vẫn đọc được hồ sơ và xác minh biên nhận mở khóa. Chưa có kết quả trên thẻ thật. [Bộ kiểm thử applet](https://github.com/dawn2819/SC-theChungCu/blob/c3b1dca2274cddabe95adf4da2213bc2b901b018/applet/test/vn/chungcu/smartcard/applet/AppletTest.java) |
| Backend và CSDL | Đã chạy Maven Wrapper với JDK 17 và PostgreSQL 16 qua Testcontainers. **10/10 ca đạt**, gồm 6 ca tích hợp và 4 ca mật mã. Các ca tích hợp bao phủ cấp thẻ, phân quyền, quyết định vào/ra, xử lý yêu cầu gửi lại và biên nhận mở khóa PIN. [Kiểm thử tích hợp](https://github.com/dawn2819/SC-theChungCu/blob/546f5841850e43ea4b7c90e73f6613e8172ffe56/backend/src/test/java/vn/chungcu/smartcard/AccessBackendIntegrationTest.java) · [Kiểm thử mật mã](https://github.com/dawn2819/SC-theChungCu/blob/546f5841850e43ea4b7c90e73f6613e8172ffe56/backend/src/test/java/vn/chungcu/smartcard/crypto/EcKeyServiceTest.java) |
| Chữ ký giữa hai nhánh | Đã gọi trực tiếp `EcKeyService.parseSpkiPem` và `verifyDerSignature` của backend với khóa công khai và chữ ký trong mẫu của Tấn. Thông điệp gốc chiều `IN` trả về `true`. Khi đổi sang `OUT` và giữ nguyên chữ ký, kết quả là `false`. Phép thử xác nhận hai phần thống nhất định dạng ký. [Mẫu đầu vào](https://github.com/dawn2819/SC-theChungCu/blob/c3b1dca2274cddabe95adf4da2213bc2b901b018/applet/mau/mauTuan1.json) · [Hàm xác minh](https://github.com/dawn2819/SC-theChungCu/blob/546f5841850e43ea4b7c90e73f6613e8172ffe56/backend/src/main/java/vn/chungcu/smartcard/crypto/EcKeyService.java) |
| Quẹt thẻ từ đầu đọc đến portal | Chưa có lần chạy xuyên suốt được ghi nhận trên Git. Mốc tuần 2 còn cần hai lượt `IN` và `OUT`, mỗi lượt nhập PIN riêng, nhận quyết định mở cửa và đối chiếu đúng hai mã sự kiện trên portal. |

## Việc cần chốt sau khi hợp nhất

1. **Tấn và Đằng** bàn giao cho Duy và Phúc trình chạy tích hợp đã có trên `main`. Trình chạy cấp thẻ giả lập với mã mới, xin thử thách cho từng lượt và in hai `eventId` để đối chiếu trên môi trường chung. [Trình chạy tích hợp](https://github.com/dawn2819/SC-theChungCu/tree/2acd51bce8864b810fd560575a10bf426df719cb/backend/integration)
2. **Duy** đưa bản desktop đầu tiên lên nhánh, ghi rõ đầu đọc hoặc giả lập sử dụng và bàn giao một lượt có mã thẻ, chiều quẹt, `eventId` và quyết định từ backend.
3. **Phúc** đưa bản portal đầu tiên lên nhánh, hiển thị một sự kiện mẫu để chốt mốc tuần 1. Khi desktop gửi được cả lượt vào và lượt ra, đối chiếu hai `eventId` trên web với nhật ký backend để nghiệm thu mốc tuần 2.
