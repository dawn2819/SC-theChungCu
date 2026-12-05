package vn.chungcu.desktop;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class BackendApiClient {
    public record ChallengeResult(
        String eventId,
        String challengeId,
        String nonce,
        String cardId,
        String gateId,
        String direction,
        String payload
    ) {}

    public record VerifyResult(
        String eventId,
        String result,
        String reasonCode,
        boolean duplicate,
        boolean openDoor,
        String rawJson
    ) {}

    public record PinUnblockTask(
        String requestId,
        String cardId,
        String targetGateId,
        String command,
        String signatureBase64,
        String apduPayloadBase64
    ) {}

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private String baseUrl = "http://localhost:8080/api/v1";
    private String adminToken = null;

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
    }

    public boolean hasAdminToken() {
        return adminToken != null && !adminToken.isBlank();
    }

    public void loginAdmin(String username, String password) throws Exception {
        String body = String.format(
            "{\"username\":\"%s\",\"password\":\"%s\"}",
            escapeJson(username), escapeJson(password)
        );
        String resp = postJson("auth/login", Map.of(), body, 200);
        this.adminToken = extractString(resp, "accessToken");
    }

    public String issueCard(String cardId, String publicKeyPem) throws Exception {
        if (!hasAdminToken()) {
            throw new IllegalStateException("Vui lòng đăng nhập Admin trước khi đăng ký thẻ.");
        }
        String body = String.format(
            "{\"cardId\":\"%s\",\"algorithm\":\"ECDSA_P256_SHA256\",\"publicKeyPem\":\"%s\"}",
            escapeJson(cardId), escapeJson(publicKeyPem)
        );
        return postJson("cards", Map.of("Authorization", "Bearer " + adminToken), body, 201);
    }

    public String getManagementPublicKeyPem() throws Exception {
        Map<String, String> headers = hasAdminToken()
                ? Map.of("Authorization", "Bearer " + adminToken)
                : Map.of();
        String resp = getJson("cards/management-public-key", headers);
        if (resp == null || resp.isBlank()) {
            throw new RuntimeException("Backend không trả về khóa công khai quản trị.");
        }
        if (resp.trim().startsWith("-----BEGIN")) {
            return resp.trim();
        }
        return extractString(resp, "publicKeyPem");
    }

    public ChallengeResult requestChallenge(String gateKey, String eventId, String cardId, String direction) throws Exception {
        String body = String.format(
            "{\"eventId\":\"%s\",\"cardId\":\"%s\",\"direction\":\"%s\"}",
            escapeJson(eventId), escapeJson(cardId), escapeJson(direction)
        );
        String resp = postJson("access/challenges", Map.of("X-Gate-Key", gateKey), body, 200);

        String challengeId = extractString(resp, "challengeId");
        String nonce = extractString(resp, "nonce");
        String gateId = extractString(resp, "gateId");
        String payload = extractOptionalString(resp, "payload");
        if (payload == null || payload.isBlank()) {
            payload = String.join("|", "SC1", challengeId, nonce, cardId, gateId, direction);
        }
        return new ChallengeResult(eventId, challengeId, nonce, cardId, gateId, direction, payload);
    }

    public VerifyResult verifyAccess(String gateKey, String eventId, String challengeId, byte[] derSignature) throws Exception {
        String sigB64 = Base64.getEncoder().encodeToString(derSignature);
        String body = String.format(
            "{\"eventId\":\"%s\",\"challengeId\":\"%s\",\"signature\":\"%s\"}",
            escapeJson(eventId), escapeJson(challengeId), escapeJson(sigB64)
        );
        String resp = postJson("access/verify", Map.of("X-Gate-Key", gateKey), body, 200);

        String respEventId = extractOptionalString(resp, "eventId");
        String resolvedEventId = (respEventId != null && !respEventId.isBlank()) ? respEventId : eventId;
        String result = extractString(resp, "result");
        String reasonCode = extractOptionalString(resp, "reasonCode");
        boolean duplicate = extractBoolean(resp, "duplicate");
        boolean openDoor = extractBoolean(resp, "openDoor");
        return new VerifyResult(resolvedEventId, result, reasonCode != null ? reasonCode : "", duplicate, openDoor, resp);
    }

    /**
     * Gửi MỘT sự kiện từ chối tại cổng lên POST /access/events/sync. Theo OpenAPI, endpoint nhận
     * đúng một đối tượng (không phải mảng); gửi trùng cùng nội dung trả biên nhận duplicate=true.
     */
    public String syncOfflineEvent(String gateKey, OfflineSyncManager.OfflineAccessEvent ev) throws Exception {
        String body = String.format(
            "{\"eventId\":\"%s\",\"cardId\":\"%s\",\"direction\":%s,\"reasonCode\":\"%s\",\"occurredAt\":\"%s\"}",
            escapeJson(ev.eventId()),
            escapeJson(ev.cardId()),
            // null: lần nhập PIN tại trạm (đọc/ghi hồ sơ, đổi PIN), không thuộc lượt ra/vào
            ev.direction() == null ? "null" : "\"" + escapeJson(ev.direction()) + "\"",
            escapeJson(ev.reasonCode()),
            escapeJson(ev.occurredAt())
        );
        return postJson("access/events/sync", Map.of("X-Gate-Key", gateKey), body, 200);
    }

    public PinUnblockTask fetchNextPinUnblockRequest(String gateKey, String cardId) throws Exception {
        String encodedCardId = URLEncoder.encode(cardId, StandardCharsets.UTF_8);
        String path = "gate/cards/" + encodedCardId + "/pin-unblock-requests/next";
        String resp = getJson(path, Map.of("X-Gate-Key", gateKey));
        if (resp == null || resp.isBlank()) {
            return null;
        }
        String requestId = extractOptionalString(resp, "requestId");
        if (requestId == null || requestId.isBlank()) {
            return null;
        }
        String targetGateId = extractOptionalString(resp, "targetGateId");
        String command = extractOptionalString(resp, "command");
        // Backend trả chữ ký lệnh trong trường commandSignature (xem docs/openapi.yaml).
        String signature = extractOptionalString(resp, "commandSignature");
        if (signature == null || signature.isBlank()) {
            signature = extractOptionalString(resp, "signature");
        }
        String apduPayloadB64 = extractOptionalString(resp, "apduPayloadBase64");
        return new PinUnblockTask(requestId, cardId, targetGateId, command, signature, apduPayloadB64);
    }

    public String ackPinUnblockRequest(String gateKey, String requestId, byte[] receiptSignature) throws Exception {
        String encodedReqId = URLEncoder.encode(requestId, StandardCharsets.UTF_8);
        String sigB64 = Base64.getEncoder().encodeToString(receiptSignature);
        // Thẻ chỉ ký biên nhận "SC1-ACK|...|SUCCEEDED" khi đã mở khóa PIN, nên kết quả luôn là SUCCEEDED.
        String body = String.format("{\"outcome\":\"SUCCEEDED\",\"receiptSignature\":\"%s\"}", escapeJson(sigB64));
        return postJson("gate/pin-unblock-requests/" + encodedReqId + "/ack", Map.of("X-Gate-Key", gateKey), body, 200);
    }

    public static boolean isNetworkException(Throwable t) {
        Throwable cur = t;
        while (cur != null) {
            if (cur instanceof IOException) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private String postJson(String path, Map<String, String> headers, String jsonBody, int expectedStatus) throws Exception {
        URI target = URI.create(baseUrl + "/").resolve(path);
        HttpRequest.Builder req = HttpRequest.newBuilder(target)
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody));
        headers.forEach(req::header);

        HttpResponse<String> response = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != expectedStatus) {
            throw new RuntimeException("API " + path + " trả về HTTP " + response.statusCode() + ": " + response.body());
        }
        return response.body();
    }

    private String getJson(String path, Map<String, String> headers) throws Exception {
        URI target = URI.create(baseUrl + "/").resolve(path);
        HttpRequest.Builder req = HttpRequest.newBuilder(target)
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .GET();
        headers.forEach(req::header);

        HttpResponse<String> response = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 204 || response.statusCode() == 404) {
            return null;
        }
        if (response.statusCode() != 200) {
            throw new RuntimeException("API GET " + path + " trả về HTTP " + response.statusCode() + ": " + response.body());
        }
        return response.body();
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private static String extractString(String json, String key) {
        String val = extractOptionalString(json, key);
        if (val == null) {
            throw new RuntimeException("Không tìm thấy trường '" + key + "' trong phản hồi: " + json);
        }
        return val;
    }

    private static String extractOptionalString(String json, String key) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
        Matcher m = p.matcher(json);
        if (!m.find()) return null;
        return m.group(1)
                .replace("\\n", "\n")
                .replace("\\r", "\r")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }

    private static boolean extractBoolean(String json, String key) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(true|false)");
        Matcher m = p.matcher(json);
        if (!m.find()) {
            throw new RuntimeException("Không tìm thấy trường boolean '" + key + "' trong phản hồi: " + json);
        }
        return Boolean.parseBoolean(m.group(1));
    }
}