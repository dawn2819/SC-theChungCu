package vn.chungcu.desktop;

import vn.chungcu.smartcard.applet.SimCardBridge;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECPoint;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SimCardTransport implements CardTransport {
    private final String cardId;
    private final String defaultPin;
    private final String adminPublicKeyPem;
    private SimCardBridge bridge;

    public SimCardTransport(String cardId, String defaultPin) {
        this(cardId, defaultPin, loadAdminPemFromEnv());
    }

    public SimCardTransport(String cardId, String defaultPin, String adminPublicKeyPem) {
        this.cardId = cardId;
        this.defaultPin = defaultPin;
        this.adminPublicKeyPem = (adminPublicKeyPem != null && !adminPublicKeyPem.isBlank())
                ? adminPublicKeyPem
                : loadAdminPemFromEnv();
    }

    /**
     * Các thẻ giả lập đang nạp trong bộ nhớ, theo mã thẻ; thẻ đã cấp còn được lưu ra đĩa. Cắm lại cùng mã thẻ phải gặp lại
     * đúng thẻ đó (hồ sơ, PIN, số lượt PIN còn lại), không phải một thẻ trắng mới cài.
     */
    private static final Map<String, SimCardBridge> CARDS = new ConcurrentHashMap<>();

    /** Hủy hẳn một thẻ giả lập chưa dùng. */
    public static void forget(String cardId) {
        CARDS.remove(cardId);
        try {
            Files.deleteIfExists(file(cardId));
        } catch (Exception e) {
            System.err.println("Không xóa được thẻ giả lập " + cardId + ": " + e.getMessage());
        }
    }

    /** Mã các thẻ giả lập đã lưu, thẻ dùng gần nhất đứng cuối. */
    public static List<String> savedIds() {
        try (var files = Files.list(directory())) {
            return files.filter(path -> path.toString().endsWith(".card"))
                    .sorted(Comparator.comparingLong(path -> path.toFile().lastModified()))
                    .map(path -> path.getFileName().toString().replace(".card", ""))
                    .toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    /** Giữ thẻ giả lập qua các lần mở ứng dụng. Không làm gì nếu mã này không phải thẻ giả lập. */
    public static void persist(String cardId) {
        SimCardBridge card = CARDS.get(cardId);
        if (card == null) {
            return;
        }
        try {
            Files.createDirectories(directory());
            Path temp = directory().resolve(cardId + ".tmp");
            Files.write(temp, card.snapshot(cardId));
            Files.move(temp, file(cardId), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            System.err.println("Không lưu được thẻ giả lập " + cardId + ": " + e.getMessage());
        }
    }

    private static Path directory() {
        return Path.of(System.getProperty("user.home"), ".sc-thechungcu", "sim-cards");
    }

    private static Path file(String cardId) {
        return directory().resolve(cardId + ".card");
    }

    @Override
    public void connect() {
        SimCardBridge existing = CARDS.get(cardId);
        if (existing != null) {
            // Thẻ cũ được cắm lại: mất điện xóa phiên RAM, dữ liệu bền (EEPROM) giữ nguyên.
            existing.reinsert();
            this.bridge = existing;
        } else if (Files.exists(file(cardId))) {
            try {
                this.bridge = SimCardBridge.restore(Files.readAllBytes(file(cardId)));
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Không đọc được thẻ giả lập " + cardId, e);
            }
            CARDS.put(cardId, this.bridge);
        } else {
            byte[] adminPoint = hasConfiguredAdminKey() ? parsePemToSec1Point(adminPublicKeyPem) : null;
            this.bridge = CARDS.computeIfAbsent(cardId, id -> new SimCardBridge(id, defaultPin, adminPoint));
        }
    }

    @Override
    public byte[] transmit(byte[] apduCommand) {
        if (bridge == null) {
            throw new IllegalStateException("Chưa kết nối tới thẻ giả lập.");
        }
        byte[] response = bridge.transmit(apduCommand);
        // PIN, số lượt thử và hồ sơ có thể vừa đổi: thẻ đã lưu thì ghi lại ngay.
        if (Files.exists(file(cardId))) {
            persist(cardId);
        }
        return response;
    }

    @Override
    public void resetCard() {
        if (bridge != null) {
            bridge.reinsert();
        }
    }

    @Override
    public void disconnect() {
        this.bridge = null;
    }

    @Override
    public boolean isConnected() {
        return this.bridge != null;
    }

    /**
     * Thẻ đang cắm có mang khóa quản trị của backend không. Thẻ đã tạo trước đó giữ khóa lúc tạo,
     * nên khi đã kết nối thì hỏi chính thẻ chứ không hỏi cấu hình hiện tại.
     */
    public boolean hasAdminPublicKey() {
        if (bridge != null) {
            return bridge.hasBackendAdminKey();
        }
        return hasConfiguredAdminKey();
    }

    private boolean hasConfiguredAdminKey() {
        return adminPublicKeyPem != null && !adminPublicKeyPem.isBlank();
    }

    private static String loadAdminPemFromEnv() {
        String keyFile = System.getenv("SC_ADMIN_PUBLIC_KEY_FILE");
        if (keyFile == null || keyFile.isBlank()) return null;
        try {
            return Files.readString(Path.of(keyFile.trim()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    public static byte[] parsePemToSec1Point(String pem) {
        if (pem == null || pem.isBlank()) return null;
        try {
            String clean = pem
                    .replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] der = Base64.getDecoder().decode(clean);
            KeyFactory kf = KeyFactory.getInstance("EC");
            PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(der));
            if (!(pub instanceof ECPublicKey ecPub)) {
                throw new IllegalArgumentException("Khóa công khai quản trị không phải EC P-256.");
            }
            ECPoint w = ecPub.getW();
            byte[] x = toFixed32Bytes(w.getAffineX());
            byte[] y = toFixed32Bytes(w.getAffineY());

            byte[] sec1 = new byte[65];
            sec1[0] = 0x04;
            System.arraycopy(x, 0, sec1, 1, 32);
            System.arraycopy(y, 0, sec1, 33, 32);
            return sec1;
        } catch (Exception ex) {
            throw new RuntimeException("Không thể giải mã khóa công khai quản trị PEM: " + ex.getMessage(), ex);
        }
    }

    private static byte[] toFixed32Bytes(BigInteger value) {
        byte[] raw = value.toByteArray();
        byte[] out = new byte[32];
        if (raw.length == 32) {
            return raw;
        } else if (raw.length > 32) {
            System.arraycopy(raw, raw.length - 32, out, 0, 32);
        } else {
            System.arraycopy(raw, 0, out, 32 - raw.length, raw.length);
        }
        return out;
    }
}