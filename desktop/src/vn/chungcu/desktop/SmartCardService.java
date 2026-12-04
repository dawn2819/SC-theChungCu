package vn.chungcu.desktop;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

public class SmartCardService {
    public record CardInfo(
        int protocolVersion,
        boolean provisioned,
        int triesRemaining,
        String cardId
    ) {}

    public record ResidentProfile(
        String maCD,
        String maphong,
        String hoten,
        String sdt,
        String biensoxe
    ) {}

    private static final int PURPOSE_SIGN = 0x01;
    private static final int PURPOSE_READ_PROFILE = 0x02;
    private static final int PURPOSE_WRITE_PROFILE = 0x03;
    private static final int PURPOSE_CHANGE_PIN = 0x04;

    private static final byte[] SPKI_P256_PREFIX =
            HexFormat.of().parseHex("3059301306072a8648ce3d020106082a8648ce3d030107034200");

    private final CardTransport transport;

    public SmartCardService(CardTransport transport) {
        this.transport = transport;
    }

    public CardInfo getInfo() throws Exception {
        byte[] data = sendApdu(0x10, 0x00, null, "Đọc thông tin thẻ");
        int version = data[0] & 0xFF;
        boolean provisioned = (data[1] & 0xFF) == 0x01;
        int triesRemaining = data[2] & 0xFF;
        int cardIdLen = data[3] & 0xFF;
        String cardId = new String(data, 4, cardIdLen, StandardCharsets.UTF_8);
        return new CardInfo(version, provisioned, triesRemaining, cardId);
    }

    public String getPublicKeyPem() throws Exception {
        byte[] point = sendApdu(0x11, 0x00, null, "Đọc khóa công khai");
        if (point.length != 65 || point[0] != 0x04) {
            throw new RuntimeException("Điểm khóa công khai SEC1 không hợp lệ (độ dài " + point.length + ").");
        }
        byte[] spkiDer = new byte[SPKI_P256_PREFIX.length + point.length];
        System.arraycopy(SPKI_P256_PREFIX, 0, spkiDer, 0, SPKI_P256_PREFIX.length);
        System.arraycopy(point, 0, spkiDer, SPKI_P256_PREFIX.length, point.length);

        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(spkiDer);
        return "-----BEGIN PUBLIC KEY-----\n" + body + "\n-----END PUBLIC KEY-----";
    }

    public byte[] signAccess(String pin, String asciiPayload) throws Exception {
        verifyPin(PURPOSE_SIGN, pin);
        return sendApdu(0x40, 0x00, asciiPayload.getBytes(StandardCharsets.US_ASCII), "Ký dữ liệu quẹt thẻ");
    }

    public ResidentProfile readProfile(String pin) throws Exception {
        verifyPin(PURPOSE_READ_PROFILE, pin);
        byte[] data = sendApdu(0x30, 0x00, null, "Đọc hồ sơ cư dân");
        return decodeProfile(data);
    }

    public void writeProfile(String pin, ResidentProfile profile) throws Exception {
        byte[] encoded = encodeProfile(profile);
        verifyPin(PURPOSE_WRITE_PROFILE, pin);
        sendApdu(0x31, 0x00, encoded, "Ghi hồ sơ cư dân");
    }

    public void changePin(String oldPin, String newPin) throws Exception {
        validatePinFormat(newPin, "PIN mới");
        verifyPin(PURPOSE_CHANGE_PIN, oldPin);
        sendApdu(0x21, 0x00, newPin.getBytes(StandardCharsets.US_ASCII), "Đổi mã PIN");
    }

    private void verifyPin(int purpose, String pin) throws Exception {
        validatePinFormat(pin, "Mã PIN");
        sendApdu(0x20, purpose, pin.getBytes(StandardCharsets.US_ASCII), "Xác thực PIN");
    }

