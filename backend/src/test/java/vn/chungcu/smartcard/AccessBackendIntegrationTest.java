package vn.chungcu.smartcard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import vn.chungcu.smartcard.crypto.EcKeyService;
import vn.chungcu.smartcard.crypto.ManagementKeyProvider;

@SpringBootTest
@AutoConfigureMockMvc
class AccessBackendIntegrationTest {

    private static final String GATE_1_KEY = "demo-gate-01-secret-key-32-bytes!";
    private static final String GATE_2_KEY = "demo-gate-02-secret-key-32-bytes!";

    private static PostgreSQLContainer<?> postgresContainer;
    private static String localSchema;

    @DynamicPropertySource
    static void configureDatasource(DynamicPropertyRegistry registry) {
        if (System.getProperty("test.db.url") == null && DockerClientFactory.instance().isDockerAvailable()) {
            postgresContainer = new PostgreSQLContainer<>("postgres:16-alpine");
            postgresContainer.start();
            registry.add("spring.datasource.url", postgresContainer::getJdbcUrl);
            registry.add("spring.datasource.username", postgresContainer::getUsername);
            registry.add("spring.datasource.password", postgresContainer::getPassword);
        } else {
            String url = System.getProperty("test.db.url", "jdbc:postgresql://localhost:5432/sc_chungcu_test");
            String user = System.getProperty("test.db.user", "sc_app");
            String pass = System.getProperty("test.db.password", "sc_dev_password");
            String schema = "sc_test_" + UUID.randomUUID().toString().replace("-", "");
            executeLocalSchemaStatement("CREATE SCHEMA " + schema);
            localSchema = schema;
            registry.add("spring.datasource.url", () -> url);
            registry.add("spring.datasource.username", () -> user);
            registry.add("spring.datasource.password", () -> pass);
            registry.add("spring.datasource.hikari.schema", () -> schema);
            registry.add("spring.flyway.default-schema", () -> schema);
            registry.add("spring.flyway.schemas", () -> schema);
        }
    }

    @AfterAll
    static void releaseTestDatabase() {
        if (postgresContainer != null) {
            postgresContainer.stop();
        } else if (localSchema != null) {
            executeLocalSchemaStatement("DROP SCHEMA " + localSchema + " CASCADE");
            localSchema = null;
        }
    }

