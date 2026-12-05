package vn.chungcu.smartcard.sim;

import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECPoint;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javacard.framework.AID;
import vn.chungcu.smartcard.applet.AccessCardApplet;

/**
 * Thẻ ra vào giả lập trên jCardSim, dùng cho desktop khi chưa có thẻ thật.
 *
 * <p>Khác với {@code TestCard} của bộ kiểm thử, lớp này cá nhân hóa thẻ bằng <b>khóa công khai
 * quản trị của backend</b>. Nhờ vậy lệnh {@code SC1-UNBLOCK} do backend ký được thẻ giả lập chấp nhận
 * và biên nhận của thẻ được backend xác minh.
 *
 * <p>Khóa công khai quản trị được nhận ở dạng SPKI PEM ({@code -----BEGIN PUBLIC KEY-----}), SPKI
 * Base64, hoặc điểm SEC1 không nén 65 byte dạng hex. {@link #adminPublicKeyFromEnvironment()} đọc khóa
 * theo thứ tự: thuộc tính JVM {@code sc.admin.publicKey}, biến môi trường
 * {@code SC_ADMIN_PUBLIC_KEY_PEM}, rồi tệp do {@code sc.admin.publicKeyFile} hoặc
 * {@code SC_ADMIN_PUBLIC_KEY_FILE} chỉ tới.
 *
 * <p>Ví dụ: {@code new SimulatedCard("DEMO-CARD-01", SimulatedCard.adminPublicKeyFromEnvironment(), "123456")}.
 */
public final class SimulatedCard {

    public static final String AID_HEX = "F05343430101";

