# Báo cáo v1 — Nghiệm thu demo thẻ ra vào chung cư

**Ngày 05/12/2026.** Nhóm đã chạy được luồng **desktop → thẻ giả lập → backend → PostgreSQL → portal**. Hai lần quẹt trên giao diện của Duy tạo đúng hai dòng trên giao diện của Phúc. **Mốc tuần 1 đạt trên giả lập. Mốc tuần 2 còn mở** vì desktop cho phép quẹt tiếp bằng PIN có sẵn, dù applet xác thực lại ở mỗi lượt. Cửa trong buổi thử là thông báo trên màn hình. Đầu đọc PC/SC, thẻ vật lý và khóa điện chưa được nghiệm thu.

## Bản mã đã kiểm tra

Bản ghép thử cục bộ là `c82de20` trên `codex/demo-v1-review`. Tại thời điểm kiểm tra, `origin/main` ở `4e8a15c` đã nhận desktop qua PR #3. Phần `portal/` trong bản ghép đến từ nhánh của Phúc. Thư mục `taskP/bangiao` là bản làm việc của chính nhánh đó. `taskP/keHoachTaDucPhuc.md` là kế hoạch và tiêu chí P01–P06. [Main đã nhận desktop](https://github.com/dawn2819/SC-theChungCu/commit/4e8a15c5b61396bf49abe4cd6b1b8770b897a053) · [Bản bàn giao của Phúc](https://github.com/dawn2819/SC-theChungCu/commit/efd23f3fe647b3a71d68a09d917c50c87dd3e29e)

| Phụ trách | Phần dùng được trong demo | Phạm vi còn thiếu |
| --- | --- | --- |
| **Tấn · thẻ** | Applet xử lý PIN, quyền ký một lần, hồ sơ 5 trường mã hóa, đổi PIN và lệnh mở khóa có chữ ký. Chạy lại trên jCardSim đạt **235 kiểm tra, 0 lỗi**. [Applet](./applet/README.md) | Cài trên thẻ thật, thử đầu đọc và đo thời gian đổi PIN/đọc hồ sơ. |
| **Đằng · backend/CSDL** | Cấp thẻ, phát thử thách, xác minh chữ ký, quyết định mở cửa, ghi log, khóa quản trị, tiếp nhận sự kiện gửi bù và xử lý yêu cầu mở PIN. Maven đóng gói thành công, **10/10 ca đạt** với JDK 17 và PostgreSQL 16, gồm 6 ca tích hợp và 4 ca mật mã. [Kiểm thử tích hợp](./backend/src/test/java/vn/chungcu/smartcard/AccessBackendIntegrationTest.java) | Ghép các API gửi bù và quản trị với hai giao diện. Chốt khóa quản trị dùng để cá nhân hóa thẻ trước khi thử mở PIN. |
| **Duy · desktop** | Java Swing kết nối jCardSim, đăng nhập quản trị, cấp thẻ, đọc/ghi hồ sơ, đổi PIN, chọn IN/OUT và hiển thị quyết định. [Giao diện cổng](./desktop/src/vn/chungcu/desktop/DesktopApp.java) | Nhập PIN mới cho từng lượt, hiển thị mã lượt, lưu/gửi bù sự kiện, nhận lệnh mở PIN và ghép đầu đọc thật. |
| **Phúc · portal** | React/TypeScript đăng nhập quản trị, tra log qua API thật, hiện giờ Việt Nam, mã lượt và lý do. Có bộ lọc thẻ/chiều/kết quả, làm mới và phân trang. `npm ci` và `npm run build` thành công. [Giao diện nhật ký](./portal/src/main.tsx) | Chưa có bộ lọc khoảng thời gian, danh sách thẻ, thao tác khóa/mở thẻ và màn hình theo dõi yêu cầu mở PIN. |

## Bằng chứng chạy từ hai giao diện

