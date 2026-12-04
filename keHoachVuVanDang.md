# Kế hoạch triển khai của Vũ Văn Đằng

**Kết quả cần đạt cuối tuần 2** là Duy quẹt thẻ vào rồi ra, mỗi lần nhập PIN và ký riêng. Backend xét quyền ở cả hai lượt. Phúc tìm thấy đúng hai mã sự kiện trên portal. Đằng sở hữu quyết định mở cửa, dữ liệu nhật ký và lịch ghép các phần. [Phân công nhóm](./phanCong.md)

## Công việc của Đằng sau lần ghép ngày 05/12/2026

Mốc tuần 1 đã đạt trên giả lập. Nhóm đã cấp thẻ từ desktop, quẹt vào/ra và tìm đúng hai sự kiện trên portal của Phúc. Mốc tuần 2 còn chờ ca bắt buộc nhập PIN mới ở lượt thứ hai. Dùng hai mã lượt và ca sai PIN trong [biên bản v1](./report_v1.md) làm mốc so sánh khi chạy lại.

| Thứ tự | Đằng phối hợp với ai và làm gì | Bằng chứng để chốt |
| --- | --- | --- |
| 1 · Chốt tuần 2 | Đằng dùng cùng phiên bản backend, một CSDL demo và một địa chỉ API cho cả hai giao diện. Duy sửa ô PIN và hiển thị mã lượt. Phúc đối chiếu nhật ký. | Quẹt IN, chuyển sang OUT rồi bấm khi chưa nhập lại PIN phải giữ cửa đóng. Nhập PIN mới cho lượt OUT thì được phép. Hai lượt được phép có hai mã riêng, khớp giữa desktop và portal. |
| 2 · Nhật ký từ chối và mất mạng | Đằng cùng Duy ghép API gửi bù và biên nhận gửi lại. Phúc bổ sung lọc khoảng giờ, kiểm tra nhật ký. | Một lần sai PIN tạo một dòng DENY. Mất mạng giữ cửa đóng. Khôi phục mạng và gửi bù hai lần chỉ có một dòng. Mất phản hồi sau xác minh phải nhận biên nhận của lượt cũ với `openDoor=false`. |
| 3 · Quản trị thẻ và mở PIN | Đằng bàn giao API trạng thái thẻ cho Phúc và khóa công khai quản trị dùng chung cho Tấn, Duy. Duy chuyển lệnh tại đúng cổng. Phúc bổ sung màn hình khóa thẻ và theo dõi yêu cầu mở PIN. | P02 khóa/mở có hiệu lực ở lượt quẹt kế tiếp. P03 giữ `PENDING` khi thẻ vắng mặt và chỉ chuyển sang `SUCCEEDED` sau biên nhận hợp lệ. Ghi `requestId` và mã lượt kiểm tra sau mở. |
| 4 · Diễn tập | Đằng cùng Phúc chạy lại P01–P06 trên bản ghép, ghi commit, môi trường và mã sự kiện. Tấn, Duy ghi riêng kết quả phần cứng nếu có đầu đọc/thẻ. | Biên bản nêu từng ca đạt, còn lỗi hoặc chưa chạy. Với P06 đã đạt trên giả lập, chỉ cần chạy lại sau khi đổi luồng PIN. |

## Kế hoạch khởi đầu và đầu ra đã dùng để tích hợp

| Thứ tự | Đằng làm gì | Đầu ra để chuyển bước |
| --- | --- | --- |
| 1 · Ngày 1 | Trên nhánh `tv/vu-van-dang`, lập ba đầu việc tích hợp cùng Tấn, Duy và Phúc. Gửi Tấn quy cách ký, Duy luồng challenge/verify và Phúc ví dụ danh sách thẻ/log. Ghi phiên bản thiết bị hoặc giả lập sẽ dùng. | Mỗi người có đầu vào để bắt đầu độc lập. Tấn biết cần giao bộ ba khóa công khai, dữ liệu gốc và chữ ký do applet tạo. |
| 2 · Ngày 1–2 | Dựng PostgreSQL, chuyển lược đồ thành migration đầu tiên và tạo dữ liệu demo giả. Dùng một quản trị viên, hai cổng để thử phân quyền, một thẻ hoạt động và một thẻ khóa. | Khởi tạo được CSDL trống. Đăng ký trùng mã thẻ hoặc gắn cùng khóa cho hai thẻ bị chặn. |
| 3 · Ngày 2–3 | Dựng backend Java 17/Spring Boot 3. Tạo phiên quản trị và xác thực thiết bị theo đặc tả. Làm cấp thẻ và danh sách thẻ trước để desktop cấp phát và portal có thể chạy thử. | Quản trị viên cấp được thẻ. Thiết bị cổng gọi thao tác quản trị bị từ chối. Khóa của thẻ đang hoạt động không bị thay bởi một lần đăng ký lặp. |
| 4 · Ngày 3–4 | Dùng bộ ba của Tấn để xác minh độc lập. Đối chiếu chính xác byte ký, mã hóa Base64, khóa công khai và chữ ký DER. Trả cho Duy một ví dụ thử thách, cho Phúc một trang nhật ký mẫu. | Xác minh được mẫu gốc, từ chối mẫu bị đổi chiều. Ghi rõ kết quả trên thẻ thật hoặc giả lập. |
| 5 · Ngày 5 | Tổ chức chạy thử tuần 1. Chốt lỗi bằng mã lượt, phiên bản applet/desktop/backend và dữ liệu mong đợi. | Một bản ghi chạy thử cho biết phần nào đã ghép được, lỗi còn lại thuộc ai và ngày chạy lại. |

