package vn.chungcu.desktop.ui;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.util.Duration;
import vn.chungcu.desktop.BackendApiClient;
import vn.chungcu.desktop.CardSlot;
import vn.chungcu.desktop.GateService;
import vn.chungcu.desktop.IssueService;
import vn.chungcu.desktop.OfflineSyncManager;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

/** Những thứ các cửa sổ dùng chung. Cấu hình lấy từ biến môi trường, mặc định là bộ demo. */
final class AppContext {
    /** Một điểm quét: danh tính thiết bị, đầu đọc riêng và hàng đợi ngoại tuyến riêng. */
    static final class Point {
        final String gateId;
        final String name;
        final CardSlot slot;
        final GateService service;
        private final String key;

        private Point(String gateId, String name, CardSlot slot, GateService service, String key) {
            this.gateId = gateId;
            this.name = name;
            this.slot = slot;
            this.service = service;
            this.key = key;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** Đầu đọc ở quầy quản lý. */
    final CardSlot slot = new CardSlot();
    final BackendApiClient api = new BackendApiClient();
    final List<Point> points;
    final IssueService issue;
    /** Báo khi một cổng vừa mở theo lệnh của ban quản lý: điểm quét và chiều IN/OUT. */
    final List<BiConsumer<Point, String>> manualOpenListeners = new CopyOnWriteArrayList<>();

    AppContext() {
        api.setBaseUrl(env("SC_API_URL", "http://localhost:8080/api/v1"));
        points = List.of(
                point("GATE-01", "Cổng chính", env("SC_GATE_KEY", "demo-gate-01-secret-key-32-bytes!")),
                point("GATE-02", "Cổng phụ", env("SC_GATE2_KEY", "demo-gate-02-secret-key-32-bytes!")));
        issue = new IssueService(slot, api, points.get(0).service);

        Timeline poll = new Timeline(new KeyFrame(Duration.seconds(2), event -> points.forEach(this::claim)));
        poll.setCycleCount(Timeline.INDEFINITE);
        poll.play();
    }

    private Point point(String gateId, String name, String key) {
        CardSlot reader = slot.another();
        OfflineSyncManager queue = new OfflineSyncManager(Path.of(
                System.getProperty("user.home"), ".sc-thechungcu", "offline-" + gateId + ".txt"));
        return new Point(gateId, name, reader, new GateService(reader, api, queue, key, System.out::println), key);
    }

    private void claim(Point point) {
        Ui.run(() -> api.claimManualOpen(point.key), direction -> {
            if (direction != null) {
                manualOpenListeners.forEach(listener -> listener.accept(point, direction));
            }
        }, error -> {
            // Mất mạng: lệnh chờ trên máy chủ sẽ tự hết hạn.
        });
    }

    private static final String[] COLORS = {"xanh", "vàng", "đỏ", "tím", "cam", "hồng", "nâu", "trắng"};
    private static final Path NAMES = Path.of(System.getProperty("user.home"), ".sc-thechungcu", "sim-names.txt");
    private final java.util.Map<String, String> names = loadNames();

    /**
     * Nhãn dễ nhớ của thẻ giả lập ("Thẻ xanh"). Cấp một lần rồi lưu ra đĩa, nên một thẻ giữ nguyên màu
     * qua các lần mở ứng dụng và giống nhau ở mọi cửa sổ.
     */
    synchronized String cardName(String cardId) {
        String name = names.get(cardId);
        if (name != null) {
            return name;
        }
        if (!slot.simCards().contains(cardId)) {
            return cardId;
        }
        for (int i = 0; name == null; i++) {
            String candidate = "Thẻ " + COLORS[i % COLORS.length] + (i < COLORS.length ? "" : " " + (i / COLORS.length + 1));
            if (!names.containsValue(candidate)) {
                name = candidate;
            }
        }
        names.put(cardId, name);
        saveNames();
        return name;
    }

    private static java.util.Map<String, String> loadNames() {
        java.util.Map<String, String> map = new java.util.LinkedHashMap<>();
        try {
            for (String line : java.nio.file.Files.readAllLines(NAMES)) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    map.put(line.substring(0, eq), line.substring(eq + 1));
                }
            }
        } catch (Exception ignored) {
            // Chưa có tệp: cấp nhãn từ đầu.
        }
        return map;
    }

    private void saveNames() {
        try {
            java.util.List<String> saved = slot.simCards();
            names.keySet().retainAll(saved);   // thẻ đã gỡ thì trả lại màu
            java.nio.file.Files.createDirectories(NAMES.getParent());
            java.nio.file.Files.write(NAMES, names.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList());
        } catch (Exception ex) {
            System.err.println("Không lưu được nhãn thẻ: " + ex.getMessage());
        }
    }

    /** Khóa công khai quản trị cho thẻ giả lập mới; chỉ lấy được sau khi đăng nhập quản trị. */
    String adminPublicKeyOrNull() {
        try {
            return api.getManagementPublicKeyPem();
        } catch (Exception ex) {
            return null;
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
