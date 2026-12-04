package vn.chungcu.smartcard.crypto;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

public final class CryptoUtil {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64URL_NO_PAD = Base64.getUrlEncoder().withoutPadding();

    private CryptoUtil() {}

    public static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        SECURE_RANDOM.nextBytes(bytes);
        return bytes;
    }

    public static String encodeBase64UrlNoPad(byte[] bytes) {
        return BASE64URL_NO_PAD.encodeToString(bytes);
    }

    public static String encodeBase64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    public static byte[] decodeBase64Strict(String value) {
        return Base64.getDecoder().decode(value);
    }

    public static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }

    public static byte[] sha256Utf8(String input) {
        return sha256(input.getBytes(StandardCharsets.UTF_8));
    }

    public static long advisoryLockKey(UUID eventId) {
        return eventId.getMostSignificantBits() ^ eventId.getLeastSignificantBits();
    }

    /**
     * Canonical length-prefixed SHA-256 hash for idempotent request comparison.
     */
    public static byte[] canonicalRequestHash(String operation, Object... parts) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             DataOutputStream dos = new DataOutputStream(baos)) {
            writePart(dos, operation);
            for (Object part : parts) {
                if (part instanceof byte[] bytes) {
                    dos.writeInt(bytes.length);
                    dos.write(bytes);
                } else {
                    writePart(dos, part == null ? "" : part.toString());
                }
            }
            dos.flush();
            return sha256(baos.toByteArray());
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to build canonical request hash", ex);
        }
    }

    private static void writePart(DataOutputStream dos, String text) throws IOException {
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        dos.writeInt(utf8.length);
        dos.write(utf8);
    }
}
