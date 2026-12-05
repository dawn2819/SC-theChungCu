import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

/**
 * Sinh một cặp khóa quản trị ECDSA P-256 dùng chung cho môi trường dev:
 * khóa riêng PKCS#8 PEM cho backend (ký lệnh SC1-UNBLOCK) và khóa công khai SPKI PEM cho thẻ
 * (cá nhân hóa applet, desktop dùng khi dựng thẻ giả lập).
 *
 * <p>Chạy từ thư mục applet (JDK 17+): {@code java tools\TaoKhoaQuanTri.java [thuMuc] [--ghi-de]}.
 * Mặc định ghi vào {@code khoa\}, thư mục này nằm trong .gitignore. Không commit khóa riêng.
 */
public final class TaoKhoaQuanTri {

    public static void main(String[] args) throws Exception {
        Path dir = Path.of("khoa");
        boolean overwrite = false;
        for (String a : args) {
            if (a.equals("--ghi-de")) {
                overwrite = true;
            } else {
                dir = Path.of(a);
            }
        }
        Path priv = dir.resolve("quanTri-rieng.pem");
        Path pub = dir.resolve("quanTri-congKhai.pem");
        if (Files.exists(priv) && !overwrite) {
            System.err.println("Da co " + priv.toAbsolutePath() + ". Giu nguyen de khong lam hong the da cap;"
                    + " them --ghi-de neu that su muon tao khoa moi.");
            System.exit(1);
        }

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp = kpg.generateKeyPair();

        Files.createDirectories(dir);
        Files.writeString(priv, pem("PRIVATE KEY", kp.getPrivate().getEncoded()), StandardCharsets.US_ASCII);
        Files.writeString(pub, pem("PUBLIC KEY", kp.getPublic().getEncoded()), StandardCharsets.US_ASCII);

        System.out.println("Da ghi:");
        System.out.println("  khoa rieng (chi cho backend, KHONG commit): " + priv.toAbsolutePath());
        System.out.println("  khoa cong khai (cho the/desktop):            " + pub.toAbsolutePath());
        System.out.println();
        System.out.println("Backend (PowerShell, truoc khi chay mvnw spring-boot:run):");
        System.out.println("  $env:APP_MANAGEMENT_PRIVATE_KEY_PEM = Get-Content -Raw '" + priv.toAbsolutePath() + "'");
        System.out.println("Desktop / the gia lap:");
        System.out.println("  $env:SC_ADMIN_PUBLIC_KEY_FILE = '" + pub.toAbsolutePath() + "'");
    }

    private static String pem(String type, byte[] der) {
        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der);
        return "-----BEGIN " + type + "-----\n" + body + "\n-----END " + type + "-----\n";
    }
}
