package vn.chungcu.desktop;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Nghiệp vụ tại cổng, không phụ thuộc giao diện. Cửa chỉ mở khi backend trả openDoor=true. */
public class GateService {
    public enum Kind { GRANTED, DENIED, PROBLEM }

    public record Outcome(Kind kind, String title, String detail) {}

    private final CardSlot slot;
    private final BackendApiClient api;
    private final OfflineSyncManager queue;
    private final Consumer<String> log;
    private final Set<String> openedEventIds = new HashSet<>();
    private volatile String gateKey;
    private String lastCardId = "UNKNOWN";

    public GateService(CardSlot slot, BackendApiClient api, OfflineSyncManager queue, String gateKey,
            Consumer<String> log) {
        this.slot = slot;
        this.api = api;
        this.queue = queue;
        this.gateKey = gateKey;
        this.log = log;
    }

    public String gateKey() {
        return gateKey;
    }

    public void setGateKey(String gateKey) {
        this.gateKey = gateKey;
    }

    public int pendingCount() {
        return queue.getPendingCount();
    }

    /** Một lượt quẹt: thử thách → thẻ ký sau khi đúng PIN → backend quyết định. */
    public Outcome swipe(String pin, String direction) {
        String eventId = UUID.randomUUID().toString();
        BackendApiClient.ChallengeResult challenge = null;
        byte[] signature = null;
        boolean verifySent = false;
        lastCardId = "UNKNOWN";
        try {
            SmartCardService card = slot.card();
            SmartCardService.CardInfo info = card.getInfo();
            lastCardId = info.cardId();
            log.accept("[APDU] GET_INFO -> cardId=" + info.cardId() + " | eventId=" + eventId);

            challenge = api.requestChallenge(gateKey, eventId, info.cardId(), direction);
            log.accept("[HTTP] POST /access/challenges -> challengeId=" + challenge.challengeId());

            signature = card.signAccess(pin, challenge.payload());
            log.accept("[APDU] VERIFY_PIN + SIGN_ACCESS -> chữ ký " + signature.length + " byte");

            verifySent = true;
            BackendApiClient.VerifyResult result =
                    api.verifyAccess(gateKey, eventId, challenge.challengeId(), signature);
            log.accept("[HTTP] POST /access/verify -> result=" + result.result() + ", reason=" + result.reasonCode()
                    + ", openDoor=" + result.openDoor() + ", duplicate=" + result.duplicate());
            flushQuietly();

            if (!eventId.equals(result.eventId())) {
                return new Outcome(Kind.PROBLEM, "Không mở được cửa", "Phản hồi không khớp lượt này. Hãy thử lại.");
            }
            if (result.openDoor() && !result.duplicate() && openedEventIds.add(eventId)) {
                return new Outcome(Kind.GRANTED, "IN".equals(direction) ? "Mời vào" : "Mời ra",
                        "Cửa đang mở");
            }
            if (result.openDoor() || result.duplicate()) {
                return new Outcome(Kind.PROBLEM, "Lượt này đã xử lý", "Cửa không mở lại. Hãy nhập PIN lần nữa.");
            }
            return denied(result.reasonCode());
        } catch (SmartCardService.CardException ex) {
            return cardFailure(ex, eventId, direction);
        } catch (BackendApiClient.ApiError ex) {
            log.accept("[LỖI] " + ex.getMessage());
            return ex.status() == 403 || ex.status() == 409
                    ? denied(ex.code())
                    : new Outcome(Kind.PROBLEM, "Máy chủ đang lỗi", "Hãy liên hệ ban quản lý.");
        } catch (Exception ex) {
            if (BackendApiClient.isNetworkException(ex)) {
                if (verifySent) {
                    queue.enqueuePendingVerify(eventId, challenge.challengeId(), signature);
                    log.accept("[PENDING-VERIFY] Mất phản hồi sau /verify, đã lưu để gửi lại " + eventId);
                } else {
                    queue.enqueueOfflineEvent(eventId, lastCardId, direction, "NETWORK_OFFLINE");
                    log.accept("[OFFLINE-LOG] Mất mạng, đã lưu NETWORK_OFFLINE " + eventId);
                }
                return new Outcome(Kind.PROBLEM, "Mất kết nối", "Cửa giữ đóng. Lượt này sẽ được gửi lại sau.");
            }
            log.accept("[LỖI] " + ex.getMessage());
            return new Outcome(Kind.PROBLEM, "Không xác thực được", "Cửa giữ đóng. Hãy thử lại.");
        }
    }

    private Outcome cardFailure(SmartCardService.CardException ex, String eventId, String direction) {
        String reason = ex.getErrorCode().name();
        log.accept("[THẺ] " + ex.getMessage());
        queue.enqueueOfflineEvent(eventId, lastCardId, direction, reason);
        flushQuietly();
        return switch (ex.getErrorCode()) {
            case PIN_INVALID -> new Outcome(Kind.DENIED, "Sai mã PIN",
                    "Còn " + ex.getTriesRemaining() + " lần thử.");
            case PIN_BLOCKED -> denied("PIN_BLOCKED");
            case CARD_REMOVED -> new Outcome(Kind.PROBLEM, "Thẻ đã rút ra", "Giữ thẻ trên đầu đọc rồi thử lại.");
            default -> new Outcome(Kind.PROBLEM, "Thẻ không dùng được", "Hãy mang thẻ tới quầy ban quản lý.");
        };
    }

