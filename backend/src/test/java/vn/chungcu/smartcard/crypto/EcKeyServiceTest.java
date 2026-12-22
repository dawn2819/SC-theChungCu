package vn.chungcu.smartcard.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import vn.chungcu.smartcard.config.AppProperties;

class EcKeyServiceTest {

    private final EcKeyService ecKeyService = new EcKeyService();

    @Test
    void acceptsValidP256SpkiAndVerifiesEcdsaSignature() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp = kpg.generateKeyPair();

        String pem = EcKeyService.toSpkiPem(kp.getPublic());
        EcKeyService.ParsedPublicKey parsed = ecKeyService.parseSpkiPem(pem);

        assertThat(parsed.spkiDer()).isEqualTo(kp.getPublic().getEncoded());
        assertThat(parsed.fingerprint()).hasSize(32);

        String message = "SC1|b735bc07-5108-4078-9a88-62c5db39c912|N0No4k2aVWkmgHgF_iPsll63Nj2H0VmaXCHgc37-vV8|DEMO-CARD-01|GATE-01|IN";
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(kp.getPrivate());
        signer.update(message.getBytes(StandardCharsets.US_ASCII));
        byte[] sig = signer.sign();

        assertThat(ecKeyService.verifyDerSignature(parsed.spkiDer(), message, sig)).isTrue();
        assertThat(ecKeyService.verifyDerSignature(
                parsed.spkiDer(),
                message.replace("|IN", "|OUT"),
                sig
        )).isFalse();
        assertThat(ecKeyService.verifyDerSignature(parsed.spkiDer(), message, new byte[] {0x01, 0x02})).isFalse();
    }

    @Test
    void acceptsRsaCardKeyAndVerifiesRsaSha256Signature() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(1024);
        KeyPair kp = kpg.generateKeyPair();

        EcKeyService.ParsedPublicKey parsed = ecKeyService.parseSpkiPem(EcKeyService.toSpkiPem(kp.getPublic()));
        assertThat(parsed.algorithm()).isEqualTo(EcKeyService.ALG_RSA);
        assertThat(parsed.spkiDer()).isEqualTo(kp.getPublic().getEncoded());

        String message = "SC1|b735bc07-5108-4078-9a88-62c5db39c912|N0No4k2aVWkmgHgF_iPsll63Nj2H0VmaXCHgc37-vV8|SIM-1|GATE-01|IN";
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(kp.getPrivate());
        signer.update(message.getBytes(StandardCharsets.US_ASCII));
        byte[] sig = signer.sign();

        assertThat(sig).hasSize(128);
        assertThat(ecKeyService.verifyDerSignature(parsed.spkiDer(), message, sig)).isTrue();
        assertThat(ecKeyService.verifyDerSignature(parsed.spkiDer(), message.replace("|IN", "|OUT"), sig)).isFalse();
    }

    @Test
    void rejectsShortRsaKey() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(512);
        String pem = EcKeyService.toSpkiPem(kpg.generateKeyPair().getPublic());
        assertThatThrownBy(() -> ecKeyService.parseSpkiPem(pem)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsOpenApiDemoSpkiKeys() {
        String cardPem = """
                -----BEGIN PUBLIC KEY-----
                MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAERpX/LTobV8C2QHVYzW0HHFsdTKlg
                aaO7lsBoVOXIqKmOqKAr1g3Ozo4jvqo1H/iZaraAzEA2AI1WV7UlLtghWQ==
                -----END PUBLIC KEY-----
                """;
        String mgmtPem = """
                -----BEGIN PUBLIC KEY-----
                MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE5wcuKugXxtjhFxLEe+WpfJqktoyE
                uef+wBBab8Q9zGMTFwHvJzyFgbLzwqjMLliGu5CcJLphHHB8rA8Xp0fgzg==
                -----END PUBLIC KEY-----
                """;

        assertThat(ecKeyService.parseSpkiPem(cardPem).fingerprint()).hasSize(32);
        assertThat(ecKeyService.parseSpkiPem(mgmtPem).fingerprint()).hasSize(32);
    }

    @Test
    void rejectsEcKeysOtherThanP256() throws Exception {
        KeyPairGenerator p384 = KeyPairGenerator.getInstance("EC");
        p384.initialize(new ECGenParameterSpec("secp384r1"));
        String p384Pem = EcKeyService.toSpkiPem(p384.generateKeyPair().getPublic());

        assertThatThrownBy(() -> ecKeyService.parseSpkiPem(p384Pem))
                .isInstanceOf(IllegalArgumentException.class);

        // Thẻ RSA được chấp nhận từ V7; khóa RSA ngắn bị từ chối ở rejectsShortRsaKey.
        KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
        rsa.initialize(2048);
        String rsaPem = EcKeyService.toSpkiPem(rsa.generateKeyPair().getPublic());
        assertThat(ecKeyService.parseSpkiPem(rsaPem).algorithm()).isEqualTo(EcKeyService.ALG_RSA);
    }

    @Test
    void managementKeyProviderSignsUnblockCommandVerifiably() {
        AppProperties props = new AppProperties(
                60,
                8,
                new AppProperties.Cors(List.of("http://localhost:5173")),
                new AppProperties.Management("", true),
                new AppProperties.DemoSeed(false, "admin", "pw", "k1", "k2")
        );
        ManagementKeyProvider provider = new ManagementKeyProvider(props);
        String cmd = "SC1-UNBLOCK|992600d8-e667-49ed-a810-5a212f404402|DEMO-CARD-01|GATE-01|1";
        byte[] sig = provider.signAscii(cmd);

        assertThat(ecKeyService.verifyDerSignature(provider.getPublicKey().getEncoded(), cmd, sig)).isTrue();
    }

    @Test
    void configuredManagementKeyExposesMatchingPublicKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair pair = generator.generateKeyPair();
        String encoded = java.util.Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(pair.getPrivate().getEncoded());
        String privatePem = "-----BEGIN PRIVATE KEY-----\n" + encoded + "\n-----END PRIVATE KEY-----";
        AppProperties properties = new AppProperties(
                60, 8, new AppProperties.Cors(List.of("http://localhost:5173")),
                new AppProperties.Management(privatePem, false),
                new AppProperties.DemoSeed(false, "admin", "pw", "k1", "k2")
        );
        ManagementKeyProvider provider = new ManagementKeyProvider(properties);
        String message = "SC1-UNBLOCK|992600d8-e667-49ed-a810-5a212f404402|DEMO-CARD-01|GATE-01|1";
        byte[] signature = provider.signAscii(message);
        assertThat(provider.getPublicKeyPem()).isEqualTo(EcKeyService.toSpkiPem(pair.getPublic()));
        assertThat(ecKeyService.verifyDerSignature(provider.getPublicKey().getEncoded(), message, signature)).isTrue();
    }
}
