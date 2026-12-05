package vn.chungcu.smartcard.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import org.bouncycastle.asn1.sec.SECNamedCurves;
import org.bouncycastle.asn1.x9.X9ECParameters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vn.chungcu.smartcard.config.AppProperties;

@Component
public class ManagementKeyProvider {

    private static final Logger log = LoggerFactory.getLogger(ManagementKeyProvider.class);
    private static final String BEGIN_PRIVATE_KEY = "-----BEGIN PRIVATE KEY-----";
    private static final String END_PRIVATE_KEY = "-----END PRIVATE KEY-----";

    private final ECPrivateKey privateKey;
    private final PublicKey publicKey;

    public ManagementKeyProvider(AppProperties properties) {
        String configuredPem = properties.management().privateKeyPem();
        if (configuredPem != null && !configuredPem.isBlank()) {
            this.privateKey = parsePkcs8Pem(configuredPem.replace("\\n", "\n"));
            this.publicKey = derivePublicKey(this.privateKey);
            log.info("Loaded configured ECDSA P-256 management private key");
        } else if (properties.management().ephemeralDevFallback()) {
            KeyPair kp = generateEphemeralP256KeyPair();
            this.privateKey = (ECPrivateKey) kp.getPrivate();
            this.publicKey = kp.getPublic();
            log.warn("No app.management.private-key-pem configured; using ephemeral P-256 keypair. Public key for applet personalization:\n{}",
                    EcKeyService.toSpkiPem(this.publicKey));
        } else {
            throw new IllegalStateException("app.management.private-key-pem is required when ephemeralDevFallback=false");
        }
    }

    public byte[] signAscii(String message) {
        try {
            Signature signer = Signature.getInstance("SHA256withECDSA");
            signer.initSign(privateKey);
            signer.update(message.getBytes(StandardCharsets.US_ASCII));
            return signer.sign();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to sign management command", ex);
        }
    }

    public PublicKey getPublicKey() {
        return publicKey;
    }

    public String getPublicKeyPem() {
        return EcKeyService.toSpkiPem(publicKey);
    }

    private static PublicKey derivePublicKey(ECPrivateKey privateKey) {
        try {
            X9ECParameters curve = SECNamedCurves.getByName("secp256r1");
            if (privateKey.getS().signum() <= 0 || privateKey.getS().compareTo(curve.getN()) >= 0) {
                throw new IllegalArgumentException("Management private key scalar is out of range");
            }
            org.bouncycastle.math.ec.ECPoint point = curve.getG().multiply(privateKey.getS()).normalize();
            java.security.spec.ECPoint publicPoint = new java.security.spec.ECPoint(
                    point.getAffineXCoord().toBigInteger(),
                    point.getAffineYCoord().toBigInteger()
            );
            return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(
                    publicPoint, privateKey.getParams()));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to derive management public key", ex);
        }
    }

    private static ECPrivateKey parsePkcs8Pem(String pem) {
        String trimmed = pem.trim();
        if (!trimmed.startsWith(BEGIN_PRIVATE_KEY) || !trimmed.endsWith(END_PRIVATE_KEY)) {
            throw new IllegalArgumentException("Management private key must be PKCS#8 PEM");
        }
        String base64Body = trimmed
                .substring(BEGIN_PRIVATE_KEY.length(), trimmed.length() - END_PRIVATE_KEY.length())
                .replaceAll("\\s+", "");
        byte[] der = Base64.getDecoder().decode(base64Body);
        try {
            KeyFactory kf = KeyFactory.getInstance("EC");
            PrivateKey pk = kf.generatePrivate(new PKCS8EncodedKeySpec(der));
            if (!(pk instanceof ECPrivateKey ecPk) || !EcKeyService.isP256(ecPk.getParams())) {
                throw new IllegalArgumentException("Management private key must be ECDSA P-256 (secp256r1)");
            }
            return ecPk;
        } catch (GeneralSecurityException ex) {
            throw new IllegalArgumentException("Invalid PKCS#8 ECDSA P-256 management private key", ex);
        }
    }

    private static KeyPair generateEphemeralP256KeyPair() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
            kpg.initialize(new ECGenParameterSpec("secp256r1"));
            return kpg.generateKeyPair();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to generate P-256 keypair", ex);
        }
    }
}
