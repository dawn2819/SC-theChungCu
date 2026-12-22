package vn.chungcu.desktop;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Base64;

public class SmartCardService {
    public enum ErrorCode {
        PIN_INVALID,
        PIN_BLOCKED,
        CARD_REMOVED,
        AUTH_REQUIRED,
        NOT_PROVISIONED,
        BAD_DATA,
        APDU_ERROR
    }

    public static class CardException extends Exception {
        private final ErrorCode errorCode;
        private final int triesRemaining;

        public CardException(ErrorCode errorCode, String message) {
            this(errorCode, -1, message);
        }

        public CardException(ErrorCode errorCode, int triesRemaining, String message) {
            super(message);
            this.errorCode = errorCode;
            this.triesRemaining = triesRemaining;
        }

        public ErrorCode getErrorCode() {
            return errorCode;
        }

        public int getTriesRemaining() {
            return triesRemaining;
        }
    }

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

    private final CardTransport transport;

    public SmartCardService(CardTransport transport) {
        this.transport = transport;
    }

    public CardInfo getInfo() throws CardException {
        byte[] data = sendApdu(0x10, 0x00, null, "Đọc thông tin thẻ");
        int version = data[0] & 0xFF;
        boolean provisioned = (data[1] & 0xFF) == 0x01;
        int triesRemaining = data[2] & 0xFF;
        int cardIdLen = data[3] & 0xFF;
        String cardId = new String(data, 4, cardIdLen, StandardCharsets.UTF_8);
        return new CardInfo(version, provisioned, triesRemaining, cardId);
    }

    /**
     * Khóa công khai RSA của thẻ dạng SPKI PEM để đăng ký với backend. Thẻ trả
     * {@code độ dài modulus (2) || modulus || số mũ công khai}.
     */
    public String getPublicKeyPem() throws CardException {
        byte[] raw = sendApdu(0x11, 0x00, null, "Đọc khóa công khai");
        int modLen = raw.length < 2 ? -1 : ((raw[0] & 0xFF) << 8) | (raw[1] & 0xFF);
        if (modLen < 128 || raw.length <= 2 + modLen) {
            throw new CardException(ErrorCode.APDU_ERROR,
                    "Khóa công khai RSA của thẻ không hợp lệ (độ dài " + raw.length + ").");
        }
        java.math.BigInteger n = new java.math.BigInteger(1, Arrays.copyOfRange(raw, 2, 2 + modLen));
        java.math.BigInteger e = new java.math.BigInteger(1, Arrays.copyOfRange(raw, 2 + modLen, raw.length));
        byte[] spkiDer;
        try {
            spkiDer = java.security.KeyFactory.getInstance("RSA")
                    .generatePublic(new java.security.spec.RSAPublicKeySpec(n, e)).getEncoded();
        } catch (java.security.GeneralSecurityException ex) {
            throw new CardException(ErrorCode.APDU_ERROR, "Không dựng được khóa RSA của thẻ: " + ex.getMessage());
        }
        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(spkiDer);
        return "-----BEGIN PUBLIC KEY-----\n" + body + "\n-----END PUBLIC KEY-----";
    }

    public byte[] signAccess(String pin, String asciiPayload) throws CardException {
        verifyPin(PURPOSE_SIGN, pin);
        return sendApdu(0x40, 0x00, asciiPayload.getBytes(StandardCharsets.US_ASCII), "Ký dữ liệu quẹt thẻ");
    }

    public ResidentProfile readProfile(String pin) throws CardException {
        verifyPin(PURPOSE_READ_PROFILE, pin);
        byte[] data = sendApdu(0x30, 0x00, null, "Đọc hồ sơ cư dân");
        return decodeProfile(data);
    }

    public void writeProfile(String pin, ResidentProfile profile) throws CardException {
        byte[] encoded = encodeProfile(profile);
        verifyPin(PURPOSE_WRITE_PROFILE, pin);
        sendApdu(0x31, 0x00, encoded, "Ghi hồ sơ cư dân");
    }

