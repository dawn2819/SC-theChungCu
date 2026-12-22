# Giao tiếp giữa thẻ, đầu đọc và backend

**Tấn** phụ trách applet và các mẫu byte. **Duy** gửi APDU qua đầu đọc, chuyển đổi dữ liệu giữa thẻ và HTTP. **Đằng** xác minh chữ ký và cấp lệnh quản trị. Đây là giao thức v1 của bản demo. API HTTP tương ứng nằm trong [đặc tả OpenAPI](./openapi.yaml).

## APDU dùng cho bản demo

AID cục bộ dùng khi thử nghiệm là `F0 53 43 43 01 01`. Lệnh chọn applet là `00 A4 04 00 06 F0 53 43 43 01 01 00`. Các lệnh sau khi chọn dùng CLA `80`, P2 `00` và short APDU. Các giá trị INS và P1 trong bảng dùng hệ thập lục phân. Mỗi lệnh nhận tối đa 255 byte, mỗi phản hồi tối đa 256 byte dữ liệu kèm hai byte trạng thái SW. Duy đặt Le bằng `00` khi chờ dữ liệu. Các cấu trúc bên dưới đều vừa một APDU.

| INS | Lệnh và P1 | Dữ liệu gửi | Dữ liệu trả về khi SW = 9000 |
| --- | --- | --- | --- |
| 10 | GET_INFO, 00 | Rỗng | Phiên bản 1 byte (01), trạng thái cấp phát 1 byte (00 mới, 01 đã cấp), số lượt thử PIN còn lại 1 byte, độ dài mã thẻ 1 byte, rồi mã thẻ ASCII. Với thẻ mới, số lượt và độ dài bằng 0. |
| 11 | GET_PUBLIC_KEY, 00 | Rỗng | Khóa công khai RSA-1024 của thẻ: độ dài modulus 2 byte (`00 80`), modulus 128 byte, rồi số mũ công khai (thường `01 00 01`). Desktop bọc khóa thành SPKI RSA PEM và đăng ký với thuật toán `RSA_SHA256`. |
| 20 | VERIFY_PIN, P1 chọn thao tác | 6 chữ số ASCII | Rỗng. P1 = 01 cho ký lượt quẹt, 02 cho đọc hồ sơ, 03 cho ghi hồ sơ, 04 cho đổi PIN. |
| 21 | CHANGE_PIN, 00 | PIN mới, 6 chữ số ASCII | Rỗng. Thẻ dùng quyền 04 vừa cấp để đổi PIN và mã hóa lại hồ sơ trong một lần cập nhật. |
| 30 | READ_PROFILE, 00 | Rỗng | Đủ 5 trường theo định dạng hồ sơ bên dưới. |
| 31 | WRITE_PROFILE, 00 | Đủ 5 trường theo định dạng hồ sơ | Rỗng. Thẻ kiểm tra toàn bộ trường trước khi thay hồ sơ. |
| 40 | SIGN_ACCESS, 00 | Chuỗi byte của một lượt quẹt theo mục tiếp theo | Chữ ký RSA-SHA256 PKCS#1 v1.5, đúng 128 byte. Desktop mã hóa các byte chữ ký thành Base64 chuẩn để gửi lên API. |
| 50 | UNBLOCK_PIN, 00 | Một byte độ dài thông điệp, thông điệp quản trị ASCII, rồi toàn bộ chữ ký DER của backend | Một byte kết quả (01 thành công, 02 thất bại), tiếp theo là chữ ký RSA 128 byte của thẻ cho biên nhận. |

Quyền do VERIFY_PIN cấp chỉ dùng cho **một lệnh kế tiếp đúng mục đích**. Mỗi lần thử thực thi tiêu thụ quyền, kể cả khi dữ liệu lệnh sai. Lệnh khác, VERIFY_PIN mới, bỏ chọn hoặc rút thẻ đều xóa quyền cũ và khóa AES tạm trong RAM. Nhập sai PIN giảm bộ đếm trên thẻ ngay cả khi rút thẻ giữa chừng. Nhập đúng đặt lại mức thử là 3. Lần sai thứ ba chuyển sang khóa PIN. Các lệnh GET_INFO và UNBLOCK_PIN vẫn dùng được khi khóa PIN.

