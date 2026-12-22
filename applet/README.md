# Applet thẻ ra vào: Smart Card và mật mã

**Phụ trách: Nguyễn Đình Tấn.** Applet Java Card Classic cài đặt giao thức v1 trong [giaoTiepThe.md](../docs/giaoTiepThe.md): PIN 6 chữ số khóa sau 3 lần sai, hồ sơ 5 trường mã hóa AES-128-GCM bằng khóa dẫn xuất từ PIN, PIN lưu trên thẻ dưới dạng băm SHA-256 có salt (không lưu PIN rõ), thẻ tự sinh cặp khóa RSA-1024 và ký lượt quẹt bằng RSA-SHA256 một lần cho mỗi lần nhập PIN, và mở khóa PIN bằng lệnh quản trị có chữ ký.

| Thư mục | Nội dung |
| --- | --- |
| `src/vn/chungcu/smartcard/applet/` | `AccessCardApplet` (xử lý APDU), `ProfileCrypto` (HMAC, PBKDF2, AES-GCM), `P256` (tham số đường cong) |
| `test/vn/chungcu/smartcard/applet/` | `AppletTest` (các ca kiểm thử), `MauTuan1` (sinh bộ mẫu bàn giao), `CryptoProbeApplet` (chỉ dùng để đối chiếu mật mã) |
| `tools/build-jcardsim.ps1` | Dựng `lib/jcardsim-3.0.5.jar` từ mã nguồn jCardSim |

## Chạy trên giả lập