    private static void executeLocalSchemaStatement(String sql) {
        try (Connection conn = DriverManager.getConnection(
                     System.getProperty("test.db.url", "jdbc:postgresql://localhost:5432/sc_chungcu_test"),
                     System.getProperty("test.db.user", "sc_app"),
                     System.getProperty("test.db.password", "sc_dev_password"));
             Statement st = conn.createStatement()) {
            st.execute(sql);
        } catch (SQLException ex) {
            throw new IllegalStateException("Cannot manage the isolated PostgreSQL test schema", ex);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private EcKeyService ecKeyService;

    @Autowired
    private ManagementKeyProvider managementKeyProvider;

    @Test
    void demoSeedAndAuthSeparationWork() throws Exception {
        mockMvc.perform(get("/api/v1/cards"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        // Gate cannot call admin endpoint
        mockMvc.perform(get("/api/v1/cards").header("X-Gate-Key", GATE_1_KEY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/v1/cards/management-public-key"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/cards/management-public-key").header("X-Gate-Key", GATE_1_KEY))
                .andExpect(status().isForbidden());

        String token = loginDemoAdmin();
        MvcResult publicKeyResult = mockMvc.perform(get("/api/v1/cards/management-public-key")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.algorithm").value("ECDSA_P256_SHA256"))
                .andReturn();
        assertThat(objectMapper.readTree(publicKeyResult.getResponse().getContentAsString())
                .get("publicKeyPem").asText()).isEqualTo(managementKeyProvider.getPublicKeyPem());

        // Admin cannot call gate endpoint
        mockMvc.perform(post("/api/v1/access/challenges")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventId": "%s",
                                  "cardId": "DEMO-CARD-01",
                                  "direction": "IN"
                                }
                                """.formatted(UUID.randomUUID().toString())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/v1/cards")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.cardId=='DEMO-CARD-01')].status").value("ACTIVE"))
                .andExpect(jsonPath("$.items[?(@.cardId=='DEMO-CARD-02')].status").value("LOCKED"));
    }

    @Test
    void issueCardRejectsDuplicateIdDuplicateKeyAndUnknownFields() throws Exception {
        String token = loginDemoAdmin();
        KeyPair kp = generateP256KeyPair();
        String pem = EcKeyService.toSpkiPem(kp.getPublic());

        String body = objectMapper.writeValueAsString(new IssuePayload("CARD-UNIQ-01", "ECDSA_P256_SHA256", pem));
        mockMvc.perform(post("/api/v1/cards")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cardId").value("CARD-UNIQ-01"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Duplicate cardId -> 409
        mockMvc.perform(post("/api/v1/cards")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        // Different cardId with same key -> 409
        String sameKeyBody = objectMapper.writeValueAsString(new IssuePayload("CARD-UNIQ-02", "ECDSA_P256_SHA256", pem));
        mockMvc.perform(post("/api/v1/cards")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sameKeyBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        // Extra unknown property rejected (additionalProperties: false) -> 400
        mockMvc.perform(post("/api/v1/cards")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "cardId": "CARD-UNIQ-03",
                                  "algorithm": "ECDSA_P256_SHA256",
                                  "publicKeyPem": %s,
                                  "extra": "not-allowed"
                                }
                                """.formatted(objectMapper.writeValueAsString(pem))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
    }

    @Test
    void fullSwipeInAndOutPlusLockRaceAndIdempotency() throws Exception {
        String token = loginDemoAdmin();
        KeyPair cardKp = generateP256KeyPair();
        String cardId = "CARD-SWIPE-01";
        issueCard(token, cardId, cardKp);

        // 1. Swipe IN
        UUID inEventId = UUID.randomUUID();
        JsonNode ch1 = startChallenge(GATE_1_KEY, inEventId, cardId, "IN");
        // Calling startSwipe again returns same challenge
        JsonNode ch1Repeat = startChallenge(GATE_1_KEY, inEventId, cardId, "IN");
        assertThat(ch1Repeat.get("challengeId").asText()).isEqualTo(ch1.get("challengeId").asText());
        assertThat(ch1Repeat.get("nonce").asText()).isEqualTo(ch1.get("nonce").asText());

        // Changing direction on same eventId -> 409
        mockMvc.perform(post("/api/v1/access/challenges")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId":"%s","cardId":"%s","direction":"OUT"}
                                """.formatted(inEventId, cardId)))
                .andExpect(status().isConflict());

        String sigIn = signAscii(cardKp.getPrivate(), ch1.get("payload").asText());
        String verifyBodyIn = """
                {"eventId":"%s","challengeId":"%s","signature":"%s"}
                """.formatted(inEventId, ch1.get("challengeId").asText(), sigIn);

        mockMvc.perform(post("/api/v1/access/verify")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(verifyBodyIn))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("ALLOW"))
                .andExpect(jsonPath("$.reasonCode").value("GRANTED"))
                .andExpect(jsonPath("$.openDoor").value(true))
                .andExpect(jsonPath("$.duplicate").value(false));

        // Duplicate verify -> openDoor=false, duplicate=true
        mockMvc.perform(post("/api/v1/access/verify")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(verifyBodyIn))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("ALLOW"))
                .andExpect(jsonPath("$.openDoor").value(false))
                .andExpect(jsonPath("$.duplicate").value(true));

        // Wrong gate verifying same event -> 403
        mockMvc.perform(post("/api/v1/access/verify")
                        .header("X-Gate-Key", GATE_2_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(verifyBodyIn))
                .andExpect(status().isForbidden());

        // 2. Concurrent verify on OUT swipe -> at most ONE openDoor=true
        UUID outEventId = UUID.randomUUID();
        JsonNode chOut = startChallenge(GATE_1_KEY, outEventId, cardId, "OUT");
        String sigOut = signAscii(cardKp.getPrivate(), chOut.get("payload").asText());
        String verifyBodyOut = """
                {"eventId":"%s","challengeId":"%s","signature":"%s"}
                """.formatted(outEventId, chOut.get("challengeId").asText(), sigOut);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);
        Callable<JsonNode> task = () -> {
            startGate.await();
            MvcResult res = mockMvc.perform(post("/api/v1/access/verify")
                            .header("X-Gate-Key", GATE_1_KEY)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(verifyBodyOut))
                    .andExpect(status().isOk())
                    .andReturn();
            return objectMapper.readTree(res.getResponse().getContentAsString());
        };
        Future<JsonNode> f1 = pool.submit(task);
        Future<JsonNode> f2 = pool.submit(task);
        startGate.countDown();
        List<JsonNode> concurrentResults = List.of(f1.get(), f2.get());
        pool.shutdown();

        long openDoors = concurrentResults.stream().filter(n -> n.get("openDoor").asBoolean()).count();
        long duplicates = concurrentResults.stream().filter(n -> n.get("duplicate").asBoolean()).count();
        assertThat(openDoors).isEqualTo(1);
        assertThat(duplicates).isEqualTo(1);

        // 3. Portal can filter events for both IN and OUT
        mockMvc.perform(get("/api/v1/access/events")
                        .header("Authorization", "Bearer " + token)
                        .param("cardId", cardId)
                        .param("result", "ALLOW"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));

        // 4. Locking card after challenge issued causes DENY/CARD_LOCKED on verify
        UUID lockedRaceEventId = UUID.randomUUID();
        JsonNode chRace = startChallenge(GATE_1_KEY, lockedRaceEventId, cardId, "IN");
        String sigRace = signAscii(cardKp.getPrivate(), chRace.get("payload").asText());

        mockMvc.perform(patch("/api/v1/cards/{cardId}/status", cardId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LOCKED"));

        mockMvc.perform(post("/api/v1/access/verify")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId":"%s","challengeId":"%s","signature":"%s"}
                                """.formatted(lockedRaceEventId, chRace.get("challengeId").asText(), sigRace)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("DENY"))
                .andExpect(jsonPath("$.reasonCode").value("CARD_LOCKED"))
                .andExpect(jsonPath("$.openDoor").value(false));
    }

    @Test
    void unknownAndLockedCardPersistDenyEventsAndOfflineSyncIsIdempotent() throws Exception {
        String token = loginDemoAdmin();

        UUID unknownEventId = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/access/challenges")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId":"%s","cardId":"UNKNOWN-999","direction":"IN"}
                                """.formatted(unknownEventId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("UNKNOWN_CARD"));

        UUID lockedEventId = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/access/challenges")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId":"%s","cardId":"DEMO-CARD-02","direction":"IN"}
                                """.formatted(lockedEventId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CARD_LOCKED"));

        mockMvc.perform(get("/api/v1/access/events")
                        .header("Authorization", "Bearer " + token)
                        .param("cardId", "UNKNOWN-999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].reasonCode").value("UNKNOWN_CARD"));

        // Offline sync idempotency & conflict
        UUID offlineId = UUID.randomUUID();
        String offlinePayload = """
                {
                  "eventId": "%s",
                  "cardId": "DEMO-CARD-01",
                  "direction": "OUT",
                  "occurredAt": "%s",
                  "reasonCode": "NETWORK_OFFLINE"
                }
                """.formatted(offlineId, Instant.parse("2026-12-04T02:00:00Z"));

        mockMvc.perform(post("/api/v1/access/events/sync")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(offlinePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.openDoor").value(false));

        mockMvc.perform(post("/api/v1/access/events/sync")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(offlinePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true))
                .andExpect(jsonPath("$.openDoor").value(false));

        // Conflicting payload on same eventId -> 409
        mockMvc.perform(post("/api/v1/access/events/sync")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventId": "%s",
                                  "cardId": "DEMO-CARD-01",
                                  "direction": "IN",
                                  "occurredAt": "2026-12-04T02:00:00Z",
                                  "reasonCode": "NETWORK_OFFLINE"
                                }
                                """.formatted(offlineId)))
                .andExpect(status().isConflict());

        Integer count = jdbc.sql("SELECT COUNT(*) FROM access_events WHERE event_id = :id")
                .param("id", offlineId)
                .query(Integer.class)
                .single();
        assertThat(count).isEqualTo(1);
    }

    @Test
    void pinUnblockFlowEnforcesTargetGateAndCardReceiptSignature() throws Exception {
        String token = loginDemoAdmin();
        KeyPair cardKp = generateP256KeyPair();
        String cardId = "CARD-UNBLOCK-01";
        issueCard(token, cardId, cardKp);

        MvcResult createRes = mockMvc.perform(post("/api/v1/cards/{cardId}/pin-unblock-requests", cardId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetGateId\":\"GATE-01\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sequence").value(1))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();

        String requestId = objectMapper.readTree(createRes.getResponse().getContentAsString())
                .get("requestId").asText();

        // Second pending request -> 409
        mockMvc.perform(post("/api/v1/cards/{cardId}/pin-unblock-requests", cardId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetGateId\":\"GATE-01\"}"))
                .andExpect(status().isConflict());

        // GATE-02 gets 204 (cannot receive GATE-01 command)
        mockMvc.perform(get("/api/v1/gate/cards/{cardId}/pin-unblock-requests/next", cardId)
                        .header("X-Gate-Key", GATE_2_KEY))
                .andExpect(status().isNoContent());

        // GATE-01 gets command + valid management signature
        MvcResult cmdRes = mockMvc.perform(get("/api/v1/gate/cards/{cardId}/pin-unblock-requests/next", cardId)
                        .header("X-Gate-Key", GATE_1_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.command").value("SC1-UNBLOCK|" + requestId + "|" + cardId + "|GATE-01|1"))
                .andReturn();

        JsonNode cmdNode = objectMapper.readTree(cmdRes.getResponse().getContentAsString());
        byte[] cmdSigBytes = Base64.getDecoder().decode(cmdNode.get("commandSignature").asText());
        assertThat(ecKeyService.verifyDerSignature(
                managementKeyProvider.getPublicKey().getEncoded(),
                cmdNode.get("command").asText(),
                cmdSigBytes
        )).isTrue();

        // Card signs ACK
        String ackMsg = "SC1-ACK|" + requestId + "|" + cardId + "|GATE-01|1|SUCCEEDED";
        String ackSig = signAscii(cardKp.getPrivate(), ackMsg);

        // GATE-02 cannot ACK GATE-01 request -> 403
        mockMvc.perform(post("/api/v1/gate/pin-unblock-requests/{requestId}/ack", requestId)
                        .header("X-Gate-Key", GATE_2_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"outcome":"SUCCEEDED","receiptSignature":"%s"}
                                """.formatted(ackSig)))
                .andExpect(status().isForbidden());

        // Invalid signature keeps PENDING -> 403
        String badAckSig = signAscii(cardKp.getPrivate(), ackMsg.replace("SUCCEEDED", "FAILED"));
        mockMvc.perform(post("/api/v1/gate/pin-unblock-requests/{requestId}/ack", requestId)
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"outcome":"SUCCEEDED","receiptSignature":"%s"}
                                """.formatted(badAckSig)))
                .andExpect(status().isForbidden());

        // Valid ACK completes request
        mockMvc.perform(post("/api/v1/gate/pin-unblock-requests/{requestId}/ack", requestId)
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"outcome":"SUCCEEDED","receiptSignature":"%s"}
                                """.formatted(ackSig)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        // Retry identical ACK -> 200; conflicting ACK -> 409
        mockMvc.perform(post("/api/v1/gate/pin-unblock-requests/{requestId}/ack", requestId)
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"outcome":"SUCCEEDED","receiptSignature":"%s"}
                                """.formatted(ackSig)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        mockMvc.perform(post("/api/v1/gate/pin-unblock-requests/{requestId}/ack", requestId)
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"outcome":"FAILED","receiptSignature":"%s"}
                                """.formatted(badAckSig)))
                .andExpect(status().isConflict());

        // Next request increments sequence to 2
        mockMvc.perform(post("/api/v1/cards/{cardId}/pin-unblock-requests", cardId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetGateId\":\"GATE-02\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sequence").value(2));
    }

    @Test
    void expiredChallengeSignatureInvalidAndChallengeMismatchPersistDeny() throws Exception {
        String token = loginDemoAdmin();
        KeyPair cardKp = generateP256KeyPair();
        String cardId = "CARD-EDGE-01";
        issueCard(token, cardId, cardKp);

        // 1. Expired challenge on retry of startSwipe -> commits DENY/CHALLENGE_EXPIRED and returns 409
        UUID expiredStartEventId = UUID.randomUUID();
        JsonNode chExpired = startChallenge(GATE_1_KEY, expiredStartEventId, cardId, "IN");
        jdbc.sql("""
                UPDATE challenges
                SET issued_at = NOW() - INTERVAL '120 seconds',
                    expires_at = NOW() - INTERVAL '60 seconds'
                WHERE challenge_id = :id
                """)
                .param("id", UUID.fromString(chExpired.get("challengeId").asText()))
                .update();

        mockMvc.perform(post("/api/v1/access/challenges")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId":"%s","cardId":"%s","direction":"IN"}
                                """.formatted(expiredStartEventId, cardId)))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/v1/access/events")
                        .header("Authorization", "Bearer " + token)
                        .param("cardId", cardId)
                        .param("result", "DENY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].reasonCode").value("CHALLENGE_EXPIRED"));

        // 2. Tampered direction signature -> DENY/SIGNATURE_INVALID
        UUID badSigEventId = UUID.randomUUID();
        JsonNode chBadSig = startChallenge(GATE_1_KEY, badSigEventId, cardId, "IN");
        String tamperedSig = signAscii(cardKp.getPrivate(), chBadSig.get("payload").asText().replace("|IN", "|OUT"));

        mockMvc.perform(post("/api/v1/access/verify")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId":"%s","challengeId":"%s","signature":"%s"}
                                """.formatted(badSigEventId, chBadSig.get("challengeId").asText(), tamperedSig)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("DENY"))
                .andExpect(jsonPath("$.reasonCode").value("SIGNATURE_INVALID"))
                .andExpect(jsonPath("$.openDoor").value(false));

        // 3. Reusing old challengeId with new eventId -> DENY/CHALLENGE_MISMATCH
        UUID newEventId = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/access/verify")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId":"%s","challengeId":"%s","signature":"%s"}
                                """.formatted(newEventId, chBadSig.get("challengeId").asText(), tamperedSig)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("DENY"))
                .andExpect(jsonPath("$.reasonCode").value("CHALLENGE_MISMATCH"))
                .andExpect(jsonPath("$.openDoor").value(false));

        // 4. Offline sync PIN_INVALID after challenge was issued marks challenge used
        UUID pinInvalidEventId = UUID.randomUUID();
        JsonNode chPinInvalid = startChallenge(GATE_1_KEY, pinInvalidEventId, cardId, "OUT");
        mockMvc.perform(post("/api/v1/access/events/sync")
                        .header("X-Gate-Key", GATE_1_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventId": "%s",
                                  "cardId": "%s",
                                  "direction": "OUT",
                                  "occurredAt": "2026-12-04T02:05:00Z",
                                  "reasonCode": "PIN_INVALID"
                                }
                                """.formatted(pinInvalidEventId, cardId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.openDoor").value(false));

        Integer usedCount = jdbc.sql("""
                SELECT COUNT(*) FROM challenges
                WHERE challenge_id = :id AND used_at IS NOT NULL
                """)
                .param("id", UUID.fromString(chPinInvalid.get("challengeId").asText()))
                .query(Integer.class)
                .single();
        assertThat(usedCount).isEqualTo(1);

        // 5. Not found checks
        mockMvc.perform(patch("/api/v1/cards/{cardId}/status", "NO-SUCH-CARD")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/cards/{cardId}/pin-unblock-requests", "NO-SUCH-CARD")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());

        // 6. Time window filter [from, to) (to is exclusive)
        mockMvc.perform(get("/api/v1/access/events")
                        .header("Authorization", "Bearer " + token)
                        .param("cardId", cardId)
                        .param("from", "2026-12-04T02:05:00Z")
                        .param("to", "2026-12-04T02:05:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    private String loginDemoAdmin() throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin-demo\",\"password\":\"DemoAdmin@2026\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    void householdNumbersMembersAndRequiresHeadSignature() throws Exception {
        String auth = "Bearer " + loginDemoAdmin();
        KeyPair head = generateP256KeyPair();
        issueInRoom(auth, "HH-HEAD", head, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.room").value("1204"))
                .andExpect(jsonPath("$.memberNo").value(1))
                .andExpect(jsonPath("$.householdHead").value(true));

        KeyPair member = generateP256KeyPair();
        issueInRoom(auth, "HH-MEMBER", member, null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("HEAD_APPROVAL_REQUIRED"));
        // Chữ ký không phải của thẻ chủ hộ bị từ chối.
        issueInRoom(auth, "HH-MEMBER", member, approve(auth, "HH-HEAD", "ADD_MEMBER", null, member))
                .andExpect(status().isForbidden());
        String approval = approve(auth, "HH-HEAD", "ADD_MEMBER", null, head);
        issueInRoom(auth, "HH-MEMBER", member, approval)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.memberNo").value(2))
                .andExpect(jsonPath("$.householdHead").value(false));
        // Một lần duyệt chỉ dùng cho một thẻ.
        issueInRoom(auth, "HH-THIRD", generateP256KeyPair(), approval).andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/cards").param("floor", "12").param("room", "1204").param("q", "hh-")
                        .header("Authorization", auth))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].cardId").value("HH-HEAD"));
        mockMvc.perform(get("/api/v1/cards").param("q", "HH%").header("Authorization", auth))
                .andExpect(jsonPath("$.total").value(0));

        mockMvc.perform(post("/api/v1/cards/HH-MEMBER/household-lock").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approve(auth, "HH-HEAD", "LOCK_MEMBER", "HH-MEMBER", head)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LOCKED"));
        mockMvc.perform(patch("/api/v1/cards/HH-MEMBER/household-head").header("Authorization", auth))
                .andExpect(status().isConflict());
        mockMvc.perform(patch("/api/v1/cards/HH-MEMBER/status").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/cards/HH-MEMBER/household-head").header("Authorization", auth))
                .andExpect(jsonPath("$.householdHead").value(true));
        mockMvc.perform(get("/api/v1/cards").param("cardId", "HH-HEAD").header("Authorization", auth))
                .andExpect(jsonPath("$.items[0].householdHead").value(false));
    }

    @Test
    void managerOpensDoorOnceAndCancelledCardStaysCancelled() throws Exception {
        String auth = "Bearer " + loginDemoAdmin();
        issueCard(auth.substring(7), "OPEN-CARD", generateP256KeyPair());
        String body = "{\"gateId\":\"GATE-01\",\"direction\":\"IN\",\"reason\":\"The hong\"}";
        mockMvc.perform(post("/api/v1/cards/OPEN-CARD/manual-open").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        String gateKey = "demo-gate-01-secret-key-32-bytes!";
        mockMvc.perform(post("/api/v1/gate/manual-opens/claim").header("X-Gate-Key", gateKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cardId").value("OPEN-CARD"));
        mockMvc.perform(post("/api/v1/gate/manual-opens/claim").header("X-Gate-Key", gateKey))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/access/events").param("cardId", "OPEN-CARD").header("Authorization", auth))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].reasonCode").value("MANUAL_OPEN"))
                .andExpect(jsonPath("$.items[0].source").value("MANAGER"));

        mockMvc.perform(patch("/api/v1/cards/OPEN-CARD/resident").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"residentName\":\"Le Van Cuong\"}"))
                .andExpect(jsonPath("$.residentName").value("Le Van Cuong"));
        mockMvc.perform(get("/api/v1/cards").param("q", "van cuong").header("Authorization", auth))
                .andExpect(jsonPath("$.items[0].cardId").value("OPEN-CARD"));
        mockMvc.perform(get("/api/v1/access/events").param("cardId", "OPEN-CARD").header("Authorization", auth))
                .andExpect(jsonPath("$.items[0].residentName").value("Le Van Cuong"));

        mockMvc.perform(post("/api/v1/cards/OPEN-CARD/cancel").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(patch("/api/v1/cards/OPEN-CARD/status").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/cards/OPEN-CARD/manual-open").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    private org.springframework.test.web.servlet.ResultActions issueInRoom(
            String auth, String cardId, KeyPair kp, String approval) throws Exception {
        java.util.Map<String, Object> body = new java.util.HashMap<>(java.util.Map.of(
                "cardId", cardId, "algorithm", "ECDSA_P256_SHA256",
                "publicKeyPem", EcKeyService.toSpkiPem(kp.getPublic()), "floor", 12, "roomNo", 4));
        if (approval != null) {
            body.put("approval", objectMapper.readTree(approval));
        }
        return mockMvc.perform(post("/api/v1/cards").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
    }

    private String approve(String auth, String headCardId, String action, String target, KeyPair signer)
            throws Exception {
        java.util.Map<String, String> body = new java.util.HashMap<>(
                java.util.Map.of("headCardId", headCardId, "action", action));
        if (target != null) {
            body.put("targetCardId", target);
        }
        JsonNode challenge = objectMapper.readTree(mockMvc.perform(post("/api/v1/cards/household-challenges")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(signer.getPrivate());
        signature.update(challenge.get("payload").asText().getBytes(StandardCharsets.US_ASCII));
        return objectMapper.writeValueAsString(java.util.Map.of(
                "challengeId", challenge.get("challengeId").asText(),
                "signature", Base64.getEncoder().encodeToString(signature.sign())));
    }

    private void issueCard(String token, String cardId, KeyPair kp) throws Exception {
        String body = objectMapper.writeValueAsString(
                new IssuePayload(cardId, "ECDSA_P256_SHA256", EcKeyService.toSpkiPem(kp.getPublic()))
        );
        mockMvc.perform(post("/api/v1/cards")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
    }

    private JsonNode startChallenge(String gateKey, UUID eventId, String cardId, String direction) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/access/challenges")
                        .header("X-Gate-Key", gateKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId":"%s","cardId":"%s","direction":"%s"}
                                """.formatted(eventId, cardId, direction)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private static KeyPair generateP256KeyPair() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        return kpg.generateKeyPair();
    }

    private static String signAscii(PrivateKey privateKey, String message) throws Exception {
        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(privateKey);
        sig.update(message.getBytes(StandardCharsets.US_ASCII));
        return Base64.getEncoder().encodeToString(sig.sign());
    }

    private record IssuePayload(String cardId, String algorithm, String publicKeyPem) {}
}