    private static final HexFormat HEX = HexFormat.of();
    /** Tiền tố DER của SubjectPublicKeyInfo cho khóa ECDSA P-256 không nén. */
    private static final byte[] SPKI_P256_PREFIX =
            HEX.parseHex("3059301306072a8648ce3d020106082a8648ce3d030107034200");
    private static final BigInteger P256_P = new BigInteger(
            "ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16);
    private static final BigInteger P256_B = new BigInteger(
            "5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", 16);

    private final CardSimulator sim = new CardSimulator();
    private final AID aid = AIDUtil.create(AID_HEX);
    private final String cardId;

    /**
     * Cài và cá nhân hóa một thẻ mới.
     *
     * @param cardId mã thẻ 1..32 ký tự A-Z, a-z, 0-9, {@code _} hoặc {@code -}
     * @param adminPublicKey khóa công khai quản trị của backend (PEM, Base64 SPKI hoặc hex SEC1)
     * @param pin PIN ban đầu, đúng 6 chữ số
     */
    public SimulatedCard(String cardId, String adminPublicKey, String pin) {
        this(cardId, parseAdminPublicKey(adminPublicKey), pin);
    }

    /** Như trên, với điểm SEC1 không nén 65 byte. */
    public SimulatedCard(String cardId, byte[] adminSec1Point, String pin) {
        if (cardId == null || !cardId.matches("[A-Za-z0-9_-]{1,32}")) {
            throw new IllegalArgumentException("Mã thẻ phải gồm 1..32 ký tự A-Z, a-z, 0-9, '_' hoặc '-'");
        }
        if (pin == null || !pin.matches("[0-9]{6}")) {
            throw new IllegalArgumentException("PIN ban đầu phải gồm đúng 6 chữ số");
        }
        requireOnCurve(adminSec1Point);
        this.cardId = cardId;
        byte[] params = installParams(cardId, adminSec1Point, pin);
        sim.installApplet(aid, AccessCardApplet.class, params, (short) 0, (byte) params.length);
        select();
    }

    public String cardId() {
        return cardId;
    }

    /** Gửi một APDU nguyên dạng byte (CLA INS P1 P2 [Lc data] [Le]); trả dữ liệu kèm SW1 SW2. */
    public byte[] transmit(byte[] apdu) {
        if (apdu == null || apdu.length < 4) {
            throw new IllegalArgumentException("APDU phải có ít nhất 4 byte");
        }
        return sim.transmitCommand(apdu.clone());
    }

    /** Mô phỏng rút thẻ rồi cắm lại: mất điện, xóa RAM (mọi quyền một lần), chọn lại applet. */
    public void reinsert() {
        sim.reset();
        select();
    }

    private void select() {
        byte[] r = sim.transmitCommand(HEX.parseHex("00A4040006" + AID_HEX + "00"));
        int sw = ((r[r.length - 2] & 0xFF) << 8) | (r[r.length - 1] & 0xFF);
        if (sw != 0x9000) {
            throw new IllegalStateException(String.format("SELECT applet thất bại: %04X", sw));
        }
    }

    // ------------------------------------------------------------------ Khóa quản trị

    /**
     * Đọc khóa công khai quản trị từ cấu hình (xem mô tả lớp).
     *
     * @throws IllegalStateException khi chưa cấu hình hoặc không đọc được tệp
     */
    public static String adminPublicKeyFromEnvironment() {
        String inline = firstNonBlank(System.getProperty("sc.admin.publicKey"), System.getenv("SC_ADMIN_PUBLIC_KEY_PEM"));
        if (inline != null) {
            return inline.replace("\\n", "\n");
        }
        String file = firstNonBlank(System.getProperty("sc.admin.publicKeyFile"), System.getenv("SC_ADMIN_PUBLIC_KEY_FILE"));
        if (file != null) {
            try {
                return Files.readString(Path.of(file.trim()), StandardCharsets.US_ASCII);
            } catch (IOException e) {
                throw new IllegalStateException("Không đọc được tệp khóa công khai quản trị: " + file, e);
            }
        }
        throw new IllegalStateException("Chưa cấu hình khóa công khai quản trị. Đặt SC_ADMIN_PUBLIC_KEY_FILE "
                + "(hoặc SC_ADMIN_PUBLIC_KEY_PEM) theo khóa của backend, xem applet/README.md.");
    }

    /** Chuyển khóa công khai quản trị (PEM, Base64 SPKI hoặc hex SEC1) thành điểm SEC1 65 byte. */
    public static byte[] parseAdminPublicKey(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Thiếu khóa công khai quản trị");
        }
        String s = text.replace("\\n", "\n").trim();
        byte[] point;
        if (s.matches("(?i)04[0-9a-f]{128}")) {
            point = HEX.parseHex(s);
        } else {
            String body = s.replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] der;
            try {
                der = Base64.getDecoder().decode(body);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Khóa công khai quản trị không phải PEM/Base64/hex hợp lệ", e);
            }
            point = sec1FromSpki(der);
        }
        requireOnCurve(point);
        return point;
    }

    private static byte[] sec1FromSpki(byte[] der) {
        if (der.length == SPKI_P256_PREFIX.length + 65
                && Arrays.equals(der, 0, SPKI_P256_PREFIX.length, SPKI_P256_PREFIX, 0, SPKI_P256_PREFIX.length)) {
            return Arrays.copyOfRange(der, SPKI_P256_PREFIX.length, der.length);
        }
        // Dạng nén hoặc mã hóa khác: để JDK phân tích rồi lấy tọa độ.
        try {
            PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
            ECPoint w = ((ECPublicKey) key).getW();
            byte[] out = new byte[65];
            out[0] = 0x04;
            copyFixed(w.getAffineX(), out, 1);
            copyFixed(w.getAffineY(), out, 33);
            return out; // requireOnCurve loại khóa của đường cong khác
        } catch (ClassCastException e) {
            throw new IllegalArgumentException("Khóa công khai quản trị phải là ECDSA P-256 (SPKI)", e);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Khóa công khai quản trị phải là ECDSA P-256 (SPKI)", e);
        }
    }

    private static void requireOnCurve(byte[] point) {
        if (point == null || point.length != 65 || point[0] != 0x04) {
            throw new IllegalArgumentException("Điểm khóa quản trị phải là SEC1 không nén 65 byte");
        }
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(point, 1, 33));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(point, 33, 65));
        if (x.compareTo(P256_P) >= 0 || y.compareTo(P256_P) >= 0) {
            throw new IllegalArgumentException("Điểm khóa quản trị nằm ngoài trường P-256");
        }
        // y² = x³ - 3x + b (mod p)
        BigInteger left = y.multiply(y).mod(P256_P);
        BigInteger right = x.pow(3).subtract(x.multiply(BigInteger.valueOf(3))).add(P256_B).mod(P256_P);
        if (!left.equals(right)) {
            throw new IllegalArgumentException("Điểm khóa quản trị không nằm trên đường cong P-256");
        }
    }

    private static void copyFixed(BigInteger value, byte[] out, int off) {
        byte[] raw = value.toByteArray();
        int len = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - len, out, off + 32 - len, len);
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a;
        }
        return b != null && !b.isBlank() ? b : null;
    }

    /** Tham số cài đặt theo GlobalPlatform: AID | control info rỗng | idLen, mã thẻ, SEC1 quản trị, PIN. */
    private static byte[] installParams(String cardId, byte[] adminPoint, String pin) {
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
        all.write(0);
        all.write(appletData.length);
        all.writeBytes(appletData);
        return all.toByteArray();
    }
}
