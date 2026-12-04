package vn.chungcu.smartcard.crypto;

import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import org.springframework.stereotype.Service;

@Service
public class EcKeyService {

    private static final String BEGIN_PUBLIC_KEY = "-----BEGIN PUBLIC KEY-----";
    private static final String END_PUBLIC_KEY = "-----END PUBLIC KEY-----";
    private static final ECParameterSpec P256_SPEC = resolveP256Spec();

    public record ParsedPublicKey(ECPublicKey publicKey, byte[] spkiDer, byte[] fingerprint) {}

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
        try {
            KeyFactory kf = KeyFactory.getInstance("EC");
            PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(rawDer));
            if (!(pub instanceof ECPublicKey ecPub) || !isP256(ecPub.getParams())) {
                throw new IllegalArgumentException("Public key must be ECDSA P-256 (secp256r1)");
            }
            byte[] canonicalDer = ecPub.getEncoded();
            byte[] fingerprint = CryptoUtil.sha256(canonicalDer);
            return new ParsedPublicKey(ecPub, canonicalDer, fingerprint);
        } catch (GeneralSecurityException ex) {
            throw new IllegalArgumentException("Invalid ECDSA P-256 SPKI public key", ex);
        }
    }

    public ECPublicKey decodeSpkiDer(byte[] spkiDer) {
        try {
            KeyFactory kf = KeyFactory.getInstance("EC");
            PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(spkiDer));
            if (!(pub instanceof ECPublicKey ecPub) || !isP256(ecPub.getParams())) {
                throw new IllegalStateException("Stored key is not ECDSA P-256");
            }
            return ecPub;
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to decode stored SPKI key", ex);
        }
    }

    public boolean verifyDerSignature(byte[] spkiDer, String asciiMessage, byte[] derSignature) {
        if (derSignature == null || derSignature.length < 8 || derSignature[0] != 0x30) {
            return false;
        }
        try {
            ECPublicKey publicKey = decodeSpkiDer(spkiDer);
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(publicKey);
            verifier.update(asciiMessage.getBytes(StandardCharsets.US_ASCII));
            return verifier.verify(derSignature);
        } catch (GeneralSecurityException ex) {
            return false;
        }
    }

    public static String toSpkiPem(PublicKey publicKey) {
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(publicKey.getEncoded());
        return BEGIN_PUBLIC_KEY + "\n" + base64 + "\n" + END_PUBLIC_KEY;
    }
}
