package vn.chungcu.smartcard.applet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.smartcardio.ResponseAPDU;

/** Runs against a demo HTTP server and the same jCardSim applet used by the card team. */
public final class AppletBackendDemo {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final URI api;
    private final Map<String, String> gateAuth =
            Map.of("X-Gate-Key", env("APP_DEMO_GATE1_KEY", "demo-gate-01-secret-key-32-bytes!"));
    private final String gateId = "GATE-01";

    private AppletBackendDemo(URI api) {
        this.api = api;
    }

    public static void main(String[] args) throws Exception {
        new AppletBackendDemo(URI.create(args[0].replaceAll("/+$", "") + "/")).run();
    }

    private void run() throws Exception {
        JsonNode session = request("auth/login", Map.of(),
                Map.of("username", env("APP_DEMO_ADMIN_USERNAME", "admin-demo"),
                        "password", env("APP_DEMO_ADMIN_PASSWORD", "DemoAdmin@2026")), 200);
        Map<String, String> adminAuth = Map.of("Authorization", "Bearer " + session.required("accessToken").asText());

        // Each run uses a fresh identity so its log contains exactly the two physical swipes below.
        String cardId = "SIM-" + UUID.randomUUID().toString().substring(0, 18);
        String pin = "%06d".formatted(new SecureRandom().nextInt(1_000_000));
        JsonNode management = request("cards/management-public-key", adminAuth, null, 200);
        check("ECDSA_P256_SHA256".equals(management.required("algorithm").asText()),
                "Unexpected management key algorithm");
        String publicKeyPem = management.required("publicKeyPem").asText();
        String base64Key = publicKeyPem.replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "").replaceAll("\\s+", "");
        PublicKey managementKey = KeyFactory.getInstance("EC").generatePublic(
                new X509EncodedKeySpec(Base64.getDecoder().decode(base64Key)));
        TestCard card = new TestCard(cardId, TestCard.sec1Point(managementKey), pin);
        byte[] publicPoint = data(card.send(0x11, 0, (byte[]) null), "GET_PUBLIC_KEY");
        JsonNode issued = request("cards", adminAuth, Map.of("cardId", cardId, "algorithm", "ECDSA_P256_SHA256",
                "publicKeyPem", TestCard.spkiPem(publicPoint)), 201);
        check(cardId.equals(issued.required("cardId").asText()) && "ACTIVE".equals(issued.required("status").asText()),
                "Card was not issued as ACTIVE");
        System.out.println("Issued " + cardId);

        Map<String, String> expected = new HashMap<>();
        for (String direction : new String[]{"IN", "OUT"}) {
            String eventId = UUID.randomUUID().toString();
            JsonNode challenge = request("access/challenges", gateAuth,
                    Map.of("eventId", eventId, "cardId", cardId, "direction", direction), 200);
            String challengeId = challenge.required("challengeId").asText();
            String payload = String.join("|", "SC1", challengeId, challenge.required("nonce").asText(),
                    cardId, gateId, direction);
            check(payload.equals(challenge.required("payload").asText())
                            && eventId.equals(challenge.required("eventId").asText())
                            && cardId.equals(challenge.required("cardId").asText())
                            && gateId.equals(challenge.required("gateId").asText())
                            && direction.equals(challenge.required("direction").asText()),
                    "Challenge does not match the pending swipe");
            check(card.send(0x40, 0, payload).getSW() == 0x6982, "Applet accepted SIGN_ACCESS without fresh PIN");
            data(card.verifyPin(1, pin), "VERIFY_PIN");
            byte[] signature = data(card.send(0x40, 0, payload), "SIGN_ACCESS");
            Map<String, String> verify = Map.of("eventId", eventId, "challengeId", challengeId,
                    "signature", Base64.getEncoder().encodeToString(signature));
            checkDecision(request("access/verify", gateAuth, verify, 200), eventId, false);
            checkDecision(request("access/verify", gateAuth, verify, 200), eventId, true);
            expected.put(eventId, direction);
            System.out.printf("%s %s ALLOW; retry openDoor=false%n", direction, eventId);
        }