| SW | Ý nghĩa cho desktop |
| --- | --- |
| 9000 | Lệnh hoàn tất. Với UNBLOCK_PIN, đọc thêm byte kết quả và chuyển biên nhận tới backend. |
| 63C2 / 63C1 | PIN sai, còn tương ứng 2 hoặc 1 lượt. |
| 6983 | PIN đã khóa (bao gồm lần sai thứ ba). |
| 6982 | Thiếu quyền dùng một lần hoặc chữ ký quản trị không hợp lệ. |
| 6985 | Trạng thái không phù hợp, ví dụ chưa cấp thẻ, chưa ghi hồ sơ hoặc thứ tự lệnh mở PIN đã cũ. |
| 6700 / 6A80 | Sai độ dài / nội dung dữ liệu. |
| 6A86 / 6D00 / 6E00 | Sai P1/P2 / INS chưa hỗ trợ / CLA chưa hỗ trợ. |

## Một lượt quẹt

Backend tạo nội dung ký bằng ASCII theo đúng thứ tự `SC1|challengeId|nonce|cardId|gateId|direction`. Ký tự phân cách là byte 7C. Chuỗi kết thúc ngay sau chiều `IN` hoặc `OUT`. UUID ở dạng chữ thường có dấu gạch nối. Nonce gồm 32 byte ngẫu nhiên, biểu diễn bằng 43 ký tự Base64url bỏ padding. Mã thẻ, mã cổng dài 1–32 byte ASCII thuộc tập chữ, số, gạch dưới và gạch nối.

Duy lấy đúng byte cần ký từ phản hồi cấp thử thách, kiểm tra mã thẻ, cổng, chiều với lượt đang chờ, sau đó gửi VERIFY_PIN và SIGN_ACCESS. Applet kiểm tra cấu trúc và mã thẻ của chính nó. Thuật toán là ECDSA P-256 với SHA-256 trên chính dãy byte này. Nếu thư viện ký tự băm SHA-256, chuyển thông điệp nguyên vẹn vào thư viện, tránh băm lần thứ hai. Backend dùng khóa công khai đã cấp phát và nội dung do backend lưu để xác minh. Mỗi thử thách tồn tại 60 giây, dùng một lần.

## Cấp thẻ, hồ sơ và đổi PIN