Đã kích hoạt các nút thật của desktop Swing bằng kiểm thử tự động, cấp thẻ giả lập `SIM-V1-12367356`, chọn chiều và quẹt tại `GATE-01`. Sau đó đăng nhập portal bằng Chromium, lọc theo mã thẻ rồi theo từng chiều. Đã đối chiếu các dòng hiển thị với truy vấn trực tiếp trên PostgreSQL 16 trong container riêng. Backend dùng cổng 18083 và portal dùng `http://localhost:5173`. CSDL thử đã được thu hồi sau khi ghi kết quả.

| Thao tác | Mã lượt trong PostgreSQL | Kết quả thực tế |
| --- | --- | --- |
| Quẹt vào | `c8aad5d5-862e-4257-86c2-bf2a268422c8` | Desktop nhận `openDoor=true`. Portal hiện **Vào · Cho phép · GRANTED**, đúng một dòng khi lọc IN. |
| Quẹt ra | `96c72a67-e32a-471b-b866-c8c2f83b0c71` | Desktop nhận `openDoor=true`. Portal hiện **Ra · Cho phép · GRANTED**, đúng một dòng khi lọc OUT. Cả hai lượt hiển thị lúc 02:26:35, giờ Việt Nam. |
| Nhập sai PIN ở lượt tiếp theo | `da701986-8cc4-4f8f-8d4b-6fd44c089271` | Desktop báo còn 2 lần thử và giữ cửa đóng. Có thử thách trong bảng `challenges`, nhưng thiếu bản ghi tương ứng trong `access_events`. Portal vẫn chỉ có 2 lượt. |
| Sửa hồ sơ, đổi PIN, rút/cắm giả lập (P06) | Thẻ thử riêng `SIM-V1-PROFILE` | Đã sửa biển số, đổi PIN, mô phỏng rút/cắm rồi xóa nội dung các ô trên màn hình trước khi đọc lại. PIN cũ bị từ chối. PIN mới khôi phục đúng cả 5 trường, gồm biển số vừa sửa. |

## Các vấn đề logic cần xử lý

| Ưu tiên | Phát hiện và tác động | Người xử lý và điều kiện đóng |
| --- | --- | --- |
| Trước khi chốt tuần 2 | **PIN được điền sẵn và giữ lại sau khi quẹt.** Cả hai lượt thử đều được cho phép mà người dùng không cần gõ PIN. Desktop còn tự điền PIN mới vào ô quẹt sau khi đổi PIN. [Xử lý giao diện cổng](./desktop/src/vn/chungcu/desktop/DesktopApp.java) | **Duy**, Tấn đối chiếu. Để trống ô lúc đầu, xóa sau mỗi lượt và sau đổi PIN. Bấm quẹt lần hai khi chưa nhập lại phải giữ cửa đóng. |
| Trước khi diễn tập các ca từ chối | **Thiếu nhật ký lỗi tại cổng và đường gửi lại.** Khi PIN sai, desktop chỉ báo lỗi trong giao diện. Khi mất mạng, mã chưa lưu bền sự kiện hoặc yêu cầu xác minh đang chờ. Backend đã có API và kiểm thử chống trùng. [Desktop](./desktop/src/vn/chungcu/desktop/DesktopApp.java) · [API sự kiện](./backend/src/main/java/vn/chungcu/smartcard/api/AccessController.java) | **Duy + Đằng**. Lỗi trước khi gửi xác minh phải gửi bù theo `eventId` gốc. Nếu đã gửi nhưng mất phản hồi, gửi lại chính yêu cầu xác minh. Thử lại hai lần phải còn một dòng và không kích cửa thêm. |
| Trước khi giao Phúc đối chiếu tại buổi demo | **Desktop in `challengeId` nhưng chưa in `eventId`.** Khi kiểm tra phải nối hai bảng bằng SQL. Client cũng dùng lại mã lượt ở phía gửi khi dựng kết quả, chưa đối chiếu mã trong phản hồi. [API client desktop](./desktop/src/vn/chungcu/desktop/BackendApiClient.java) | **Duy + Đằng**. Hiện `eventId` trên desktop, kiểm tra phản hồi thuộc lượt đang chờ trước khi đổi trạng thái cửa. Phúc tra được cùng mã ngay trên portal. |
| Trước demo quản trị | **Khóa thẻ và mở khóa PIN còn dở ở giao diện.** Portal mới có nhật ký. Thẻ mô phỏng của desktop được cá nhân hóa bằng khóa công khai quản trị sinh riêng, nên chưa ghép được với chữ ký lệnh của backend. [Cầu nối giả lập](./desktop/src/vn/chungcu/smartcard/applet/SimCardBridge.java) · [Dịch vụ mở PIN](./backend/src/main/java/vn/chungcu/smartcard/service/UnblockService.java) | **Phúc** làm màn hình và bộ lọc giờ. **Đằng + Tấn + Duy** thống nhất khóa công khai, chuyển lệnh tới đúng thẻ/cổng và gửi biên nhận. Portal chỉ hiện hoàn tất khi backend đã xác minh biên nhận. |
| Trước khi bàn giao portal | **Phiên hết hạn có thể vẫn để người dùng ở màn hình nhật ký.** Theo mã nguồn, portal dò chữ trong thông báo để nhận diện 401, còn backend trả thông báo tiếng Việt không dấu. [Portal](./portal/src/main.tsx) · [Phản hồi 401](./backend/src/main/java/vn/chungcu/smartcard/security/SecurityConfig.java) | **Phúc** xử lý theo HTTP 401 hoặc mã `UNAUTHENTICATED`. Thử phiên hết hạn và xác nhận portal quay về đăng nhập. |

