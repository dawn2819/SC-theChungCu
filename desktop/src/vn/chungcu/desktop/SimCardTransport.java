package vn.chungcu.desktop;

import vn.chungcu.smartcard.applet.SimCardBridge;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECPoint;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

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

    @Override
    public void connect() {
        this.bridge = new SimCardBridge(cardId, defaultPin);
    }

    @Override
    public byte[] transmit(byte[] apduCommand) {
        if (bridge == null) {
            throw new IllegalStateException("Chưa kết nối tới thẻ giả lập.");
        }
        return bridge.transmit(apduCommand);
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

    public boolean hasAdminPublicKey() {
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