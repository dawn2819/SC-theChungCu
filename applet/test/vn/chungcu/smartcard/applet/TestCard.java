package vn.chungcu.smartcard.applet;

import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import javacard.framework.AID;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

/** Thẻ giả lập jCardSim cài {@link AccessCardApplet}, kèm các hàm phía máy tính dùng khi kiểm thử. */
final class TestCard {

    static final String AID_HEX = "F05343430101";
    static final HexFormat HEX = HexFormat.of().withUpperCase();

    /** Tiền tố DER của SubjectPublicKeyInfo cho khóa ECDSA P-256 không nén. */
    private static final byte[] SPKI_P256_PREFIX =
            HexFormat.of().parseHex("3059301306072a8648ce3d020106082a8648ce3d030107034200");

    final CardSimulator sim = new CardSimulator();
    final AID aid = AIDUtil.create(AID_HEX);
    /** Nhật ký lệnh/phản hồi, PIN được che. */
    final List<String> trace = new ArrayList<>();

    /** Thẻ đã cá nhân hóa. */
    TestCard(String cardId, byte[] adminPoint, String pin) {
        byte[] params = installParams(cardId, adminPoint, pin);
        sim.installApplet(aid, AccessCardApplet.class, params, (short) 0, (byte) params.length);
        select();
    }