    private static Outcome denied(String reasonCode) {
        String detail = switch (reasonCode == null ? "" : reasonCode) {
            case "CARD_LOCKED" -> "Thẻ đang bị khóa. Hãy liên hệ ban quản lý.";
            case "UNKNOWN_CARD" -> "Thẻ chưa đăng ký. Hãy mang thẻ tới quầy cấp thẻ.";
            case "PIN_BLOCKED" -> "Thẻ bị khóa PIN. Hãy liên hệ ban quản lý để mở khóa.";
            case "CHALLENGE_EXPIRED" -> "Quá thời gian. Hãy thử lại.";
            case "SIGNATURE_INVALID" -> "Thẻ không khớp với hệ thống. Hãy liên hệ ban quản lý.";
            default -> "Hãy liên hệ ban quản lý. (" + reasonCode + ")";
        };
        return new Outcome(Kind.DENIED, "Không được vào", detail);
    }

    public Outcome changePin(String oldPin, String newPin) {
        try {
            slot.card().changePin(oldPin, newPin);
            return new Outcome(Kind.GRANTED, "Đã đổi PIN", "Dùng PIN mới cho lượt quẹt sau.");
        } catch (SmartCardService.CardException ex) {
            reportPinFailure(slot.card(), ex);
            return switch (ex.getErrorCode()) {
                case PIN_INVALID -> new Outcome(Kind.DENIED, "PIN hiện tại không đúng",
                        "Còn " + ex.getTriesRemaining() + " lần thử.");
                case PIN_BLOCKED -> denied("PIN_BLOCKED");
                default -> new Outcome(Kind.PROBLEM, "Chưa đổi được PIN", ex.getMessage());
            };
        } catch (IllegalArgumentException ex) {
            return new Outcome(Kind.PROBLEM, "Chưa đổi được PIN", ex.getMessage());
        }
    }

    /**
     * Lần nhập sai PIN ngoài cổng (đọc/ghi hồ sơ, đổi PIN) cũng trừ lượt trên thẻ, nên phải lên nhật ký
     * và báo backend khi thẻ bị khóa PIN. Không có chiều ra/vào: gửi direction = null.
     */
    public void reportPinFailure(SmartCardService card, SmartCardService.CardException ex) {
        if (ex.getErrorCode() != SmartCardService.ErrorCode.PIN_INVALID
                && ex.getErrorCode() != SmartCardService.ErrorCode.PIN_BLOCKED) {
            return;
        }
        try {
            String cardId = card.getInfo().cardId();
            queue.enqueueOfflineEvent(UUID.randomUUID().toString(), cardId, null, ex.getErrorCode().name());
            flushQuietly();
        } catch (SmartCardService.CardException removed) {
            log.accept("[THẺ] Không ghi được lần sai PIN: " + removed.getMessage());
        }
    }

    /** Thực thi yêu cầu mở khóa PIN do ban quản lý tạo, nếu có. Trả về true khi thẻ đã được mở. */
    public boolean unblockIfPending() throws Exception {
        return unblockIfPending(slot.card());
    }

    /** Như trên cho một thẻ ở đầu đọc khác (quầy), vẫn dùng danh tính của cổng này. */
    public boolean unblockIfPending(SmartCardService card) throws Exception {
        String cardId = card.getInfo().cardId();
        BackendApiClient.PinUnblockTask task = api.fetchNextPinUnblockRequest(gateKey, cardId);
        if (task == null) {
            log.accept("[UNBLOCK] Không có yêu cầu mở khóa PIN cho " + cardId);
            return false;
        }
        byte[] receipt = card.unblockPin(unblockPayload(task));
        api.ackPinUnblockRequest(gateKey, task.requestId(), receipt);
        log.accept("[UNBLOCK] Đã mở khóa PIN, requestId=" + task.requestId());
        return true;
    }

    private static byte[] unblockPayload(BackendApiClient.PinUnblockTask task) {
        if (task.apduPayloadBase64() != null && !task.apduPayloadBase64().isBlank()) {
            return Base64.getDecoder().decode(task.apduPayloadBase64());
        }
        if (task.command() == null || task.signatureBase64() == null) {
            throw new IllegalStateException("Phản hồi thiếu dữ liệu để mở khóa PIN.");
        }
        byte[] command = task.command().getBytes(StandardCharsets.US_ASCII);
        if (command.length > 255) {
            throw new IllegalArgumentException("Lệnh mở khóa dài quá 255 byte.");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(command.length);
        out.writeBytes(command);
        out.writeBytes(Base64.getDecoder().decode(task.signatureBase64()));
        return out.toByteArray();
    }

    /** Gửi bù hàng đợi ngoại tuyến. */
    public void flushQuietly() {
        if (queue.getPendingCount() == 0) {
            return;
        }
        try {
            queue.flushAll(api, gateKey).logs().forEach(log);
        } catch (Exception ex) {
            log.accept("[SYNC] Chưa gửi được: " + ex.getMessage());
        }
    }
}
