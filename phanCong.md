# Kế hoạch phát triển thẻ ra vào chung cư

**Trưởng nhóm: Vũ Văn Đằng.** Bốn phần kỹ thuật được phân công bằng bốc thăm. Đằng đồng thời điều phối tích hợp và chốt bản demo. Xem danh sách thành viên và nhánh Git tại [group.md](./group.md).

Nhóm dự kiến thực hiện trong **4 tuần**. Mục tiêu cuối tuần 2 là trình diễn được một lượt quẹt từ đầu đọc đến nhật ký trên web. Bản demo dùng ngưỡng **3 lần sai PIN liên tiếp**, yêu cầu backend trực tuyến khi xét quyền mở cửa và cho phép mô phỏng cửa trên desktop nếu chưa có khóa điện.

## Phân công và sản phẩm bàn giao

| Thành viên | Phụ trách | Công việc và sản phẩm bàn giao |
| --- | --- | --- |
| **Nguyễn Đình Tấn** | Smart Card và mật mã | Viết applet khởi tạo, kiểm tra, đổi PIN và khóa thẻ khi hết lượt thử. Mã hóa hồ sơ trước khi lưu bằng AES với khóa dẫn xuất từ PIN và salt riêng cho từng thẻ. Cho phép đọc và cập nhật hồ sơ sau xác thực. Lưu PIN dưới dạng băm SHA-256 có salt thay cho PIN rõ. Sinh cặp khóa RSA trên thẻ, giữ khóa riêng trên thẻ và ký một lần cho mỗi lần xác thực PIN. Bàn giao applet, bảng lệnh APDU, mã phản hồi và các ca kiểm thử trên thẻ. |
| **Hà Phương Duy** | Desktop và đầu đọc | Làm màn hình kết nối thẻ, nhập/đổi PIN, xem/sửa hồ sơ và chọn chiều vào hoặc ra. Gọi applet để ký, gửi kết quả đến backend, điều khiển cửa theo quyết định nhận được và hiển thị lý do từ chối. Lưu tạm các sự kiện chờ đồng bộ. Bàn giao ứng dụng, hướng dẫn chạy và màn hình demo tại cổng. |
| **Vũ Văn Đằng** | Backend, CSDL và trưởng nhóm | Làm API cấp thẻ, đăng ký khóa công khai, phát thử thách và xác minh chữ ký. Kiểm tra trạng thái thẻ, lưu nhật ký, xử lý sự kiện gửi lại và phân quyền quản trị. Bàn giao API, lược đồ CSDL và dữ liệu demo. Chốt giao diện giữa các phần, điều phối ghép mã và tổ chức chạy thử cuối mỗi tuần. |
| **Tạ Đức Phúc** | Web Portal và kiểm thử tích hợp | Làm đăng nhập quản trị, danh sách thẻ, khóa/mở khóa và nhật ký có bộ lọc theo thẻ, thời gian, chiều, kết quả. Hiển thị trạng thái yêu cầu mở khóa PIN đang chờ hoặc đã thực thi trên thẻ. Bàn giao portal, bộ ca nghiệm thu và kịch bản trình diễn. |

## Luồng tích hợp

1. **Cấp thẻ.** Tại trạm cấp phát do quản trị viên kiểm soát, applet tạo cặp khóa RSA-1024. Duy đọc khóa công khai từ đúng thẻ đang cấp và chuyển cho API của Đằng bằng phiên quản trị. Backend gắn khóa với một `cardId` duy nhất. Hồ sơ lưu trên thẻ gồm đủ `maCD`, `maphong`, `hoten`, `sdt`, `biensoxe`. `cardId` là mã kỹ thuật của thẻ, tách khỏi mã cư dân `maCD`.
2. **Quẹt tại cổng.** Desktop nhận thử thách dùng một lần từ backend và yêu cầu PIN cho từng lượt. Khi PIN đúng, thẻ ký dữ liệu gồm thử thách, mã thẻ, mã cổng và chiều vào/ra. Quyền ký của lần nhập PIN đó kết thúc ngay sau khi ký.
3. **Xét quyền và ghi nhật ký.** Backend xác minh chữ ký bằng khóa đã đăng ký, kiểm tra hạn dùng của thử thách, chặn dùng lại và kiểm tra thẻ còn hoạt động. Desktop chỉ mở cửa sau khi nhận quyết định cho phép. Mỗi sự kiện có mã riêng, mã thẻ, thời điểm, cổng, chiều, kết quả và lý do từ chối nếu có. Khi mất kết nối, cửa giữ đóng và desktop lưu sự kiện để gửi lại.
4. **Đổi PIN và sửa hồ sơ.** Sau khi xác thực PIN cũ, applet tạo salt mới, lưu băm của PIN mới, dẫn xuất khóa từ PIN mới và mã hóa lại hồ sơ. Băm PIN và bản mã mới phải được cập nhật cùng nhau để rút thẻ giữa chừng vẫn đọc được hồ sơ bằng trạng thái hợp lệ trước hoặc sau khi đổi.
5. **Khóa và mở khóa.** Khóa quản trị trên portal có hiệu lực tại backend ngay từ lượt xét quyền tiếp theo. Bộ đếm sai PIN nằm trên thẻ và tồn tại sau khi rút/cắm. Để mở khóa do sai PIN, quản trị viên tạo yêu cầu trên portal, desktop chuyển lệnh quản trị đã xác thực khi thẻ có mặt. Portal chỉ xác nhận hoàn tất sau khi thẻ phản hồi thành công.