    /** Đối tượng applet bên trong jCardSim, để kiểm tra bộ nhớ bền của thẻ (chỉ dùng trong test). */
    AccessCardApplet applet() {
        try {
            java.lang.reflect.Field runtime = com.licel.jcardsim.base.Simulator.class.getDeclaredField("runtime");
            runtime.setAccessible(true);
            Object rt = runtime.get(sim);
            java.lang.reflect.Method get = com.licel.jcardsim.base.SimulatorRuntime.class
                    .getDeclaredMethod("getApplet", AID.class);
            get.setAccessible(true);
            return (AccessCardApplet) get.invoke(rt, aid);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Đọc một trường riêng của applet (chỉ dùng trong test). */
    Object field(String name) {
        try {
            java.lang.reflect.Field f = AccessCardApplet.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(applet());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Thẻ mới, cài không có tham số cá nhân hóa. */
    TestCard() {
        sim.installApplet(aid, AccessCardApplet.class);
        select();
    }

    static byte[] installParams(String cardId, byte[] adminPoint, String pin) {
        byte[] aidBytes = HEX.parseHex(AID_HEX);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] id = cardId.getBytes(StandardCharsets.US_ASCII);
        data.write(id.length);
        data.writeBytes(id);
        data.writeBytes(adminPoint);
        data.writeBytes(pin.getBytes(StandardCharsets.US_ASCII));
        byte[] appletData = data.toByteArray();

        ByteArrayOutputStream all = new ByteArrayOutputStream();
        all.write(aidBytes.length);
        all.writeBytes(aidBytes);
        all.write(0);                     // không có control info
        all.write(appletData.length);
        all.writeBytes(appletData);
        return all.toByteArray();
    }

    void select() {
        byte[] cmd = HEX.parseHex("00A4040006" + AID_HEX + "00");
        ResponseAPDU r = new ResponseAPDU(sim.transmitCommand(cmd));
        log(cmd, r, false);
        if (r.getSW() != 0x9000) {
            throw new IllegalStateException("SELECT thất bại: " + Integer.toHexString(r.getSW()));
        }
    }

    /** Mô phỏng rút thẻ rồi cắm lại: mất điện, xóa RAM, chọn lại applet. */
    void reinsert() {
        sim.reset();
        trace.add("-- rút thẻ, cắm lại --");
        select();
    }

    ResponseAPDU send(int ins, int p1, byte[] data) {
        CommandAPDU cmd = data == null || data.length == 0
                ? new CommandAPDU(0x80, ins, p1, 0x00, 256)
                : new CommandAPDU(0x80, ins, p1, 0x00, data, 256);
        ResponseAPDU r = sim.transmitCommand(cmd);
        log(cmd.getBytes(), r, ins == 0x20 || ins == 0x21);
        return r;
    }

    ResponseAPDU send(int ins, int p1, String ascii) {
        return send(ins, p1, ascii.getBytes(StandardCharsets.US_ASCII));
    }

    ResponseAPDU verifyPin(int purpose, String pin) {
        return send(0x20, purpose, pin);
    }

    private void log(byte[] cmd, ResponseAPDU r, boolean maskData) {
        String c = HEX.formatHex(cmd);
        if (maskData && cmd.length > 5) {
            int lc = cmd[4] & 0xFF;
            c = HEX.formatHex(cmd, 0, 5) + "*".repeat(lc * 2) + HEX.formatHex(cmd, 5 + lc, cmd.length);
        }
        trace.add(">> " + c);
        trace.add("<< " + HEX.formatHex(r.getData()) + (r.getData().length > 0 ? " " : "")
                + String.format("%04X", r.getSW()));
    }

    // ------------------------------------------------------------------ Phía máy tính

    static KeyPair newP256KeyPair() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
            kpg.initialize(new ECGenParameterSpec("secp256r1"));
            return kpg.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Điểm SEC1 không nén 65 byte của khóa công khai. */
    static byte[] sec1Point(PublicKey key) {
        ECPublicKey ec = (ECPublicKey) key;
        byte[] out = new byte[65];
        out[0] = 0x04;
        copyFixed(ec.getW().getAffineX(), out, 1);
        copyFixed(ec.getW().getAffineY(), out, 33);
        return out;
    }

    private static void copyFixed(BigInteger value, byte[] out, int off) {
        byte[] raw = value.toByteArray();
        int len = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - len, out, off + 32 - len, len);
    }

    /** Khóa EC là điểm SEC1 65 byte; còn lại là dạng RSA của GET_PUBLIC_KEY. */
    static boolean isEcPoint(byte[] key) {
        return key.length == 65 && key[0] == 0x04;
    }

    /** Khóa công khai RSA của thẻ từ GET_PUBLIC_KEY: độ dài modulus (2) || modulus || số mũ. */
    static PublicKey rsaPublicKey(byte[] raw) {
        int modLen = ((raw[0] & 0xFF) << 8) | (raw[1] & 0xFF);
        if (modLen <= 0 || raw.length <= 2 + modLen) {
            throw new IllegalArgumentException("Khóa RSA không hợp lệ (dài " + raw.length + ")");
        }
        BigInteger n = new BigInteger(1, java.util.Arrays.copyOfRange(raw, 2, 2 + modLen));
        BigInteger e = new BigInteger(1, java.util.Arrays.copyOfRange(raw, 2 + modLen, raw.length));
        try {
            return KeyFactory.getInstance("RSA").generatePublic(new java.security.spec.RSAPublicKeySpec(n, e));
        } catch (GeneralSecurityException ex) {
            throw new IllegalArgumentException(ex);
        }
    }

    /**
     * Bọc khóa công khai thành SubjectPublicKeyInfo DER, như desktop làm khi đăng ký khóa:
     * điểm SEC1 của khóa quản trị hoặc khóa RSA của thẻ.
     */
    static byte[] spkiDer(byte[] point) {
        if (!isEcPoint(point)) {
            return rsaPublicKey(point).getEncoded();
        }
        byte[] out = new byte[SPKI_P256_PREFIX.length + point.length];
        System.arraycopy(SPKI_P256_PREFIX, 0, out, 0, SPKI_P256_PREFIX.length);
        System.arraycopy(point, 0, out, SPKI_P256_PREFIX.length, point.length);
        return out;
    }

    static String spkiPem(byte[] point) {
        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(spkiDer(point));
        return "-----BEGIN PUBLIC KEY-----\n" + body + "\n-----END PUBLIC KEY-----";
    }

    /**
     * Xác minh như CardKeyService.verifySignature của backend: khóa RSA của thẻ dùng SHA256withRSA;
     * khóa EC (thẻ cũ) dùng SHA256withECDSA với chữ ký DER bắt đầu bằng 0x30.
     */
    static boolean backendVerify(byte[] point, String asciiMessage, byte[] derSignature) {
        if (!isEcPoint(point)) {
            try {
                Signature verifier = Signature.getInstance("SHA256withRSA");
                verifier.initVerify(rsaPublicKey(point));
                verifier.update(asciiMessage.getBytes(StandardCharsets.US_ASCII));
                return derSignature != null && verifier.verify(derSignature);
            } catch (GeneralSecurityException | IllegalArgumentException e) {
                return false;
            }
        }
        if (derSignature == null || derSignature.length < 8 || derSignature[0] != 0x30) {
            return false;
        }
        try {
            PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(spkiDer(point)));
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(key);
            verifier.update(asciiMessage.getBytes(StandardCharsets.US_ASCII));
            return verifier.verify(derSignature);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    /** Ký như ManagementKeyProvider.signAscii của backend. */
    static byte[] adminSign(PrivateKey key, String asciiMessage) {
        try {
            Signature signer = Signature.getInstance("SHA256withECDSA");
            signer.initSign(key);
            signer.update(asciiMessage.getBytes(StandardCharsets.US_ASCII));
            return signer.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Dữ liệu lệnh UNBLOCK_PIN: độ dài thông điệp (1) | thông điệp ASCII | chữ ký DER. */
    static byte[] unblockData(String message, byte[] derSignature) {
        byte[] msg = message.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(msg.length);
        out.writeBytes(msg);
        out.writeBytes(derSignature);
        return out.toByteArray();
    }

    /** Hồ sơ 5 trường: mỗi trường một byte độ dài rồi các byte UTF-8. */
    static byte[] profile(String maCD, String maphong, String hoten, String sdt, String biensoxe) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (String field : new String[] {maCD, maphong, hoten, sdt, biensoxe}) {
            byte[] utf8 = java.text.Normalizer.normalize(field, java.text.Normalizer.Form.NFC)
                    .getBytes(StandardCharsets.UTF_8);
            out.write(utf8.length);
            out.writeBytes(utf8);
        }
        return out.toByteArray();
    }
}