Theo bộ ca của Phúc, **P01 đạt phần quẹt và lọc thẻ/chiều**, còn thiếu lọc khoảng giờ và đối chiếu mã ngay trên desktop. **P06 đạt trên giao diện giả lập**. P02 (khóa thẻ), P03 (mở PIN), P04 (gửi bù) và P05 (chữ ký sai) có kiểm thử ở từng thành phần. Cả bốn còn cần chạy trọn luồng qua giao diện theo kịch bản nhóm.

## Kịch bản có thể trình diễn ngay

1. **Đằng** khởi động PostgreSQL 16 và backend theo [hướng dẫn backend](./backend/README.md). Dùng cùng một CSDL cho cả hai ứng dụng. Nếu cổng 8080 đã bận, đổi `SERVER_PORT`, ô **API Base URL** của desktop và đích `/api` trong [proxy Vite](./portal/vite.config.ts) cho khớp. Mở web bằng `http://localhost:5173`. Khi thử địa chỉ web khác mặc định, phía backend đã trả HTTP 403 cho đăng nhập cho tới khi dùng đúng origin được phép.
2. **Duy** dùng JDK 17 trong `PATH` và `JAVA_HOME`. Nếu thiếu `applet/lib/jcardsim-3.0.5.jar`, dựng theo [hướng dẫn applet](./applet/README.md). Chạy `pwsh -File ./desktop/run.ps1` từ gốc dự án. Chọn mã thẻ mới, kết nối thẻ ảo, đăng nhập quản trị, đăng ký thẻ, rồi quẹt một lượt vào và một lượt ra.
3. **Phúc** chạy `npm ci` rồi `npm run dev` trong `portal/`. Đăng nhập, nhập mã thẻ vừa cấp, chọn **Tra cứu** và lọc lần lượt từng chiều. Mỗi lượt mới sẽ có mã mới. Dùng các ID phía trên làm biên bản của lần kiểm tra ngày 05/12.
4. **Tấn + Duy** có thể trình diễn tiếp sửa biển số, đổi PIN, rút/cắm lại và đọc lại hồ sơ. **Đằng** giữ các ca khóa từ portal, mở PIN, mất mạng và thiết bị vật lý ở danh sách nghiệm thu tiếp theo. [Kế hoạch của Đằng](./keHoachVuVanDang.md)