Cần JDK 17 trở lên và git. jCardSim 2.2.2 không có ECDSA-SHA256 và đường cong P-256, còn jCardSim 3.x không có trên Maven Central. Vì vậy lần đầu phải dựng jCardSim 3.0.5 từ mã nguồn (chỉ một lần):

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-jcardsim.ps1
```

Script này tải Java Card API 3.0.5 từ kho [oracle_javacard_sdks](https://github.com/martinpaljak/oracle_javacard_sdks) và các thư viện từ Maven Central. Sau đó nó biên dịch jCardSim ở một commit cố định rồi gộp thành `lib/jcardsim-3.0.5.jar`. Tệp jar không được đưa lên git, mỗi máy tự dựng.

**Bản vá bộ sinh số ngẫu nhiên.** jCardSim gốc dùng một bộ sinh SHA1 không có hạt giống cho cả sinh khóa lẫn ký ECDSA. Hậu quả là mọi thẻ giả lập trùng khóa riêng (backend sẽ chặn thẻ thứ hai vì trùng fingerprint), và mọi chữ ký dùng `k` bằng khóa riêng nên lộ khóa. Script chép [tools/patch/SecureRandomNullProvider.java](tools/patch/SecureRandomNullProvider.java) đè lên mã nguồn để dùng `SecureRandom` của JVM. Ca kiểm thử *Mỗi thẻ có khóa riêng* sẽ báo lỗi nếu jar chưa được vá. Thẻ thật dùng bộ sinh ngẫu nhiên phần cứng nên không bị lỗi này.

Nếu đường dẫn thư mục có dấu tiếng Việt (ví dụ `T:\Thẻ Thông Minh`), Java trên Windows không mở được tệp theo đường dẫn tuyệt đối. Các tệp `.bat` dùng đường dẫn tương đối nên vẫn chạy được khi mở từ thư mục `applet`.

| Lệnh | Việc |
| --- | --- |
| `test.bat` | Biên dịch rồi chạy toàn bộ ca kiểm thử. Thoát mã 1 nếu có ca lỗi. |
| `mau.bat` | Sinh bộ mẫu tuần 1 vào `mau/mauTuan1.json` |
| `build.bat` | Chỉ biên dịch vào `out/` |

## Cá nhân hóa

Thẻ được cá nhân hóa một lần, lúc cài applet tại trạm phát hành. Phần *applet data* trong tham số cài đặt có dạng:

```
độ dài mã thẻ (1) | mã thẻ ASCII (1–32) | khóa công khai quản trị SEC1 (65, bắt đầu 04) | PIN ban đầu (6 chữ số ASCII)
```

Với P-256, 65 byte SEC1 chính là 65 byte cuối của khóa SPKI DER mà backend in ra. Khi cài, thẻ tự sinh cặp khóa RSA-1024, bí mật thiết bị 32 byte, salt 16 byte và tiền tố IV 4 byte, rồi chỉ lưu `SHA-256(bí mật thiết bị ‖ salt ‖ PIN)` thay cho PIN ban đầu. Khóa quản trị vẫn là điểm ECDSA P-256 như trên. Cài không có tham số thì thẻ ở trạng thái mới: GET_INFO trả `01 00 00 00`, các lệnh còn lại trả `6985`.

## Thẻ giả lập cho desktop và khóa quản trị dùng chung

Lệnh mở khóa PIN chỉ chạy được khi thẻ được cá nhân hóa bằng đúng khóa công khai quản trị của backend. Nếu backend sinh khóa tạm mỗi lần khởi động, hoặc desktop dựng thẻ bằng khóa ngẫu nhiên, thẻ sẽ trả `6982` cho mọi lệnh `SC1-UNBLOCK`.

1. **Sinh một cặp khóa dev dùng chung.** Chỉ làm một lần, ở máy chạy backend, từ thư mục `applet`:

   ```powershell
   java tools\TaoKhoaQuanTri.java
   ```

   Lệnh ghi `khoa/quanTri-rieng.pem` (PKCS#8, chỉ cho backend) và `khoa/quanTri-congKhai.pem` (SPKI, cho thẻ). Thư mục `khoa/` nằm trong `.gitignore`, không commit khóa riêng. Nếu đã có khóa, lệnh từ chối ghi đè, vì đổi khóa thì các thẻ đã cấp không nhận lệnh mở khóa nữa.
2. **Backend.** Trước khi chạy `mvnw spring-boot:run`, đặt `$env:APP_MANAGEMENT_PRIVATE_KEY_PEM = Get-Content -Raw <đường dẫn quanTri-rieng.pem>`.
3. **Desktop.** Đặt `$env:SC_ADMIN_PUBLIC_KEY_FILE = <đường dẫn quanTri-congKhai.pem>`, rồi dựng thẻ bằng `vn.chungcu.smartcard.sim.SimulatedCard`, không dùng `TestCard` của bộ kiểm thử:

   ```java
   SimulatedCard card = new SimulatedCard(cardId, SimulatedCard.adminPublicKeyFromEnvironment(), pin);
   byte[] response = card.transmit(apdu);   // APDU nguyên dạng, trả dữ liệu kèm SW1 SW2
   card.reinsert();                         // rút thẻ rồi cắm lại
   ```

   Khóa công khai nhận dạng PEM, Base64 SPKI hoặc hex SEC1. Thứ tự đọc là thuộc tính JVM `sc.admin.publicKey`, rồi biến `SC_ADMIN_PUBLIC_KEY_PEM`, rồi tệp do `sc.admin.publicKeyFile` hoặc `SC_ADMIN_PUBLIC_KEY_FILE` chỉ tới. Chưa cấu hình thì báo lỗi rõ ràng, không tự sinh khóa ngẫu nhiên. Khi biên dịch desktop, thêm `applet\simn\chungcu\smartcard\sim\SimulatedCard.java` vào danh sách nguồn. Lớp này nằm ngoài `src/` để không lẫn vào bản CAP của thẻ thật.

Thẻ thật dùng cùng khóa công khai này trong tham số `--params` lúc cài (xem mục Cá nhân hóa).

## Bảng lệnh APDU

AID `F0 53 43 43 01 01`. Lệnh chọn: `00 A4 04 00 06 F0 53 43 43 01 01 00`. Các lệnh dưới đây dùng CLA `80`, P2 `00` và short APDU; khi chờ dữ liệu, đặt Le `00`.

| INS | Lệnh | P1 | Dữ liệu gửi | Trả về khi 9000 | Cần PIN |
| --- | --- | --- | --- | --- | --- |
| 10 | GET_INFO | 00 | — | `01` · trạng thái cấp (00/01) · lượt PIN còn lại · độ dài mã thẻ · mã thẻ | Không |
| 11 | GET_PUBLIC_KEY | 00 | — | `00 80` · modulus RSA 128 byte · số mũ công khai | Không |
| 20 | VERIFY_PIN | 01 ký · 02 đọc · 03 ghi · 04 đổi PIN | 6 chữ số ASCII | — | — |
| 21 | CHANGE_PIN | 00 | PIN mới, 6 chữ số ASCII | — | P1 = 04 |
| 30 | READ_PROFILE | 00 | — | Hồ sơ 5 trường | P1 = 02 |
| 31 | WRITE_PROFILE | 00 | Hồ sơ 5 trường | — | P1 = 03 |
| 40 | SIGN_ACCESS | 00 | `SC1\|challengeId\|nonce\|cardId\|gateId\|IN/OUT` | Chữ ký RSA-SHA256 PKCS#1 v1.5 (128 byte) | P1 = 01 |
| 50 | UNBLOCK_PIN | 00 | độ dài thông điệp (1) · `SC1-UNBLOCK\|…` · chữ ký DER của backend | `01` · chữ ký RSA 128 byte của thẻ trên `SC1-ACK\|…\|SUCCEEDED` | Không |

**Hồ sơ** gồm 5 trường theo thứ tự `maCD`, `maphong`, `hoten`, `sdt`, `biensoxe`. Mỗi trường là một byte độ dài rồi các byte UTF-8. Giới hạn lần lượt là 32, 16, 96, 20 và 16 byte; tổng tối đa 185 byte. Bốn trường đầu không được rỗng; `biensoxe` rỗng nghĩa là chưa đăng ký xe. Thẻ từ chối UTF-8 sai chuẩn và ký tự điều khiển. Việc chuẩn hóa NFC do desktop làm trước khi gửi.

**Quyền một lần.** VERIFY_PIN thành công cấp quyền cho đúng **một lệnh kế tiếp** cùng mục đích với P1. Mọi lệnh khác đều xóa quyền này, kể cả GET_INFO, lệnh lỗi hay VERIFY_PIN mới. Chọn lại applet, bỏ chọn hoặc rút thẻ cũng xóa quyền. Vì vậy hai lượt quẹt liên tiếp luôn cần hai lần nhập PIN.

**Thông điệp ký.** Thẻ kiểm tra tiền tố `SC1|` và các trường sau:
- UUID chữ thường có gạch nối;
- nonce đúng 43 ký tự Base64url;
- mã thẻ trùng với mã của chính thẻ;
- mã cổng 1–32 ký tự `A-Z a-z 0-9 _ -`;
- chiều đúng là `IN` hoặc `OUT` và nằm ở cuối chuỗi.

Thẻ ký đúng dãy byte nhận được bằng `ALG_RSA_SHA_256_PKCS1`, tức là thẻ tự băm SHA-256. Chữ ký RSA PKCS#1 v1.5 là tất định: cùng thông điệp cho cùng chữ ký. Desktop gửi thông điệp nguyên vẹn, không băm trước.

**Mở khóa PIN.** Thông điệp có dạng `SC1-UNBLOCK|requestId|cardId|targetGateId|sequence`. `sequence` là số thập phân từ 1 đến 4294967295, không có số 0 đầu, và phải lớn hơn số đã xử lý. Khi nhận lại đúng lệnh cuối cùng đã xử lý, thẻ trả lại biên nhận đã lưu. Thẻ cập nhật mức thử về 3, số thứ tự và biên nhận trong cùng một giao dịch bền. Thẻ chỉ tạo kết quả `SUCCEEDED`; giá trị `FAILED` để dành cho phiên bản sau.

## Mã phản hồi

| SW | Ý nghĩa |
| --- | --- |
| 9000 | Thành công |
| 63C2 / 63C1 | PIN sai, còn 2 / 1 lượt |
| 6983 | PIN đã khóa, kể cả ngay ở lần sai thứ ba |
| 6982 | Thiếu quyền một lần đúng mục đích, hoặc chữ ký quản trị sai |
| 6985 | Thẻ chưa cấp, chưa có hồ sơ, số thứ tự mở khóa đã cũ, hoặc hết miền đếm IV |
| 6984 | Bản ghi hồ sơ không qua kiểm tra tag (dữ liệu trên thẻ hỏng; không xảy ra khi thẻ hoạt động bình thường) |
| 6700 | Sai độ dài: PIN khác 6 byte, hồ sơ rỗng hoặc dài quá 185 byte, dữ liệu mở khóa thiếu |
| 6A80 | Sai nội dung: PIN có ký tự khác chữ số, hồ sơ sai định dạng, thông điệp ký sai cấu trúc hoặc không phải của thẻ này |
| 6A86 / 6D00 / 6E00 | Sai P1/P2 / INS chưa hỗ trợ / CLA khác 80 |

PIN sai định dạng (`6700`, `6A80`) không bị trừ lượt thử.

## Thiết kế lưu trữ và mật mã

- **Bộ đếm PIN.** Thẻ ghi bền việc giảm một lượt *trước* khi so sánh, giống `OwnerPIN`. Rút thẻ giữa chừng vẫn mất lượt đó. Nhập đúng thì đặt lại mức thử về 3. Phép so sánh chạy trong thời gian cố định.
- **Khóa hồ sơ.** Khóa được tính như sau:

  ```
  P = HMAC-SHA-256(bí mật thiết bị, PIN)
  khóa = PBKDF2-HMAC-SHA-256(P, salt, 10.000 vòng)[0..16)
  ```

  Khóa chỉ nằm trong RAM, chỉ được dẫn xuất khi VERIFY_PIN với P1 = 02, 03 hoặc 04, và bị xóa sau lệnh kế tiếp.
- **AES-GCM.** IV gồm tiền tố ngẫu nhiên 4 byte và bộ đếm 8 byte. Thẻ ghi bền giá trị đếm mới trước khi mã hóa. AAD là `SC1-PROFILE|cardId`; tag dài 16 byte. Thẻ chỉ dùng AES-ECB và SHA-256 có sẵn rồi tự tính GHASH, nên không cần thẻ hỗ trợ `AEADCipher` (Java Card 3.0.5).
- **Đổi PIN và ghi hồ sơ nguyên tử.** Thẻ có hai khe, mỗi khe gồm PIN, salt và bản ghi. Thao tác mới được ghi trọn vào khe dự phòng, rồi đổi một byte `activeSlot`. Phép ghi một byte là nguyên tử, nên rút thẻ ở bất kỳ thời điểm nào vẫn đọc được trạng thái trước hoặc sau. Bộ đếm sai PIN và bộ đếm IV lưu riêng, ngoài hai khe.

## Ca kiểm thử (`test.bat`)

Kết quả hiện tại trên jCardSim 3.0.5 đã vá: **272 kiểm tra đạt, 0 lỗi**.

| Nhóm | Kiểm tra |
| --- | --- |
| Thẻ mới và cá nhân hóa | GET_INFO; GET_PUBLIC_KEY trả khóa RSA-1024 bọc được thành SPKI; sai P1/P2/INS/CLA |
| Ký lượt quẹt | Hàm xác minh chép từ `EcKeyService.verifyDerSignature` của backend nhận bản gốc, từ chối bản đổi chiều/đổi cổng; ký lần hai cần PIN mới |
| Quyền một lần | Sai mục đích, bị lệnh khác hoặc dữ liệu lỗi tiêu thụ, mất khi chọn lại hoặc rút thẻ |
| Cấu trúc thông điệp | Sai thẻ, UUID chữ hoa, nonce sai độ dài/ký tự, cổng dài 33, chiều `in`, thừa ký tự, tiền tố khác |
| PIN | Sai 2 lần, rút/cắm, sai lần 3 thì khóa; PIN đúng đặt lại 3 lượt; sai định dạng không trừ lượt |
| Băm PIN | Soi bộ nhớ bền: không có trường PIN rõ, PIN không xuất hiện; băm khớp SHA-256(bí mật ‖ salt ‖ PIN); hai thẻ cùng PIN khác băm; đổi PIN tạo salt mới |
| Hồ sơ | Tên tiếng Việt, biển số rỗng, hồ sơ 185 byte; 13 kiểu hồ sơ sai đều bị từ chối và giữ nguyên hồ sơ cũ |
| Nghiệm thu | Sửa biển số → đổi PIN → rút/cắm → PIN cũ bị từ chối, PIN mới đọc đủ 5 trường |
| Mở khóa PIN | Biên nhận xác minh được bằng khóa của thẻ; gửi lại trả đúng biên nhận cũ; số thứ tự cũ, sai chữ ký, sai thẻ, số sai định dạng bị từ chối; số tối đa 4294967295 |
| Thẻ giả lập cho desktop | `SimulatedCard` nhận khóa PEM của backend; khóa riêng PKCS#8 PEM ký lệnh như backend thì mở khóa được, biên nhận xác minh được; khóa khác bị `6982`; đọc khóa từ PEM, Base64, hex, thuộc tính JVM và tệp; từ chối điểm ngoài đường cong, khóa P-384, PIN và mã thẻ sai |
| Ngẫu nhiên | Hai thẻ có modulus RSA khác nhau; chữ ký RSA dài 128 byte |
| Mật mã | HMAC, PBKDF2 (1 đến 10.000 vòng) và AES-GCM (nhiều độ dài AAD và dữ liệu, kể cả rỗng) khớp `javax.crypto`; sửa một byte thì giải mã bị từ chối |

## Việc còn lại

- **Thẻ thật.** Cần kiểm tra thẻ hỗ trợ `ALG_RSA_CRT` 1024 bit, `ALG_RSA_SHA_256_PKCS1`, `ALG_ECDSA_SHA_256` (xác minh lệnh quản trị), `ALG_SHA_256` và AES-128 (tức Java Card từ 3.0.1). Cần đổi sang CAP bằng Java Card SDK, ví dụ qua [ant-javacard](https://github.com/martinpaljak/ant-javacard), và cài bằng [GlobalPlatformPro](https://github.com/martinpaljak/GlobalPlatformPro) với tham số `--params` theo mục Cá nhân hóa.
- **Thời gian PBKDF2.** Với 10.000 vòng, mỗi lần dẫn xuất khóa tốn khoảng 40.000 lần nén SHA-256; trên thẻ thật có thể mất hàng chục giây. Nếu vượt thời gian chờ, nhóm cần chốt số vòng thấp hơn (hằng `PBKDF2_ITERATIONS`) hoặc trình diễn trên giả lập.
- **Khóa quản trị cho bản demo chung.** Đã có công cụ sinh khóa và `SimulatedCard` (mục *Thẻ giả lập cho desktop*). Đằng cần chạy backend với `APP_MANAGEMENT_PRIVATE_KEY_PEM`, và Duy cần chuyển `SimCardBridge` sang `SimulatedCard`. Nếu không, lệnh mở khóa PIN của backend vẫn bị thẻ giả lập từ chối.