    public void changePin(String oldPin, String newPin) throws CardException {
        validatePinFormat(newPin, "PIN mới");
        verifyPin(PURPOSE_CHANGE_PIN, oldPin);
        sendApdu(0x21, 0x00, newPin.getBytes(StandardCharsets.US_ASCII), "Đổi mã PIN");
    }

    /**
     * Gửi lệnh mở khóa PIN quản trị (INS 0x50): [1 byte len | command ASCII | chữ ký DER]
     * Trả về chữ ký biên nhận (đã bỏ byte header 0x01 nếu thẻ trả về 01 || receiptSignature).
     */
    public byte[] unblockPin(byte[] apduPayload) throws CardException {
        byte[] resp = sendApdu(0x50, 0x00, apduPayload, "Mở khóa PIN quản trị");
        if (resp.length > 1 && resp[0] == 0x01) {
            return Arrays.copyOfRange(resp, 1, resp.length);
        }
        return resp;
    }

    private void verifyPin(int purpose, String pin) throws CardException {
        validatePinFormat(pin, "Mã PIN");
        sendApdu(0x20, purpose, pin.getBytes(StandardCharsets.US_ASCII), "Xác thực PIN");
    }

    private byte[] sendApdu(int ins, int p1, byte[] data, String action) throws CardException {
        if (transport == null || !transport.isConnected()) {
            throw new CardException(ErrorCode.CARD_REMOVED, "Thẻ đã bị rút hoặc mất kết nối với đầu đọc.");
        }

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

        final byte[] resp;
        try {
            resp = transport.transmit(cmd);
        } catch (Exception ex) {
            throw new CardException(ErrorCode.CARD_REMOVED,
                    "Mất kết nối với thẻ trong lúc " + action + ": " + ex.getMessage());
        }

        if (resp == null || resp.length < 2) {
            throw new CardException(ErrorCode.CARD_REMOVED, "Phản hồi APDU trống hoặc thẻ bị rút giữa chừng.");
        }

        int sw = ((resp[resp.length - 2] & 0xFF) << 8) | (resp[resp.length - 1] & 0xFF);
        checkSw(sw, action);
        return Arrays.copyOf(resp, resp.length - 2);
    }

    private static void checkSw(int sw, String action) throws CardException {
        if (sw == 0x9000) return;
        if ((sw & 0xFFF0) == 0x63C0) {
            int tries = sw & 0x0F;
            throw new CardException(ErrorCode.PIN_INVALID, tries,
                    "Sai mã PIN! Số lượt thử còn lại: " + tries);
        }
        switch (sw) {
            case 0x6983 -> throw new CardException(ErrorCode.PIN_BLOCKED, 0,
                    "Thẻ đã bị KHÓA PIN (hết lượt thử).");
            case 0x6982 -> throw new CardException(ErrorCode.AUTH_REQUIRED,
                    "Từ chối truy cập (SW=6982): Sai quyền xác thực PIN.");
            case 0x6985 -> throw new CardException(ErrorCode.NOT_PROVISIONED,
                    "Không thỏa điều kiện (SW=6985): Thẻ chưa cấp phát hoặc chưa có hồ sơ.");
            case 0x6700, 0x6A80 -> throw new CardException(ErrorCode.BAD_DATA,
                    "Dữ liệu gửi xuống thẻ sai độ dài hoặc sai định dạng.");
            default -> throw new CardException(ErrorCode.APDU_ERROR,
                    String.format("%s thất bại (SW=%04X)", action, sw));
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

    private static ResidentProfile decodeProfile(byte[] data) throws CardException {
        String[] fields = new String[5];
        int offset = 0;
        for (int i = 0; i < 5; i++) {
            if (offset >= data.length) {
                throw new CardException(ErrorCode.APDU_ERROR, "Dữ liệu hồ sơ trả về bị thiếu trường.");
            }
            int len = data[offset++] & 0xFF;
            if (offset + len > data.length) {
                throw new CardException(ErrorCode.APDU_ERROR, "Độ dài trường hồ sơ không khớp.");
            }
            fields[i] = new String(data, offset, len, StandardCharsets.UTF_8);
            offset += len;
        }
        return new ResidentProfile(fields[0], fields[1], fields[2], fields[3], fields[4]);
    }
}