package vn.chungcu.desktop;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

public class OfflineSyncManager {
    public record OfflineAccessEvent(
        String eventId,
        String cardId,
        String direction,
        String reasonCode,
        String occurredAt
    ) {}

    public record PendingVerifyItem(
        String eventId,
        String challengeId,
        String signatureB64
    ) {}

    public record SyncReport(
        int verifyRetriedSuccess,
        int offlineEventsSynced,
        int remainingTotal,
        List<String> logs
    ) {}

    private final Path storagePath;
    private final List<OfflineAccessEvent> offlineEvents = new ArrayList<>();
    private final List<PendingVerifyItem> pendingVerifies = new ArrayList<>();

    public OfflineSyncManager() {
        this(Paths.get(System.getProperty("user.home"), ".sc-thechungcu", "gate-offline-queue.txt"));
    }

    public OfflineSyncManager(Path storagePath) {
        this.storagePath = storagePath;
        loadFromDisk();
    }

    public synchronized void enqueueOfflineEvent(String eventId, String cardId, String direction, String reasonCode) {
        boolean exists = offlineEvents.stream().anyMatch(e -> e.eventId().equals(eventId));
        if (!exists) {
            offlineEvents.add(new OfflineAccessEvent(
                    eventId,
                    cardId != null && !cardId.isBlank() ? cardId : "UNKNOWN",
                    direction,
                    reasonCode,
                    Instant.now().toString()
            ));
            saveToDisk();
        }
    }

    public synchronized void enqueuePendingVerify(String eventId, String challengeId, byte[] derSignature) {
        boolean exists = pendingVerifies.stream().anyMatch(v -> v.eventId().equals(eventId));
        if (!exists) {
            String sigB64 = Base64.getEncoder().encodeToString(derSignature);
            pendingVerifies.add(new PendingVerifyItem(eventId, challengeId, sigB64));
            saveToDisk();
        }
    }

    public synchronized int getPendingCount() {
        return offlineEvents.size() + pendingVerifies.size();
    }

    /**
     * Đồng bộ toàn bộ hàng đợi khi có mạng trở lại:
     * 1. Gửi lại các gói /access/verify từng bị mất phản hồi (giữ nguyên eventId, challengeId, signature).
     * 2. Đẩy từng sự kiện lỗi cục bộ lên POST /api/v1/access/events/sync.
     */
    public synchronized SyncReport flushAll(BackendApiClient apiClient, String gateKey) {
        List<String> logs = new ArrayList<>();
        int verifySuccess = 0;
        int offlineSynced = 0;

        // 1. Retry các gói /verify bị treo/mất phản hồi trước đó
        List<PendingVerifyItem> stillPendingVerifies = new ArrayList<>();
        for (PendingVerifyItem item : pendingVerifies) {
            try {
                byte[] derSig = Base64.getDecoder().decode(item.signatureB64());
                BackendApiClient.VerifyResult vr = apiClient.verifyAccess(
                        gateKey, item.eventId(), item.challengeId(), derSig);
                verifySuccess++;
                logs.add("[SYNC-VERIFY] Nhận biên nhận eventId=" + item.eventId()
                        + " -> result=" + vr.result() + ", duplicate=" + vr.duplicate());
            } catch (Exception ex) {
                if (BackendApiClient.isNetworkException(ex)) {
                    stillPendingVerifies.add(item);
                    logs.add("[SYNC-VERIFY] Vẫn mất mạng khi gửi lại eventId=" + item.eventId());
                } else {
                    // Lỗi nghiệp vụ HTTP (VD: challenge hết hạn 400/409) -> chuyển thành sự kiện offline để không mất vết
                    logs.add("[SYNC-VERIFY] Lỗi nghiệp vụ cho eventId=" + item.eventId() + ": " + ex.getMessage());
                }
            }
        }
        pendingVerifies.clear();
        pendingVerifies.addAll(stillPendingVerifies);

        // 2. Đồng bộ từng sự kiện từ chối/mất mạng lên /access/events/sync (endpoint nhận một sự kiện mỗi lần)
        List<OfflineAccessEvent> stillPendingEvents = new ArrayList<>();
        boolean offline = false;
        for (OfflineAccessEvent ev : offlineEvents) {
            if (offline) {
                stillPendingEvents.add(ev);
                continue;
            }
            try {
                apiClient.syncOfflineEvent(gateKey, ev);
                offlineSynced++;
                logs.add("[SYNC-OFFLINE] Đã ghi " + ev.reasonCode() + " ("
                        + (ev.direction() == null ? "tại trạm" : ev.direction()) + ") eventId=" + ev.eventId());
            } catch (Exception ex) {
                if (BackendApiClient.isNetworkException(ex)) {
                    // Mất mạng: giữ lại sự kiện này và các sự kiện sau để gửi bù lần tới
                    offline = true;
                    stillPendingEvents.add(ev);
                    logs.add("[SYNC-OFFLINE] Vẫn mất mạng, giữ " + ev.reasonCode() + " eventId=" + ev.eventId());
                } else {
                    // Backend từ chối hẳn (400/409): gửi lại cũng không đổi kết quả, bỏ khỏi hàng đợi
                    logs.add("[SYNC-OFFLINE] Backend từ chối eventId=" + ev.eventId() + ": " + ex.getMessage());
                }
            }
        }
        offlineEvents.clear();
        offlineEvents.addAll(stillPendingEvents);

        saveToDisk();
        return new SyncReport(verifySuccess, offlineSynced, getPendingCount(), logs);
    }

    private void saveToDisk() {
        try {
            if (storagePath.getParent() != null) {
                Files.createDirectories(storagePath.getParent());
            }
            List<String> lines = new ArrayList<>();
            for (PendingVerifyItem v : pendingVerifies) {
                lines.add(String.join("\t", "VERIFY", v.eventId(), v.challengeId(), v.signatureB64()));
            }
            for (OfflineAccessEvent e : offlineEvents) {
                // Chiều rỗng: lần nhập PIN tại trạm, không thuộc lượt ra/vào.
                String direction = e.direction() == null ? "" : e.direction();
                lines.add(String.join("\t", "OFFLINE", e.eventId(), e.cardId(), direction, e.reasonCode(), e.occurredAt()));
            }
            Files.write(storagePath, lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private void loadFromDisk() {
        if (!Files.exists(storagePath)) return;
        try {
            List<String> lines = Files.readAllLines(storagePath, StandardCharsets.UTF_8);
            for (String line : lines) {
                if (line.isBlank()) continue;
                String[] parts = line.split("\t", -1);
                if ("VERIFY".equals(parts[0]) && parts.length >= 4) {
                    pendingVerifies.add(new PendingVerifyItem(parts[1], parts[2], parts[3]));
                } else if ("OFFLINE".equals(parts[0]) && parts.length >= 6) {
                    String direction = parts[3].isEmpty() ? null : parts[3];
                    offlineEvents.add(new OfflineAccessEvent(parts[1], parts[2], direction, parts[4], parts[5]));
                }
            }
        } catch (IOException ignored) {
        }
    }
}