## Tiến độ 4 tuần

### Quyết định kỹ thuật của bản demo

| Phần | Quyết định nhóm áp dụng |
| --- | --- |
| Thẻ và desktop | Java Card Classic cho applet, JavaFX cho desktop, PC/SC qua `javax.smartcardio` cho đầu đọc. Tấn và Duy kiểm tra khả năng của thẻ ngay ngày đầu. Dùng giả lập để tiếp tục tích hợp nếu thiếu phần cứng và ghi rõ môi trường đã nghiệm thu. |
| PIN và hồ sơ | PIN 6 chữ số, khóa sau 3 lần sai liên tiếp. Thẻ không lưu PIN rõ mà chỉ lưu `SHA-256(bí mật thẻ ‖ salt ‖ PIN)`, salt đổi mỗi lần đổi PIN. Hồ sơ dùng UTF-8, AES-128-GCM, salt riêng cho mỗi thẻ và khóa dẫn xuất từ PIN có kết hợp bí mật nội bộ của thẻ. Tấn bàn giao quy cách lệnh, lưu dữ liệu và đổi PIN nguyên tử theo [giao tiếp thẻ](./docs/giaoTiepThe.md). |
| Bằng chứng quẹt thẻ | Backend cấp thử thách 60 giây, nonce ngẫu nhiên 32 byte. Thẻ ký đúng chuỗi byte quy định bằng RSA-SHA256 (PKCS#1 v1.5, khóa RSA-1024). Desktop chuyển chữ ký 128 byte dưới dạng Base64. Backend dùng khóa SPKI PEM đã đăng ký với thuật toán `RSA_SHA256`. Mỗi lượt có UUID riêng và chỉ cho phép một lần mở. |
| Backend và CSDL | Đằng dùng Java 17, Spring Boot 3 và PostgreSQL. API JSON qua HTTPS dưới `/api/v1`. Desktop xác thực thiết bị bằng `X-Gate-Key`; portal và chế độ cấp phát dùng phiên quản trị Bearer. Thời điểm trao đổi dùng UTC. [Đặc tả OpenAPI](./docs/openapi.yaml) · [Lược đồ CSDL](./docs/luocDoCSDL.md) |
| Portal | Phúc dùng React và TypeScript, hiển thị giờ Việt Nam. Tra cứu log theo mã thẻ, thời gian, chiều và kết quả. Trên giao diện, trạng thái khóa quản trị và tiến trình mở khóa PIN là hai thông tin riêng. |

### Bàn giao giữa bốn người

| Người giao | Việc đầu tiên | Ai nhận và dùng thế nào | Bằng chứng để ghép |
| --- | --- | --- | --- |
| **Tấn** | Cài applet trên thẻ thử/giả lập, xuất khóa công khai và ký một thử thách mẫu sau khi nhập PIN. Hoàn thiện APDU cho hồ sơ, đổi PIN và mở khóa quản trị. | Đằng nhận khóa, byte thông điệp và chữ ký để kiểm tra. Duy nhận AID, bảng lệnh, mã lỗi, số lần thử còn lại và cách đọc phản hồi. | Đằng xác minh được chữ ký mẫu. Duy gọi được lệnh qua đầu đọc; hai lần ký liên tiếp phải cần hai lần xác thực PIN. |
| **Duy** | Kết nối đầu đọc, lấy mã thẻ, tạo mã lượt và dựng luồng vào/ra. Làm hai chế độ cho cổng và cấp thẻ quản trị. | Tấn nhận kết quả chạy APDU. Đằng nhận yêu cầu thử từ desktop. Phúc nhận mã lượt để đối chiếu trên portal. | Demo một lượt mỗi chiều. Rút thẻ giữa chừng, mất mạng hoặc nhận biên nhận trùng đều không kích cửa thêm. |
| **Đằng** | Dùng OpenAPI và lược đồ làm đầu vào cho migration, xác thực cổng/quản trị, cấp thẻ, phát thử thách, xét quyền, ghi log và API portal. | Duy nhận ví dụ gửi/nhận và điều kiện mở cửa. Phúc nhận API quản trị, quy ước phân trang, lọc và mã lý do. Tấn nhận định dạng ký lệnh mở PIN. | Truy được cùng một mã lượt từ desktop đến CSDL và portal; hai yêu cầu đồng thời chỉ có tối đa một quyết định cho phép mở. [Kế hoạch thực hiện của Đằng](./keHoachVuVanDang.md) |
| **Phúc** | Dựng màn hình bằng ví dụ OpenAPI, chuẩn bị bộ lọc và danh sách ca thử trước khi API chạy. | Đằng nhận phản hồi khi ví dụ/schema thiếu dữ liệu. Duy nhận kết quả đối chiếu từng lượt tại cổng. | Trên cùng mã thẻ, chứng minh khóa quản trị có hiệu lực ở lượt xét tiếp theo, còn yêu cầu mở PIN chỉ hoàn tất sau biên nhận của thẻ. |

### Mốc chạy thử

| Tuần | Việc phối hợp | Mốc bàn giao |
| --- | --- | --- |
| **1** | Tấn và Duy thử đầu đọc, chốt bảng lệnh APDU. Tấn và Đằng thử ký/xác minh cùng một mẫu dữ liệu. Đằng, Duy và Phúc chốt API, trường nhật ký và dữ liệu mẫu. | Desktop nhận được thẻ, backend xác minh được chữ ký mẫu, portal hiển thị được một sự kiện mẫu. |
| **2** | Tấn hoàn thiện PIN và ký. Duy nối thẻ với backend. Đằng lưu quyết định. Phúc hiển thị log từ CSDL. | Quẹt vào rồi quẹt ra, mỗi lần đều nhập PIN, cửa mở và portal có hai bản ghi đúng chiều. |
| **3** | Tấn và Duy hoàn thiện sửa hồ sơ, đổi PIN. Cả nhóm ghép luồng khóa/mở khóa và đồng bộ lại khi mạng phục hồi. | Đổi PIN vẫn đọc đúng hồ sơ, khóa trên portal có hiệu lực tại cổng và gửi lại log không tạo bản ghi trùng. |
| **4** | Phúc điều phối nghiệm thu. Mỗi người sửa lỗi phần mình, bổ sung hướng dẫn chạy. Đằng chốt phiên bản và tổ chức diễn tập. | Chạy trọn các ca dưới đây trên cùng một bộ thiết bị hoặc môi trường giả lập đã chọn. |

## Nghiệm thu trước buổi demo

| Thao tác | Kết quả mong đợi |
| --- | --- |
| Sửa biển số, đổi PIN, rút rồi cắm lại thẻ. | PIN cũ bị từ chối. PIN mới đọc được đủ 5 trường và biển số vừa sửa. |
| Nhập sai PIN 2 lần, rút/cắm rồi nhập sai lần thứ 3. | Thẻ bị khóa đúng lần thứ 3. Sau khi lệnh mở khóa quản trị được thực thi trên thẻ, chủ thẻ dùng lại PIN đúng. |
| Quẹt vào rồi quẹt ra, giữ thẻ trên đầu đọc giữa hai lần. | Mỗi lượt yêu cầu PIN riêng. Portal hiển thị đúng thời gian, cổng và chiều của cả hai lượt. |
| Gửi lại chữ ký cũ hoặc dùng chữ ký của thẻ khác. | Backend từ chối, cửa giữ đóng và có nhật ký ghi lý do. |
| Khóa thẻ trên portal, thử quẹt, sau đó mở khóa và quẹt lại. | Lượt đầu bị từ chối dù PIN đúng. Lượt mới sau khi mở khóa được xét duyệt lại. |
| Ngắt mạng, quẹt thẻ, nối mạng và gửi lại cùng sự kiện hai lần. | Cửa giữ đóng khi mất mạng. CSDL và portal chỉ có một bản ghi cho sự kiện này. |
