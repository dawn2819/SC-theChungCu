package vn.chungcu.smartcard.seed;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.chungcu.smartcard.config.AppProperties;
import vn.chungcu.smartcard.crypto.CryptoUtil;

@Component
@ConditionalOnProperty(name = "app.demo-seed.enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final JdbcClient jdbc;
    private final PasswordEncoder passwordEncoder;
    private final AppProperties properties;

    public DemoDataSeeder(JdbcClient jdbc, PasswordEncoder passwordEncoder, AppProperties properties) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws Exception {
        AppProperties.DemoSeed seed = properties.demoSeed();
        Instant now = Instant.now();

        String normalizedUsername = seed.adminUsername().trim().toLowerCase(Locale.ROOT);
        UUID adminId = jdbc.sql("SELECT admin_id FROM admins WHERE LOWER(username) = :username")
                .param("username", normalizedUsername)
                .query(UUID.class)
                .optional()
                .orElseGet(() -> {
                    UUID newId = UUID.randomUUID();
                    String hash = passwordEncoder.encode(seed.adminPassword());
                    jdbc.sql("""
                            INSERT INTO admins (admin_id, username, password_hash, enabled, created_at)
                            VALUES (:adminId, :username, :passwordHash, TRUE, :createdAt)
                            """)
                            .param("adminId", newId)
                            .param("username", normalizedUsername)
                            .param("passwordHash", hash)
                            .param("createdAt", Timestamp.from(now))
                            .update();
                    return newId;
                });

        upsertGate("GATE-01", "Cong chinh - GATE-01", seed.gate1Key());
        upsertGate("GATE-02", "Cong phu - GATE-02", seed.gate2Key());

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));

        seedCardIfAbsent("DEMO-CARD-01", "ACTIVE", kpg.generateKeyPair(), adminId, now, false);
        seedCardIfAbsent("DEMO-CARD-02", "LOCKED", kpg.generateKeyPair(), adminId, now, true);

        log.info("Demo seed ready: admin='{}', gates=[GATE-01, GATE-02], cards=[DEMO-CARD-01(ACTIVE), DEMO-CARD-02(LOCKED)]",
                normalizedUsername);
    }

    private void upsertGate(String gateId, String displayName, String rawApiKey) {
        byte[] keyHash = CryptoUtil.sha256Utf8(rawApiKey);
        jdbc.sql("""
                INSERT INTO gates (gate_id, display_name, api_key_hash, enabled)
                VALUES (:gateId, :displayName, :apiKeyHash, TRUE)
                ON CONFLICT (gate_id) DO NOTHING
                """)
                .param("gateId", gateId)
                .param("displayName", displayName)
                .param("apiKeyHash", keyHash)
                .update();
    }

    private void seedCardIfAbsent(
            String cardId,
            String status,
            KeyPair keyPair,
            UUID adminId,
            Instant now,
            boolean recordLockAction
    ) {
        Integer exists = jdbc.sql("SELECT COUNT(*) FROM cards WHERE card_id = :cardId")
                .param("cardId", cardId)
                .query(Integer.class)
                .single();
        if (exists > 0) {
            return;
        }
        byte[] spkiDer = keyPair.getPublic().getEncoded();
        byte[] fingerprint = CryptoUtil.sha256(spkiDer);
        Timestamp ts = Timestamp.from(now);

        jdbc.sql("""
                INSERT INTO cards (
                    card_id, algorithm, public_key_spki, key_fingerprint,
                    status, issued_by, issued_at, status_changed_at, last_unblock_seq
                ) VALUES (
                    :cardId, 'ECDSA_P256_SHA256', :spki, :fingerprint,
                    :status, :issuedBy, :issuedAt, :statusChangedAt, 0
                )
                """)
                .param("cardId", cardId)
                .param("spki", spkiDer)
                .param("fingerprint", fingerprint)
                .param("status", status)
                .param("issuedBy", adminId)
                .param("issuedAt", ts)
                .param("statusChangedAt", ts)
                .update();

        jdbc.sql("""
                INSERT INTO admin_actions (action_id, admin_id, card_id, action, before_status, after_status, created_at)
                VALUES (:actionId, :adminId, :cardId, 'ISSUE_CARD', NULL, 'ACTIVE', :createdAt)
                """)
                .param("actionId", UUID.randomUUID())
                .param("adminId", adminId)
                .param("cardId", cardId)
                .param("createdAt", ts)
                .update();

        if (recordLockAction) {
            jdbc.sql("""
                    INSERT INTO admin_actions (action_id, admin_id, card_id, action, before_status, after_status, created_at)
                    VALUES (:actionId, :adminId, :cardId, 'LOCK_CARD', 'ACTIVE', 'LOCKED', :createdAt)
                    """)
                    .param("actionId", UUID.randomUUID())
                    .param("adminId", adminId)
                    .param("cardId", cardId)
                    .param("createdAt", ts)
                    .update();
        }
    }
}