        JsonNode page = request("access/events?cardId=" + cardId, adminAuth, null, 200);
        check(page.required("total").asInt() == 2 && page.required("items").size() == 2,
                "Expected exactly two logged swipes");
        for (JsonNode entry : page.required("items")) {
            String direction = expected.remove(entry.required("eventId").asText());
            check(direction != null && direction.equals(entry.required("direction").asText())
                            && cardId.equals(entry.required("cardId").asText())
                            && gateId.equals(entry.required("gateId").asText())
                            && "ALLOW".equals(entry.required("result").asText())
                            && "GRANTED".equals(entry.required("reasonCode").asText()),
                    "Unexpected access log entry");
        }
        check(expected.isEmpty(), "Missing access log entry");
        System.out.println("PASS: both APDU-signed swipes recorded once by the backend.");

        String wrongPin = pin.equals("000000") ? "000001" : "000000";
        card.verifyPin(1, wrongPin);
        card.verifyPin(1, wrongPin);
        check(card.verifyPin(1, wrongPin).getSW() == 0x6983, "PIN did not lock after three failures");
        JsonNode created = request("cards/" + cardId + "/pin-unblock-requests", adminAuth,
                Map.of("targetGateId", gateId), 201);
        String requestId = created.required("requestId").asText();
        JsonNode command = request("gate/cards/" + cardId + "/pin-unblock-requests/next",
                gateAuth, null, 200);
        check(requestId.equals(command.required("requestId").asText())
                        && gateId.equals(command.required("targetGateId").asText()),
                "Received an unblock command for the wrong card or gate");
        byte[] commandSignature = Base64.getDecoder().decode(command.required("commandSignature").asText());
        byte[] receipt = data(card.send(0x50, 0,
                TestCard.unblockData(command.required("command").asText(), commandSignature)), "UNBLOCK_PIN");
        check(receipt.length > 1 && receipt[0] == 1, "Applet did not unblock PIN");
        JsonNode acknowledged = request("gate/pin-unblock-requests/" + requestId + "/ack",
                gateAuth, Map.of("outcome", "SUCCEEDED",
                        "receiptSignature", Base64.getEncoder().encodeToString(
                                java.util.Arrays.copyOfRange(receipt, 1, receipt.length))), 200);
        check("SUCCEEDED".equals(acknowledged.required("status").asText()),
                "Backend did not verify signed card receipt");
        data(card.verifyPin(1, pin), "VERIFY_PIN after unblock");
        System.out.println("PASS: backend management command unlocked the applet and verified its receipt.");
    }

    private static void checkDecision(JsonNode result, String eventId, boolean duplicate) {
        check(eventId.equals(result.required("eventId").asText())
                        && "ALLOW".equals(result.required("result").asText())
                        && "GRANTED".equals(result.required("reasonCode").asText())
                        && result.required("duplicate").isBoolean() && result.get("duplicate").booleanValue() == duplicate
                        && result.required("openDoor").isBoolean() && result.get("openDoor").booleanValue() != duplicate,
                "Unexpected verify decision: " + result);
    }

    private JsonNode request(String path, Map<String, String> headers, Map<String, String> body,
                             int expectedStatus) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(api.resolve(path)).timeout(Duration.ofSeconds(20));
        headers.forEach(req::header);
        if (body != null) {
            req.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        }
        HttpResponse<String> response = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
        check(response.statusCode() == expectedStatus, path + " returned HTTP " + response.statusCode());
        return json.readTree(response.body());
    }

    private static byte[] data(ResponseAPDU response, String operation) {
        check(response.getSW() == 0x9000, "%s returned SW=%04X".formatted(operation, response.getSW()));
        return response.getData();
    }

    private static String env(String name, String fallback) {
        return System.getenv().getOrDefault(name, fallback);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
