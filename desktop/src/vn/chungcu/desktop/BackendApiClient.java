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
    /** Backend trả lỗi HTTP; {@code code} là mã nghiệp vụ trong phản hồi (VD: CARD_LOCKED). */
    public static class ApiError extends RuntimeException {
        private final int status;
        private final String code;

        public ApiError(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        public int status() {
            return status;
        }

        public String code() {
            return code;
        }
    }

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

    /** Chữ ký của thẻ chủ hộ trên thử thách do máy chủ phát. */
    public record Approval(String challengeId, String signature) {}

    public record HouseholdChallenge(String challengeId, String payload) {}

    public record IssuedCard(String cardId, String status, boolean pinBlocked, Integer floor, String room,
            Integer memberNo, boolean householdHead, String residentName) {
        /** Mã cư dân: số phòng và số thứ tự trong hộ, ví dụ 1204-02. */
        public String residentCode() {
            return room == null ? null : residentCode(room, memberNo);
        }

        public static String residentCode(String room, int memberNo) {
            return String.format("%s-%02d", room, memberNo);
        }
    }

    public record IssuedCards(java.util.List<IssuedCard> items, long total) {}

    /** Một đối tượng JSON phẳng; ngoặc nhọn nằm trong chuỗi không làm đứt đối tượng. */
    private static final Pattern FLAT_OBJECT = Pattern.compile("\\{(?:[^{}\"]|\"(?:[^\"\\\\]|\\\\.)*\")*\\}");

    public IssuedCard issueCard(String cardId, String publicKeyPem, int floor, int roomNo, Approval approval,
            String residentName) throws Exception {
        String body = String.format(
            "{\"cardId\":\"%s\",\"algorithm\":\"RSA_SHA256\",\"publicKeyPem\":\"%s\",\"floor\":%d,\"roomNo\":%d,\"residentName\":\"%s\"%s}",
            escapeJson(cardId), escapeJson(publicKeyPem), floor, roomNo, escapeJson(residentName),
            approval == null ? "" : ",\"approval\":" + json(approval)
        );
        return parseCard(postJson("cards", adminHeaders(), body, 201));
    }

    /** Thẻ đã cấp (tối đa 100 thẻ đầu). Tham số rỗng nghĩa là không lọc. */
    public IssuedCards listCards(String codePart, String floor, String room) throws Exception {
        StringBuilder path = new StringBuilder("cards?size=100");
        if (!codePart.isBlank()) path.append("&q=").append(URLEncoder.encode(codePart, StandardCharsets.UTF_8));
        if (floor.matches("[1-9][0-9]?")) path.append("&floor=").append(floor);
        if (room.matches("[0-9]{3,4}")) path.append("&room=").append(room);
        return parseCards(getJson(path.toString(), adminHeaders()));
    }

    /** Thẻ đã cấp theo đúng mã, hoặc {@code null} nếu chưa đăng ký. */
    public IssuedCard findCard(String cardId) throws Exception {
        String path = "cards?size=1&cardId=" + URLEncoder.encode(cardId, StandardCharsets.UTF_8);
        java.util.List<IssuedCard> items = parseCards(getJson(path, adminHeaders())).items();
        return items.isEmpty() ? null : items.get(0);
    }

    public HouseholdChallenge householdChallenge(String headCardId, String action, String targetCardId)
            throws Exception {
        String body = String.format("{\"headCardId\":\"%s\",\"action\":\"%s\",\"targetCardId\":%s}",
                escapeJson(headCardId), action, targetCardId == null ? "null" : "\"" + escapeJson(targetCardId) + "\"");
        String resp = postJson("cards/household-challenges", adminHeaders(), body, 200);
        return new HouseholdChallenge(extractString(resp, "challengeId"), extractString(resp, "payload"));
    }

    public void lockByHead(String cardId, Approval approval) throws Exception {
        postJson(cardPath(cardId) + "/household-lock", adminHeaders(), json(approval), 200);
    }

    public void makeHead(String cardId) throws Exception {
        sendJson("PATCH", cardPath(cardId) + "/household-head", adminHeaders(), "", 200);
    }

    /** Ghi họ tên chủ thẻ trên máy chủ; chuỗi rỗng là xóa. */
    public void updateResidentName(String cardId, String name) throws Exception {
        sendJson("PATCH", cardPath(cardId) + "/resident", adminHeaders(),
                "{\"residentName\":\"" + escapeJson(name) + "\"}", 200);
    }

    public void setCardStatus(String cardId, String status) throws Exception {
        sendJson("PATCH", cardPath(cardId) + "/status", adminHeaders(), "{\"status\":\"" + status + "\"}", 200);
    }

    public void cancelCard(String cardId) throws Exception {
        postJson(cardPath(cardId) + "/cancel", adminHeaders(), "", 200);
    }

    public void manualOpen(String cardId, String gateId, String direction, String reason) throws Exception {
        postJson(cardPath(cardId) + "/manual-open", adminHeaders(), String.format(
                "{\"gateId\":\"%s\",\"direction\":\"%s\",\"reason\":\"%s\"}",
                escapeJson(gateId), direction, escapeJson(reason)), 200);
    }

    /** Lệnh mở cửa của ban quản lý đang chờ cổng này, hoặc {@code null}. Trả về chiều IN/OUT. */
    public String claimManualOpen(String gateKey) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/").resolve("gate/manual-opens/claim"))
                .timeout(Duration.ofSeconds(5))
                .header("X-Gate-Key", gateKey)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 204) {
            return null;
        }
        if (response.statusCode() != 200) {
            throw error("gate/manual-opens/claim", response);
        }
        return extractString(response.body(), "direction");
    }

    /** Yêu cầu mở khóa PIN, thực hiện tại cổng chỉ định. Đã có yêu cầu đang chờ thì giữ yêu cầu đó. */
    public void requestPinUnblock(String cardId, String gateId) throws Exception {
        try {
            postJson(cardPath(cardId) + "/pin-unblock-requests", adminHeaders(),
                    "{\"targetGateId\":\"" + escapeJson(gateId) + "\"}", 201);
        } catch (ApiError ex) {
            if (ex.status() != 409) {
                throw ex;
            }
        }
    }

    private static String cardPath(String cardId) {
        return "cards/" + URLEncoder.encode(cardId, StandardCharsets.UTF_8);
    }

    private static String json(Approval approval) {
        return String.format("{\"challengeId\":\"%s\",\"signature\":\"%s\"}",
                escapeJson(approval.challengeId()), escapeJson(approval.signature()));
    }

    static IssuedCards parseCards(String resp) {
        java.util.List<IssuedCard> items = new java.util.ArrayList<>();
        Matcher object = FLAT_OBJECT.matcher(resp.substring(resp.indexOf('[') + 1));
        while (object.find()) {
            items.add(parseCard(object.group()));
        }
        Integer total = extractNumber(resp, "total");
        return new IssuedCards(items, total != null ? total : items.size());
    }

    private static IssuedCard parseCard(String json) {
        return new IssuedCard(extractString(json, "cardId"), extractString(json, "status"),
                extractBoolean(json, "pinBlocked"), extractNumber(json, "floor"), extractOptionalString(json, "room"),
                extractNumber(json, "memberNo"), extractBoolean(json, "householdHead"),
                extractOptionalString(json, "residentName"));
    }

    private static Integer extractNumber(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(\\d+)").matcher(json);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    private Map<String, String> adminHeaders() {
        if (!hasAdminToken()) {
            throw new IllegalStateException("Vui lòng đăng nhập quản trị trước.");
        }
        return Map.of("Authorization", "Bearer " + adminToken);
    }

    public void logout() {
        adminToken = null;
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
        return sendJson("POST", path, headers, jsonBody, expectedStatus);
    }

    private String sendJson(String method, String path, Map<String, String> headers, String jsonBody,
            int expectedStatus) throws Exception {
        URI target = URI.create(baseUrl + "/").resolve(path);
        HttpRequest.Builder req = HttpRequest.newBuilder(target)
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
        headers.forEach(req::header);

        HttpResponse<String> response = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != expectedStatus) {
            throw error(path, response);
        }
        return response.body();
    }

    private static ApiError error(String path, HttpResponse<String> response) {
        String code = extractOptionalString(response.body(), "code");
        return new ApiError(response.statusCode(), code != null ? code : "",
                "API " + path + " trả về HTTP " + response.statusCode() + ": " + response.body());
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
            throw error(path, response);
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