    private byte[] sendApdu(int ins, int p1, byte[] data, String action) throws Exception {
        byte[] cmd;
        if (data == null || data.length == 0) {
            cmd = new byte[]{(byte) 0x80, (byte) ins, (byte) p1, 0x00, 0x00};
        } else {
            cmd = new byte[5 + data.length];
            cmd[0] = (byte) 0x80;
            cmd[1] = (byte) ins;
            cmd[2] = (byte) p1;
            cmd[3] = 0x00;
            cmd[4] = (byte) data.length;
            System.arraycopy(data, 0, cmd, 5, data.length);
        }

        byte[] resp = transport.transmit(cmd);
        if (resp.length < 2) {
            throw new RuntimeException("Phản hồi APDU không hợp lệ.");
        }

        int sw = ((resp[resp.length - 2] & 0xFF) << 8) | (resp[resp.length - 1] & 0xFF);
        checkSw(sw, action);
        return Arrays.copyOf(resp, resp.length - 2);
    }

    private static void checkSw(int sw, String action) {
        if (sw == 0x9000) return;
        if ((sw & 0xFFF0) == 0x63C0) {
            int tries = sw & 0x0F;
            throw new RuntimeException("Sai mã PIN! Số lượt thử còn lại: " + tries);
        }
        switch (sw) {
            case 0x6983 -> throw new RuntimeException("Thẻ đã bị KHÓA PIN (hết lượt thử).");
            case 0x6982 -> throw new RuntimeException("Từ chối truy cập (SW=6982): Sai quyền xác thực PIN.");
            case 0x6985 -> throw new RuntimeException("Không thỏa điều kiện (SW=6985): Thẻ chưa cấp phát hoặc chưa có hồ sơ.");
            case 0x6700, 0x6A80 -> throw new RuntimeException("Dữ liệu gửi xuống thẻ sai độ dài hoặc sai định dạng.");
            default -> throw new RuntimeException(String.format("%s thất bại (SW=%04X)", action, sw));
        }
    }

    private static void validatePinFormat(String pin, String label) {
        if (pin == null || !pin.matches("\\d{6}")) {
            throw new IllegalArgumentException(label + " phải gồm đúng 6 chữ số (0-9).");
        }
    }

    private static byte[] encodeProfile(ResidentProfile p) {
        String[] values = {p.maCD(), p.maphong(), p.hoten(), p.sdt(), p.biensoxe()};
        String[] names = {"Mã cư dân", "Mã phòng", "Họ tên", "Số điện thoại", "Biển số xe"};
        int[] minLens = {1, 1, 1, 1, 0};
        int[] maxLens = {32, 16, 96, 20, 16};

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < values.length; i++) {
            String raw = values[i] == null ? "" : values[i].trim();
            String nfc = Normalizer.normalize(raw, Normalizer.Form.NFC);
            byte[] utf8 = nfc.getBytes(StandardCharsets.UTF_8);
            if (utf8.length < minLens[i] || utf8.length > maxLens[i]) {
                throw new IllegalArgumentException(
                    String.format("%s phải có độ dài từ %d đến %d byte UTF-8.", names[i], minLens[i], maxLens[i])
                );
            }
            out.write(utf8.length);
            out.writeBytes(utf8);
        }
        byte[] result = out.toByteArray();
        if (result.length > 185) {
            throw new IllegalArgumentException("Tổng dung lượng hồ sơ vượt quá 185 byte.");
        }
        return result;
    }

    private static ResidentProfile decodeProfile(byte[] data) {
        String[] fields = new String[5];
        int offset = 0;
        for (int i = 0; i < 5; i++) {
            if (offset >= data.length) {
                throw new RuntimeException("Dữ liệu hồ sơ trả về bị thiếu trường.");
            }
            int len = data[offset++] & 0xFF;
            if (offset + len > data.length) {
                throw new RuntimeException("Độ dài trường hồ sơ không khớp.");
            }
            fields[i] = new String(data, offset, len, StandardCharsets.UTF_8);
            offset += len;
        }
        return new ResidentProfile(fields[0], fields[1], fields[2], fields[3], fields[4]);
    }
}