Ba tài liệu dùng để triển khai là [OpenAPI](./docs/openapi.yaml), [lược đồ PostgreSQL](./docs/luocDoCSDL.md) và [giao tiếp với thẻ](./docs/giaoTiepThe.md). OpenAPI quy định dữ liệu trên đường truyền. Lược đồ quy định dữ liệu lưu và các thao tác phải hoàn thành cùng nhau. Tệp giao tiếp thẻ quy định dữ liệu mà applet nhận và trả.

## Logic xử lý nghiệp vụ

1. **Cấp phát.** Tại trạm tin cậy, quản trị viên đăng nhập, đặt thẻ lên đầu đọc, khởi tạo và đọc lại mã thẻ cùng khóa công khai. Backend kiểm tra quyền, kiểm tra đúng loại khóa rồi ghi thẻ và nhật ký quản trị trong một giao dịch. Hồ sơ cư dân, PIN và khóa AES thuộc applet.
2. **Bắt đầu quẹt.** Desktop tạo một `eventId` mới cho mỗi lần trình thẻ. Backend nhận diện cổng từ thông tin xác thực, tạo thử thách ngẫu nhiên 60 giây và gắn với mã lượt, thẻ, cổng, chiều. Khi gửi lại yêu cầu, desktop giữ nguyên `eventId`. Duy chuyển đúng byte cần ký cho applet sau khi người dùng nhập PIN.
3. **Xét quyền.** Backend dựng lại thông điệp từ thử thách đã lưu và xác minh bằng khóa của thẻ đã cấp. Trong giao dịch xét quyền, kiểm tra lại cổng, trạng thái hiện tại của thẻ, hạn dùng và việc sử dụng thử thách. Ghi quyết định, tiêu thụ thử thách của lượt hợp lệ về ngữ cảnh và commit trước khi gửi phản hồi. Việc khóa thẻ cùng lúc với xét quyền phải được sắp thứ tự bằng khóa giao dịch.
4. **Mở cửa đúng một lần.** Desktop chỉ kích cửa khi nhận phản hồi lần đầu có `openDoor=true` cho lượt còn chờ và đúng thẻ/cổng. Lưu dấu đã xử lý trước khi kích cửa. Hai bản gửi giống nhau nhận cùng kết quả nghiệp vụ, nhưng biên nhận lặp luôn có `openDoor=false`. Nếu phản hồi đầu bị mất và chỉ còn biên nhận, người dùng quẹt lượt mới. Log ALLOW ghi quyết định cho phép, không xác nhận rằng cửa vật lý đã mở.
5. **Ghi nhận thất bại và gửi bù.** Nếu nhập sai PIN hoặc mất mạng trước khi gửi xác minh, cửa giữ đóng. Desktop ghi một sự kiện từ chối và đồng bộ theo mã lượt khi có mạng. Nếu đã gửi xác minh nhưng mất phản hồi, gửi lại chính yêu cầu xác minh để lấy biên nhận. Cùng mã lượt nhưng nội dung mâu thuẫn trả lỗi xung đột và giữ nguyên bản ghi gốc.
6. **Hai thao tác mở khóa.** Với khóa quản trị, backend đổi trạng thái thẻ và ghi ai đã đổi; lượt xét quyền sau đó dùng trạng thái mới. Với khóa do sai PIN, backend tạo lệnh có chữ ký dành cho đúng thẻ và cổng. Desktop chuyển lệnh khi thẻ có mặt. Backend chỉ xác nhận kết quả sau khi kiểm tra biên nhận có chữ ký của thẻ. Mở khóa PIN chỉ khôi phục lượt thử, chủ thẻ vẫn phải nhập PIN đúng để quẹt.

## Thứ tự ghép và nghiệm thu

| Mốc | Thứ tự công việc | Điều kiện đạt |
| --- | --- | --- |
| **Tuần 2** | Ghép cấp phát với Tấn và Duy → phát thử thách → kiểm chữ ký và quyết định → tra nhật ký với Phúc. | Hai lượt IN/OUT có hai PIN, hai thử thách, hai sự kiện. Đổi chiều hoặc dùng chữ ký thẻ khác bị từ chối. |
| **Tuần 3** | Ghép khóa quản trị, mở khóa PIN, đồng bộ lỗi tại cổng và xử lý gửi lại. Chạy thử đồng thời hai bản sao của yêu cầu xác minh. | Thẻ bị khóa sau khi nhận thử thách vẫn bị từ chối. Chỉ một phản hồi được phép kích cửa. Sự kiện ngoại tuyến gửi hai lần có đúng một dòng. Cổng khác không thể nhận lệnh mở PIN dành cho cổng đã chỉ định. |
| **Tuần 4** | Để một thành viên khác dựng hệ thống từ CSDL trống và nạp seed. Chạy lại các ca với cùng phiên bản. Chốt tài liệu API, migration, dữ liệu demo và hướng dẫn chạy. | Phúc tra được log theo mã lượt, phân biệt chờ mở PIN với đã mở thành công. Đằng ghi phiên bản, môi trường, ca đạt và các giới hạn phần cứng thực tế. |

Đầu tuần, Đằng ghi từng đầu ra thành Issue với người nhận và tiêu chí kiểm tra. Khi review, đổi giao diện cần cập nhật OpenAPI cùng PR và nhờ thành viên gọi API chạy lại ví dụ liên quan. Cuối tuần, Đằng chủ trì chạy thử, Phúc ghi kết quả, Tấn và Duy xác nhận hành vi trên thẻ và desktop. [Quy trình GitHub](./huongDanGitHub.md)
