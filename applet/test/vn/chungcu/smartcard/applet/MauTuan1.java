package vn.chungcu.smartcard.applet;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import javax.smartcardio.ResponseAPDU;

/**
 * Sinh bộ mẫu bàn giao tuần 1 cho Đằng (backend) và Duy (desktop):
 * mã thẻ, khóa công khai, chuỗi byte của một lượt quẹt, chữ ký DER, bản thay chiều và
 * nhật ký APDU đã che PIN. Chạy: {@code mau.bat}. Kết quả ghi vào {@code mau/mauTuan1.json}.
 */
public final class MauTuan1 {

    public static void main(String[] args) throws IOException {
        Path outFile = Path.of(args.length > 0 ? args[0] : "mau/mauTuan1.json");
        String cardId = "DEMO-CARD-01";
        String gateId = "GATE-01";
        String pin = "123456";

        KeyPair admin = TestCard.newP256KeyPair();
        TestCard card = new TestCard(cardId, TestCard.sec1Point(admin.getPublic()), pin);

        ResponseAPDU info = card.send(0x10, 0, (byte[]) null);
        byte[] point = card.send(0x11, 0, (byte[]) null).getData();

        byte[] nonce = new byte[32];
        new SecureRandom().nextBytes(nonce);
        UUID challengeId = UUID.randomUUID();
        String payload = "SC1|" + challengeId + "|" + Base64.getUrlEncoder().withoutPadding().encodeToString(nonce)
                + "|" + cardId + "|" + gateId + "|IN";
        String tampered = payload.substring(0, payload.length() - 2) + "OUT";

        ResponseAPDU verify = card.verifyPin(1, pin);
        ResponseAPDU sign = card.send(0x40, 0, payload);
        ResponseAPDU secondSign = card.send(0x40, 0, payload);
        byte[] sig = sign.getData();

        boolean okOriginal = TestCard.backendVerify(point, payload, sig);
        boolean okTampered = TestCard.backendVerify(point, tampered, sig);
        if (verify.getSW() != 0x9000 || sign.getSW() != 0x9000 || !okOriginal || okTampered) {
            throw new IllegalStateException("Bộ mẫu không nhất quán, kiểm tra lại applet");
        }

        StringBuilder trace = new StringBuilder();
        for (int i = 0; i < card.trace.size(); i++) {
            trace.append("    ").append(json(card.trace.get(i))).append(i + 1 < card.trace.size() ? ",\n" : "\n");
        }

        String json = "{\n"
                + "  \"moTa\": " + json("Bộ mẫu tuần 1 do applet tạo trên jCardSim 3.0.5 (thẻ giả lập). Khóa của thẻ sinh ngẫu nhiên mỗi lần chạy mau.bat.") + ",\n"
                + "  \"aid\": \"" + TestCard.AID_HEX + "\",\n"
                + "  \"cardId\": " + json(cardId) + ",\n"
                + "  \"getInfoHex\": \"" + TestCard.HEX.formatHex(info.getData()) + "\",\n"
                + "  \"publicKeySec1Hex\": \"" + TestCard.HEX.formatHex(point) + "\",\n"
                + "  \"publicKeyPem\": " + json(TestCard.spkiPem(point)) + ",\n"
                + "  \"algorithm\": \"ECDSA_P256_SHA256\",\n"
                + "  \"challengeId\": \"" + challengeId + "\",\n"
                + "  \"gateId\": " + json(gateId) + ",\n"
                + "  \"direction\": \"IN\",\n"
                + "  \"payload\": " + json(payload) + ",\n"
                + "  \"signatureDerHex\": \"" + TestCard.HEX.formatHex(sig) + "\",\n"
                + "  \"signatureBase64\": \"" + Base64.getEncoder().encodeToString(sig) + "\",\n"
                + "  \"tamperedPayload\": " + json(tampered) + ",\n"
                + "  \"ketQua\": {\n"
                + "    \"verifyPinSw\": \"" + String.format("%04X", verify.getSW()) + "\",\n"
                + "    \"signSw\": \"" + String.format("%04X", sign.getSW()) + "\",\n"
                + "    \"kyLanHaiKhongNhapPinSw\": \"" + String.format("%04X", secondSign.getSW()) + "\",\n"
                + "    \"backendXacMinhBanGoc\": " + okOriginal + ",\n"
                + "    \"backendXacMinhBanThayChieu\": " + okTampered + "\n"
                + "  },\n"
                + "  \"apduTrace\": [\n" + trace + "  ]\n"
                + "}\n";

        if (outFile.getParent() != null) {
            Files.createDirectories(outFile.getParent());
        }
        Files.writeString(outFile, json, StandardCharsets.UTF_8);
        System.out.println("Đã ghi " + outFile.toAbsolutePath());
        System.out.println("Bản gốc hợp lệ: " + okOriginal + ", bản thay chiều hợp lệ: " + okTampered);
    }

    private static String json(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                default: b.append(c);
            }
        }
        return b.append('"').toString();
    }
}