1. Tại trạm phát hành do quản trị viên kiểm soát, Tấn cài/cá nhân hóa applet qua kênh quản trị của thẻ. Tham số cá nhân hóa ứng dụng gồm một byte độ dài mã thẻ, mã thẻ ASCII, điểm công khai quản trị SEC1 65 byte và PIN ban đầu 6 byte. Dùng chức năng cá nhân hóa của thẻ hoặc trình giả lập cho bước này. Các APDU ở cổng chỉ dùng sau khâu phát hành. Thẻ sinh cặp khóa RSA-1024 riêng (`KeyPair.ALG_RSA_CRT`) và một bí mật thiết bị 32 byte ngay trên thẻ; khóa bí mật không bao giờ rời thẻ.
2. Duy đọc mã thẻ và khóa công khai. Tại trạm cấp phát, chủ thẻ nhập PIN để ghi hồ sơ đầu tiên. Quản trị viên đăng ký mã thẻ và khóa công khai với backend qua API cấp thẻ. Chỉ bàn giao sau khi đọc lại hồ sơ và nhận xác nhận đăng ký.
3. Hồ sơ gồm đúng năm giá trị theo thứ tự `maCD`, `maphong`, `hoten`, `sdt`, `biensoxe`. Mỗi giá trị gồm một byte độ dài, rồi các byte UTF-8 chuẩn hóa NFC. Giới hạn tương ứng là 32, 16, 96, 20 và 16 **byte**. Bốn trường đầu bắt buộc có giá trị. Độ dài 0 cho biển số nghĩa là chưa đăng ký xe. Lưu số điện thoại như chuỗi để giữ số 0 đầu tiên. Kích thước hồ sơ tối đa 185 byte.
4. **PIN không lưu nguyên văn.** Thẻ chỉ giữ `SHA-256(bí mật thiết bị ‖ salt ‖ PIN)` của khe đang dùng. VERIFY_PIN băm PIN nhận được rồi so sánh thời gian hằng với giá trị đã lưu. Salt ngẫu nhiên 16 byte, tạo mới mỗi lần đổi PIN, nên cùng một PIN trên hai thẻ hoặc trước/sau khi đổi cho ra băm khác nhau. Bí mật thiết bị không rời thẻ nên không dò được PIN bằng bảng tra sẵn kể cả khi đọc được bộ nhớ bền.
5. Applet dùng chính salt này cho khóa hồ sơ. Mật liệu đầu vào PBKDF2 là HMAC-SHA-256 với khóa là bí mật thiết bị và thông điệp là 6 byte PIN. PBKDF2-HMAC-SHA-256 dùng salt này, **10.000 vòng cho cấu hình demo**, lấy 16 byte đầu ra làm khóa AES-128. Tấn đo thời gian đọc, ghi và đổi PIN trên thiết bị trong tuần 1. Khi thiết bị thiếu thuật toán hoặc vượt thời hạn phản hồi, nhóm trình diễn trên giả lập hỗ trợ cấu hình đã chốt.
6. Dùng AES-GCM với tag 16 byte. IV 12 byte gồm tiền tố ngẫu nhiên 4 byte tạo khi cấp thẻ và bộ đếm 8 byte big-endian tăng dần suốt vòng đời thẻ. Thẻ giữ chỗ giá trị đếm mới trong bộ nhớ bền trước khi mã hóa, kể cả khi lần ghi sau đó bị gián đoạn. Khi hết miền đếm, dừng ghi và cấp lại thẻ. Dữ liệu xác thực bổ sung là ASCII `SC1-PROFILE|cardId`, thay cardId bằng mã thực. Bản ghi chứa IV, bản mã và tag. Chỉ trả hồ sơ nếu tag hợp lệ.
7. Khi đổi PIN, thẻ giải mã bằng khóa cũ trong RAM, tạo salt mới và ghi bản mã mới vào vùng dự phòng. Trong cùng giao dịch bền, cập nhật băm PIN, salt và con trỏ chọn bản ghi mới. Nếu bị rút thẻ, lần sau đọc được một trong hai trạng thái hoàn chỉnh. Bộ đếm nhập sai PIN và bộ đếm IV có quy tắc lưu bền độc lập. [Java Card OwnerPIN](https://docs.oracle.com/en/java/javacard/3.2/jcapi/api_classic/javacard/framework/OwnerPIN.html) · [AES-GCM](https://csrc.nist.gov/pubs/sp/800/38/d/final) · [PBKDF2](https://www.rfc-editor.org/rfc/rfc8018)

## Mở khóa PIN và xác nhận kết quả

Backend ký thông điệp ASCII `SC1-UNBLOCK|requestId|cardId|targetGateId|sequence` bằng khóa quản trị ECDSA P-256. Mỗi thẻ có số thứ tự riêng từ 1 đến 4294967295, dạng thập phân không thêm số 0 đầu. Khóa quản trị vẫn là ECDSA P-256; chỉ khóa của thẻ là RSA. Desktop lấy lệnh dành cho đúng cổng, chuyển thông điệp và chữ ký DER vào INS 50. Thẻ kiểm tra chữ ký bằng khóa quản trị đã cài lúc cá nhân hóa, đối chiếu mã thẻ và yêu cầu số thứ tự mới lớn hơn số đã xử lý.

Với lệnh hợp lệ, thẻ tạo biên nhận trên chuỗi ASCII `SC1-ACK|requestId|cardId|targetGateId|sequence|outcome`. Giá trị outcome là `SUCCEEDED` hoặc `FAILED`. Với kết quả thành công, thẻ khôi phục 3 lượt thử PIN hiện tại. Thẻ cập nhật trạng thái, số thứ tự và biên nhận đã ký trong cùng giao dịch bền. INS 50 trả lại biên nhận đã lưu khi nhận lại nguyên lệnh cuối cùng đã xử lý. Nếu sai chữ ký hay sai thẻ, trả SW lỗi và desktop báo lỗi cục bộ. Backend chỉ kết thúc yêu cầu sau khi kiểm tra chữ ký biên nhận của thẻ. Việc mở khóa quản trị trên portal tác động riêng đến trạng thái cấp quyền tại backend.

## Mẫu cần bàn giao trong tuần 1

- Tấn giao cho Duy và Đằng một mã thẻ, khóa công khai, chuỗi byte thử thách, chữ ký DER và kết quả VERIFY_PIN trên thẻ hoặc giả lập. Bộ mẫu gồm đủ dữ liệu để thử cả bản gốc và bản thay chiều.
- Duy ghi lại một cặp lệnh/phản hồi đã che PIN cho chọn thẻ, đọc mã và ký. Hai người đối chiếu số byte của tên tiếng Việt, trạng thái sau lần sai thứ ba và kết quả rút thẻ sau VERIFY_PIN.
- Đằng xác minh mẫu gốc, từ chối bản thay chiều và cấp một lệnh mở PIN mẫu. Tấn và Duy trả biên nhận có chữ ký để kiểm tra chiều ngược lại.
