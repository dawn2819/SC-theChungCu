package vn.chungcu.smartcard.crypto;

import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import org.springframework.stereotype.Service;

/**
 * Khóa công khai của thẻ. Thẻ mới dùng RSA (ít nhất 1024 bit, ký SHA256withRSA); thẻ cấp trước đó dùng
 * ECDSA P-256 vẫn được chấp nhận. Khóa quản trị vẫn là ECDSA P-256 (xem ManagementKeyProvider).
 */
@Service
public class EcKeyService {

    public static final String ALG_ECDSA = "ECDSA_P256_SHA256";
    public static final String ALG_RSA = "RSA_SHA256";
    public static final int RSA_MIN_BITS = 1024;

    private static final String BEGIN_PUBLIC_KEY = "-----BEGIN PUBLIC KEY-----";
    private static final String END_PUBLIC_KEY = "-----END PUBLIC KEY-----";
    private static final ECParameterSpec P256_SPEC = resolveP256Spec();

    public record ParsedPublicKey(PublicKey publicKey, byte[] spkiDer, byte[] fingerprint) {
        /** Tên thuật toán lưu trong bảng cards. */
        public String algorithm() {
            return algorithmOf(publicKey);
        }
    }

    public static String algorithmOf(PublicKey key) {
        return key instanceof RSAPublicKey ? ALG_RSA : ALG_ECDSA;
    }

    private static ECParameterSpec resolveP256Spec() {
        try {
            AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
            params.init(new ECGenParameterSpec("secp256r1"));
            return params.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("secp256r1 curve unavailable", ex);
        }
    }

    public static ECParameterSpec p256Spec() {
        return P256_SPEC;
    }

    public static boolean isP256(ECParameterSpec spec) {
        return spec != null
                && spec.getCurve().equals(P256_SPEC.getCurve())
                && spec.getGenerator().equals(P256_SPEC.getGenerator())
                && spec.getOrder().equals(P256_SPEC.getOrder())
                && spec.getCofactor() == P256_SPEC.getCofactor();
    }

    public ParsedPublicKey parseSpkiPem(String pem) {
        if (pem == null) {
            throw new IllegalArgumentException("Public key PEM is required");
        }
        String trimmed = pem.trim();
        if (!trimmed.startsWith(BEGIN_PUBLIC_KEY) || !trimmed.endsWith(END_PUBLIC_KEY)) {
            throw new IllegalArgumentException("Public key must be SPKI PEM");
        }
        String base64Body = trimmed
                .substring(BEGIN_PUBLIC_KEY.length(), trimmed.length() - END_PUBLIC_KEY.length())
                .replaceAll("\\s+", "");
        if (base64Body.isEmpty()) {
            throw new IllegalArgumentException("Public key PEM body is empty");
        }
        byte[] rawDer;
        try {
            rawDer = Base64.getDecoder().decode(base64Body);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid Base64 in SPKI PEM", ex);
        }
        PublicKey pub = decodeAny(rawDer);
        if (pub == null) {
            throw new IllegalArgumentException("Public key must be RSA (>= 1024 bit) or ECDSA P-256 SPKI");
        }
        byte[] canonicalDer = pub.getEncoded();
        byte[] fingerprint = CryptoUtil.sha256(canonicalDer);
        return new ParsedPublicKey(pub, canonicalDer, fingerprint);
    }

    /** Khóa RSA đủ dài hoặc ECDSA P-256; null nếu không phải hai loại đó. */
    private static PublicKey decodeAny(byte[] spkiDer) {
        for (String type : new String[] {"RSA", "EC"}) {
            try {
                PublicKey pub = KeyFactory.getInstance(type).generatePublic(new X509EncodedKeySpec(spkiDer));
                if (pub instanceof RSAPublicKey rsa && rsa.getModulus().bitLength() >= RSA_MIN_BITS) {
                    return rsa;
                }
                if (pub instanceof ECPublicKey ec && isP256(ec.getParams())) {
                    return ec;
                }
            } catch (GeneralSecurityException ex) {
                // Thử loại tiếp theo.
            }
        }
        return null;
    }

    public PublicKey decodeSpkiDer(byte[] spkiDer) {
        PublicKey pub = decodeAny(spkiDer);
        if (pub == null) {
            throw new IllegalStateException("Stored key is neither RSA nor ECDSA P-256");
        }
        return pub;
    }

    /** Xác minh chữ ký của thẻ: SHA256withRSA (PKCS#1 v1.5) cho khóa RSA, SHA256withECDSA (DER) cho khóa EC. */
    public boolean verifyDerSignature(byte[] spkiDer, String asciiMessage, byte[] derSignature) {
        if (derSignature == null || derSignature.length < 8) {
            return false;
        }
        try {
            PublicKey publicKey = decodeSpkiDer(spkiDer);
            boolean rsa = publicKey instanceof RSAPublicKey;
            if (!rsa && derSignature[0] != 0x30) {
                return false;
            }
            Signature verifier = Signature.getInstance(rsa ? "SHA256withRSA" : "SHA256withECDSA");
            verifier.initVerify(publicKey);
            verifier.update(asciiMessage.getBytes(StandardCharsets.US_ASCII));
            return verifier.verify(derSignature);
        } catch (GeneralSecurityException | IllegalStateException ex) {
            return false;
        }
    }

    public static String toSpkiPem(PublicKey publicKey) {
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(publicKey.getEncoded());
        return BEGIN_PUBLIC_KEY + "\n" + base64 + "\n" + END_PUBLIC_KEY;
    }
}
