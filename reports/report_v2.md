# Báo cáo v2 — Tiến độ, review mã và hướng dẫn demo

**Cập nhật lúc 12:21 ngày 05/12/2026 (UTC+7).** Nhóm đã ghép đủ mã của bốn thành viên. Người trình diễn có thể cấp thẻ giả lập, quẹt vào và ra trên desktop, rồi tra đúng hai lượt trên portal. Phần mở PIN đã chạy xuyên suốt qua trình tích hợp. Mốc tuần 2 còn chờ desktop yêu cầu người dùng nhập lại PIN ở từng lượt. Việc nghiệm thu đầu đọc, thẻ thật và khóa điện vẫn còn mở.

**Demo trên máy đang dùng** có portal tại [localhost:5001](http://localhost:5001), ô API Base URL trên desktop dùng `http://localhost:5000/api/v1`, và PostgreSQL trong container `sc-demo-ready` dùng cổng 5002. Mục 5 hướng dẫn dựng một môi trường riêng khi cần chạy lại từ đầu.

## 1. Trạng thái các nhánh trên GitHub

Sau khi fetch, main cục bộ và main trên GitHub cùng ở `c9288b3`. So với bản đã nghiệm thu `53efd54`, commit này chỉ thêm báo cáo. Đã đếm commit có trên từng nhánh thành viên mà main còn thiếu bằng `git rev-list --count main..origin/tv/<tên-nhánh>`.

| Nhánh | Commit khi kiểm tra | Commit main còn thiếu | Phần đã ghép |
| --- | --- | ---: | --- |
| main | c9288b3 | — | Chứa bản demo v2 và biên bản kiểm thử. |
| tv/vu-van-dang | 40a5ec8 | 0 | API khóa công khai quản trị và kịch bản mở PIN xuyên applet/backend, ghép tại 267179f. |
| tv/nguyen-dinh-tan | d2742c4 | 0 | Thẻ giả lập nhận khóa quản trị dùng chung, công cụ sinh khóa và kiểm thử, ghép tại f405ad6. |
| tv/ta-duc-phuc | 7799e91 | 0 | Danh sách thẻ, lọc theo trạng thái và khoảng giờ, cấu hình địa chỉ backend, ghép tại 53efd54. |
| tv/ha-phuong-duy | 65609b6 | 0 | Desktop Swing cấp thẻ và quẹt qua API, ghép qua PR #3 tại 4e8a15c. |

Cả bốn nhánh đều đã nằm trong lịch sử main nên lần rà soát này chỉ cần cập nhật tài liệu. Kết quả kiểm thử ở mục 3 thuộc lần nghiệm thu trên đúng phiên bản mã ứng dụng này.

[Kho GitHub](https://github.com/dawn2819/SC-theChungCu) · [Báo cáo v1](../report_v1.md)

## 2. Hiện đã có gì

| Thành phần | Có thể sử dụng | Còn thiếu |
| --- | --- | --- |
| Applet của Tấn | PIN 6 số, khóa sau 3 lần sai, quyền ký một lần, hồ sơ 5 trường mã hóa AES-GCM, đổi PIN, chữ ký ECDSA P-256, nhận lệnh mở PIN và ký biên nhận. SimulatedCard nhận khóa quản trị ngoài. | Nạp CAP lên thẻ thật, đo thời gian PBKDF2, kiểm tra rút nguồn và đầu đọc thực tế. |
| Backend của Đằng | Xác thực admin/cổng, cấp thẻ, phát challenge 60 giây, xác minh, nhật ký, chống trùng, khóa quản trị, nhận log gửi bù, yêu cầu/biên nhận mở PIN và API khóa công khai quản trị. | Hoàn tất bàn giao các API vào giao diện, chốt cấu hình demo chung và khóa quản trị bền qua khởi động lại. |
| Desktop của Duy | Kết nối thẻ ảo, cấp thẻ, đọc/ghi hồ sơ, đổi PIN, chọn IN/OUT, ký và gọi API xét quyền, banner mô phỏng cửa. | PIN mới mỗi lượt, mã lượt hiển thị, lưu bền/gửi bù, chuyển lệnh mở PIN, đầu đọc PC/SC và điều khiển khóa điện. |
| Portal của Phúc | Đăng nhập, danh sách thẻ có trạng thái/ngày cấp, lọc thẻ/trạng thái, nhật ký có mã lượt/lý do, lọc thẻ/chiều/kết quả/khoảng giờ, phân trang và giờ Việt Nam. | Nút khóa/mở thẻ, tạo và theo dõi yêu cầu mở PIN, sửa xử lý hết phiên và dữ liệu còn giữ sau đăng xuất. |

Dữ liệu cư dân nằm trên thẻ gồm maCD, maphong, hoten, sdt, biensoxe. Backend quản lý định danh kỹ thuật cardId, khóa công khai, trạng thái và nhật ký. Desktop hiện dùng Java Swing, khác với lựa chọn JavaFX ghi trong kế hoạch ban đầu. Đằng cần chốt Swing cho phiên bản demo và cập nhật quyết định kỹ thuật trong kế hoạch nhóm.

## 3. Kết quả chạy trên bản hợp nhất

Môi trường kiểm tra gồm Windows, JDK 17.0.14, Node 24.11.1, PostgreSQL 16 trong container riêng, jCardSim 3.0.5 đã vá và Chromium chạy tự động. Backend thử ở cổng 18083, portal ở localhost:5173. CSDL kiểm tra tách khỏi CSDL demo đang có trên máy.

| Kiểm tra | Kết quả |
| --- | --- |
| Applet test.bat | **262 kiểm tra đạt, 0 lỗi**. |
| Backend Maven package | **BUILD SUCCESS, 11 ca đạt**, gồm 6 ca tích hợp và 5 ca mật mã, 0 lỗi và 0 bỏ qua. |
| Portal npm ci và npm run build | Cài theo lockfile và build TypeScript/Vite thành công. |
| Trình tích hợp qua HTTP | Cấp thẻ, ký IN/OUT, gửi lại từng chữ ký, đối chiếu đúng 2 log đều đạt. Lần gửi lại trả openDoor=false. |
| Mở PIN qua HTTP và APDU | Sai 3 lần làm khóa thẻ. Backend phát lệnh, applet mở PIN và ký biên nhận, backend xác nhận SUCCEEDED. PIN đúng dùng lại được. |
| Desktop Swing trên bản ghép | Biên dịch và kích hoạt các nút thật bằng kiểm thử tự động. Cấp thẻ SIM-V2-DESKTOP và quẹt IN/OUT đều được ALLOW. Tái hiện PIN vẫn có sẵn cho cả hai lượt. |
| Portal trên API thật | Đăng nhập, lọc thẻ có 2 dòng, lọc IN còn 1 dòng, khoảng giờ chứa sự kiện có 2 dòng, khoảng ngoài sự kiện có 0 dòng. Danh sách thẻ tìm được đúng thẻ ACTIVE. |
| Phiên portal hết hạn | Chủ động hết hạn phiên trên CSDL thử. API trả 401, portal báo lỗi nhưng ô đăng nhập vẫn chưa xuất hiện. Lỗi được xác nhận. |

Bằng chứng mới từ trình tích hợp, thẻ **SIM-5e7d801a-8072-4636**, cổng **GATE-01**.

| Thao tác | Mã và kết quả |
| --- | --- |
| IN lúc 10:41:50 | eventId b497904c-10a4-4987-9f13-4c6662d171fe, ALLOW / GRANTED |
| OUT lúc 10:41:51 | eventId 881d065f-3a42-406a-9cbb-4575428641c8, ALLOW / GRANTED |
| Mở PIN | requestId fd3870b4-8c4a-4b72-83aa-2704d1173b1b, SUCCEEDED |

Đã đối chiếu hai eventId với PostgreSQL và văn bản hiển thị trong trình duyệt. CSDL kiểm tra được thu hồi sau khi lập biên bản, nên chạy lại sẽ tạo mã mới. Ca P06 sửa hồ sơ/đổi PIN/rút cắm đã đạt trên desktop ở v1. V2 chạy lại bộ kiểm thử applet bao phủ hành vi này, còn thao tác P06 qua giao diện được ghi nhận từ v1.

## 4. Review logic và đầu việc còn mở

### R1 — Desktop giữ PIN giữa các lượt, cần sửa trước nghiệm thu tuần 2

Ô quẹt khởi tạo bằng 123456, không xóa sau quẹt và tự điền PIN mới sau đổi PIN. Applet vẫn nhận VERIFY_PIN ở từng lượt nhưng người sử dụng có thể bấm tiếp mà không nhập lại. Đã tái hiện IN và OUT đều có PIN sẵn.

**Duy** bỏ giá trị mặc định, xóa PIN sau mỗi lần thử và sau đổi PIN. Ca đóng lỗi là lượt hai khi ô PIN trống phải giữ cửa đóng, chỉ cho phép sau khi nhập PIN đúng. [DesktopApp.java](../desktop/src/vn/chungcu/desktop/DesktopApp.java)

### R2 — Sự kiện lỗi tại cổng và mất mạng chưa được lưu/gửi bù

Nhánh lỗi desktop chỉ cập nhật màn hình. Chưa có hàng đợi bền cho PIN_INVALID, PIN_BLOCKED, CARD_REMOVED, NETWORK_OFFLINE. Mã lượt mới được tạo trong mỗi lần bấm. Backend đã có API sync và kiểm thử chống trùng.

**Duy + Đằng** lưu eventId và nội dung trước khi gửi. Lỗi xảy ra trước verify dùng API sync. Nếu verify đã gửi nhưng mất phản hồi, gửi lại đúng yêu cầu cũ để lấy biên nhận. Ca đóng lỗi gồm sai PIN xuất hiện trên web, gửi bù hai lần chỉ có một dòng và biên nhận lặp không mở cửa. [DesktopApp.java](../desktop/src/vn/chungcu/desktop/DesktopApp.java) · [AccessController.java](../backend/src/main/java/vn/chungcu/smartcard/api/AccessController.java)

### R3 — Desktop chưa dùng lớp giả lập và khóa quản trị mới

SimCardBridge vẫn tạo khóa quản trị ngẫu nhiên bằng TestCard. desktop/run.ps1 vẫn biên dịch TestCard, chưa đưa applet/sim vào danh sách nguồn. Đặt SC_ADMIN_PUBLIC_KEY_FILE hiện chưa làm desktop đổi sang khóa của backend. Backend và applet đã có đầu vào để ghép, trình tích hợp mới đã chứng minh mở PIN thành công.

**Duy + Tấn + Đằng** chuyển sang SimulatedCard, lấy public key từ API quản trị, bổ sung nhận lệnh mở PIN và gửi ACK. Ca đóng lỗi là thẻ được cấp trên desktop nhận lệnh của cùng backend, portal thấy SUCCEEDED sau ACK hợp lệ. [SimCardBridge.java](../desktop/src/vn/chungcu/smartcard/applet/SimCardBridge.java) · [SimulatedCard.java](../applet/sim/vn/chungcu/smartcard/sim/SimulatedCard.java) · [run.ps1](../desktop/run.ps1)

### R4 — Portal còn thiếu thao tác quản trị và xử lý phiên

Danh sách thẻ chỉ hiển thị trạng thái. Chưa có PATCH khóa/mở, màn hình yêu cầu mở PIN và tiến trình PENDING/SUCCEEDED. Lỗi 401 được nhận diện bằng chuỗi “xác thực” hoặc “HTTP 401”, trong khi backend trả “Thieu hoac sai thong tin xac thuc.” nên không quay về đăng nhập.

Đăng xuất chỉ xóa session và events, còn cards và view. Sau đăng nhập lại, dữ liệu thẻ cũ có thể xuất hiện tới khi làm mới. Đây là phát hiện từ mã nguồn, ca tái đăng nhập này chưa chạy trong v2.

**Phúc** nhận diện 401 bằng status/mã lỗi, xóa dữ liệu và trạng thái màn hình khi đổi phiên, hoàn thiện màn hình quản trị. [main.tsx](../portal/src/main.tsx)

### R5 — Đối chiếu mã lượt và khả năng thao tác desktop

Desktop in challengeId nhưng chưa in eventId. BackendApiClient dựng DecisionResponse bằng eventId đầu vào, chưa kiểm tra eventId thực tế trong JSON trả về. Các lệnh HTTP chạy đồng bộ trên luồng Swing nên mạng chậm có thể làm giao diện đứng tới timeout 15 giây. Banner mở cửa cũng chưa có chu kỳ đóng tự động cho demo cửa.

**Duy** hiển thị eventId, kiểm tra phản hồi đúng lượt và ngữ cảnh trước khi mở, chuyển HTTP sang tác vụ nền có khóa nút và trạng thái đang chờ. Thiết kế lại chu kỳ banner đóng/mở nếu dùng để đại diện cửa. [BackendApiClient.java](../desktop/src/vn/chungcu/desktop/BackendApiClient.java) · [DesktopApp.java](../desktop/src/vn/chungcu/desktop/DesktopApp.java)

### R6 — Triển khai trên thiết bị thật chưa được nghiệm thu

Hiện chỉ có SimCardTransport. Nút kết nối tạo thẻ giả lập mới trong RAM, còn nút rút/cắm chỉ mô phỏng trên cùng đối tượng. Khởi động lại desktop hoặc tạo lại thẻ cùng mã sẽ có thể đổi khóa và mất hồ sơ giả lập. Dùng mã mới mỗi lần cấp trong demo.

**Tấn + Duy** bổ sung PC/SC, xuất CAP, nạp thẻ và thử năng lực mật mã/thời gian phản hồi. **Đằng** chốt môi trường giả lập trong biên bản trước mắt. Các ca mất nguồn thật, rút thẻ thật và khóa điện còn chưa chạy.

## 5. Cách chạy dự án trên máy hiện tại

Dùng PowerShell 7. Cần Git, JDK 17, Node/npm và Docker Desktop đang chạy. Máy hiện có dịch vụ khác chiếm 8080 và PostgreSQL dự án ở 5433. Các lệnh dưới tạo bộ demo riêng với PostgreSQL ở 15432, backend ở 18083, portal ở 5173. Kiểm tra ba cổng trống trước khi chạy.

### 5.1 Chuẩn bị và dựng thư viện

Mở PowerShell ở thư mục gốc dự án. Đường dẫn JDK dưới đây là đường dẫn đã có trên máy này.

~~~powershell
cd C:\Users\vud20\Downloads\SC-theChungCu
$env:JAVA_HOME = "$env:USERPROFILE/.jdks/jbr-17.0.14"
$env:PATH = "$env:JAVA_HOME/bin;$env:PATH"
java -version
node --version
docker version
~~~

Nếu chưa có applet/lib/jcardsim-3.0.5.jar, chạy bước dựng sau. Script cần mạng để tải nguồn và phụ thuộc.

~~~powershell
Push-Location applet
./tools/build-jcardsim.ps1
Pop-Location
~~~

### 5.2 CSDL demo bền qua khởi động lại

Lần đầu tạo container và volume riêng.

~~~powershell
docker run -d --name sc-demo-v2 -e POSTGRES_DB=sc_chungcu -e POSTGRES_USER=sc_app -e POSTGRES_PASSWORD=sc_dev_password -p 127.0.0.1:15432:5432 -v sc_demo_v2_data:/var/lib/postgresql/data postgres:16-alpine
docker exec sc-demo-v2 pg_isready -U sc_app -d sc_chungcu
~~~

Chờ pg_isready báo accepting connections. Những lần sau dùng docker start sc-demo-v2. Các thông tin trong mục này là cấu hình demo cục bộ.

### 5.3 Backend — cửa sổ thứ nhất

Đặt JAVA_HOME như mục 5.1 trong mỗi cửa sổ cần Java. Có thể sinh khóa quản trị bền một lần để các thẻ đã cấp tiếp tục nhận lệnh sau khi backend khởi động lại.

~~~powershell
Push-Location applet
java tools/TaoKhoaQuanTri.java
Pop-Location
$env:APP_MANAGEMENT_PRIVATE_KEY_PEM = Get-Content -Raw ./applet/khoa/quanTri-rieng.pem
$env:DB_URL = 'jdbc:postgresql://localhost:15432/sc_chungcu'
$env:DB_USER = 'sc_app'
$env:DB_PASSWORD = 'sc_dev_password'
$env:SERVER_PORT = '18083'
$env:APP_CORS_ALLOWED_ORIGINS = 'http://localhost:5173'
cd backend
./mvnw.cmd spring-boot:run
~~~

Công cụ tạo khóa từ chối ghi đè nếu file đã tồn tại. Khi đã có khóa, chỉ đọc lại file vào biến môi trường rồi chạy backend. Không đưa file private key vào Git. Flyway tạo bảng và seed tạo admin/cổng/thẻ mẫu. Đợi log “Demo seed ready”. API nằm tại http://localhost:18083/api/v1.

### 5.4 Portal — cửa sổ thứ hai

~~~powershell
cd C:\Users\vud20\Downloads\SC-theChungCu\portal
npm ci
$env:PORTAL_BACKEND_URL = 'http://localhost:18083'
npm run dev -- --port 5173 --strictPort
~~~

Mở http://localhost:5173. Đăng nhập bằng admin-demo / DemoAdmin@2026. Nếu đổi host hoặc cổng web, cập nhật APP_CORS_ALLOWED_ORIGINS của backend. PORTAL_BACKEND_URL chỉ gồm địa chỉ server, không thêm /api/v1.

### 5.5 Desktop — cửa sổ thứ ba

~~~powershell
cd C:\Users\vud20\Downloads\SC-theChungCu
$env:JAVA_HOME = "$env:USERPROFILE/.jdks/jbr-17.0.14"
$env:PATH = "$env:JAVA_HOME/bin;$env:PATH"
./desktop/run.ps1
~~~

Trong tab cấp phát, sửa API Base URL thành http://localhost:18083/api/v1. Admin dùng admin-demo / DemoAdmin@2026. Cổng GATE-01 dùng X-Gate-Key mặc định demo-gate-01-secret-key-32-bytes!. Thẻ giả lập mới dùng PIN 123456. Bấm Mã mới, Kết nối thẻ ảo, Đăng nhập Admin rồi Đăng ký thẻ lên Backend. Giữ cùng thẻ trong cửa sổ để đọc hồ sơ và quẹt.

### 5.6 Chạy kiểm thử và trình tích hợp

Từ thư mục gốc, với JAVA_HOME và PATH đã đặt.

~~~powershell
Push-Location applet
./test.bat
Pop-Location
Push-Location backend
./mvnw.cmd test
Pop-Location
Push-Location portal
npm run build
Pop-Location
./backend/integration/run.ps1 -AppletDir ./applet -ApiBase http://localhost:18083/api/v1
~~~

Bộ test backend dùng PostgreSQL tạm qua Testcontainers. Trình tích hợp cuối gọi backend đang chạy, tạo thẻ mới và hai log trong CSDL demo, sau đó thử khóa/mở PIN. Ghi lại cardId và eventId được in ra.

## 6. Kịch bản trình diễn

| Bước | Người thực hiện | Thao tác | Kết quả cần chỉ ra |
| --- | --- | --- | --- |
| 1 · Chuẩn bị | Đằng | Khởi động CSDL/backend, kiểm tra địa chỉ API hai giao diện, đăng nhập portal. | Hai màn hình dùng cùng dữ liệu. |
| 2 · Cấp thẻ | Duy | Kết nối thẻ ảo mã mới, đăng nhập admin, đăng ký và ghi đủ hồ sơ. | Thẻ hiện trong danh sách ACTIVE trên portal sau Làm mới. |
| 3 · Vào/ra | Duy + Phúc | Chọn IN, gõ PIN, quẹt. Chọn OUT, chủ động xóa và gõ lại PIN rồi quẹt. Phúc lọc mã thẻ. | Hai dòng đúng chiều, cổng và kết quả. Thao tác nhập lại là bước người demo tự làm tới khi R1 được sửa. |
| 4 · Tra cứu | Phúc | Lọc IN, OUT, kết quả và khoảng giờ Việt Nam. Đặt khoảng trước lúc quẹt. | Một dòng mỗi chiều, khoảng ngoài sự kiện trả rỗng. |
| 5 · Hồ sơ/PIN | Tấn + Duy | Sửa biển số, ghi thẻ, đổi PIN, rút/cắm giả lập, thử PIN cũ rồi PIN mới. | PIN cũ bị từ chối, PIN mới đọc đúng 5 trường và biển số vừa sửa. |
| 6 · Mở PIN bằng trình tích hợp | Đằng + Tấn | Chạy lệnh mục 5.6, trình bày hai dòng PASS và cardId mới, Phúc tra hai lượt của thẻ đó. | Chống gửi lại đạt, khóa sau 3 lần sai, mở PIN và ACK thành công. Màn hình desktop/portal chưa cung cấp thao tác mở PIN. |

Có thể trình diễn khóa quản trị bằng API trong khi giao diện chưa có nút. Sau khi đã cấp thẻ bằng desktop, thay mã thẻ trong cửa sổ PowerShell sau.

~~~powershell
$api = 'http://localhost:18083/api/v1'
$login = Invoke-RestMethod "$api/auth/login" -Method Post -ContentType 'application/json' -Body '{"username":"admin-demo","password":"DemoAdmin@2026"}'
$auth = @{ Authorization = "Bearer $($login.accessToken)" }
$cardId = Read-Host 'Nhap cardId vua cap tren desktop'
Invoke-RestMethod "$api/cards/$cardId/status" -Method Patch -Headers $auth -ContentType 'application/json' -Body '{"status":"LOCKED"}'
~~~

Quẹt lượt mới trên desktop với PIN đúng. Cửa phải giữ đóng, portal tìm thấy CARD_LOCKED. Sau đó mở lại bằng lệnh dưới và quẹt lượt mới, kết quả hợp lệ là ALLOW.

~~~powershell
Invoke-RestMethod "$api/cards/$cardId/status" -Method Patch -Headers $auth -ContentType 'application/json' -Body '{"status":"ACTIVE"}'
~~~

Đây là kịch bản API dựa trên chức năng và kiểm thử backend. Lần review v2 chưa thao tác khóa/mở quản trị thủ công qua hai giao diện. Trước buổi trình diễn cần diễn tập bước này và ghi eventId thực tế.

## 7. Xử lý lỗi khi chạy và dừng demo

| Triệu chứng | Cách xử lý |
| --- | --- |
| Java 8 được gọi hoặc javac không tìm thấy | Đặt JAVA_HOME và thêm bin của JDK 17 lên đầu PATH trong cửa sổ hiện tại. |
| Thiếu jcardsim-3.0.5.jar | Dựng theo mục 5.1 rồi chạy lại desktop. |
| Backend không kết nối CSDL | Kiểm tra docker ps, pg_isready và DB_URL dùng cổng 15432. |
| Portal 403 khi đăng nhập | Mở đúng localhost:5173, kiểm tra CORS origin và đích proxy, khởi động lại dev server sau đổi biến môi trường. |
| Portal báo lỗi xác thực sau thời gian dài | Bấm Đăng xuất và đăng nhập lại, hoặc tải lại trang. Ghi nhận R4 còn mở. |
| Đăng ký thẻ trùng hoặc chữ ký sai sau kết nối lại | Tạo mã thẻ mới, đăng ký khóa từ đúng thẻ mới. Seed DEMO-CARD-01 có khóa riêng, không khớp thẻ giả lập mới mang cùng tên. |
| Mở PIN trả 6982 | Kiểm tra khóa công khai lúc cá nhân hóa. Desktop hiện vẫn có R3. Dùng trình tích hợp để trình diễn luồng đã ghép. |
| UI desktop đứng khi mạng chậm | Chờ timeout hoặc khôi phục kết nối. R5 cần xử lý tác vụ nền. |

Kết thúc demo bằng Ctrl+C trong cửa sổ backend và portal, đóng desktop, rồi chạy docker stop sc-demo-v2. Volume sc_demo_v2_data giữ lại dữ liệu cho buổi sau. Container kiểm thử của lần nghiệm thu v2 đã được thu hồi. Container sc-demo-ready phục vụ buổi demo trên cổng 5002.

## 8. Việc lead cần chốt tiếp theo

1. **Đằng + Duy** ưu tiên R1 và R2, ghi hai mã lượt mới để Phúc đối chiếu. Sau khi đạt mới chốt tuần 2.
2. **Duy + Tấn** ghép SimulatedCard và khóa quản trị vào desktop, bổ sung nhận lệnh/ACK. Đằng hỗ trợ API.
3. **Phúc** sửa phiên đăng nhập, làm màn hình khóa quản trị và yêu cầu mở PIN. Bộ lọc thời gian và danh sách thẻ đã có và đã chạy.
4. **Đằng** cập nhật lựa chọn desktop Swing, chốt cổng/CSDL/khóa dùng chung, tổ chức nghiệm thu P01–P06. P02/P03 cần đủ giao diện, P04 còn thiếu hàng đợi/gửi bù, P05 cần kịch bản chữ ký sai được ghi nhận, P06 có bằng chứng v1 và kiểm thử applet v2.
5. **Cả nhóm** ghi rõ giả lập hoặc thiết bị thật, commit, eventId/requestId và kết quả mỗi ca. Hiện chưa đủ bằng chứng cho nghiệm thu toàn bộ trên phần cứng.

