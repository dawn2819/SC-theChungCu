package vn.chungcu.desktop.ui;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Điểm vào duy nhất. Các cửa sổ chạy trong cùng tiến trình để dùng chung bộ thẻ giả lập.
 * Tham số {@code gate} (cổng chính), {@code gate2} (cổng phụ) hoặc {@code desk} (quản lý) mở thẳng phần đó.
 */
public class DesktopApp extends Application {
    private final AppContext app = new AppContext();
    private final Map<AppContext.Point, Stage> gates = new HashMap<>();
    private Stage desk;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        List<String> args = getParameters().getRaw();
        if (args.contains("gate") || args.contains("gate2") || args.contains("desk")) {
            Platform.setImplicitExit(true);
            if (args.contains("gate")) {
                openGate(app.points.get(0));
            }
            if (args.contains("gate2")) {
                openGate(app.points.get(1));
            }
            if (args.contains("desk")) {
                openDesk();
            }
            return;
        }
        HBox choices = new HBox(16);
        for (AppContext.Point point : app.points) {
            choices.getChildren().add(choice("open-" + point.gateId,
                    point.name + "\nĐầu đọc ra/vào", () -> openGate(point)));
        }
        choices.getChildren().add(choice("open-desk", "Quản lý thẻ\nBan quản lý", this::openDesk));
        VBox box = new VBox(20,
                Ui.label("Thẻ ra vào chung cư", "title"),
                Ui.label("Mở đầu đọc ở từng cổng để cư dân quẹt thẻ, hoặc quầy quản lý để cấp và quản lý thẻ.",
                        "muted"),
                choices);
        box.setStyle("-fx-padding: 32;");
        box.setAlignment(Pos.CENTER_LEFT);
        stage.setTitle("Thẻ ra vào chung cư");
        stage.setScene(Ui.scene(box, 760, 260));
        stage.setOnCloseRequest(e -> Platform.exit());
        stage.show();
    }

    private static Button choice(String id, String text, Runnable action) {
        Button button = Ui.button(id, text, action);
        button.setStyle("-fx-font-size: 16px; -fx-min-width: 210; -fx-min-height: 100;");
        return button;
    }

    private void openGate(AppContext.Point point) {
        Stage stage = gates.computeIfAbsent(point, p -> {
            GateView view = new GateView(app, p);
            Stage s = new Stage();
            s.setTitle("Đầu đọc — " + p.name);
            s.setScene(view.scene());
            s.setMinWidth(720);
            s.setMinHeight(560);
            s.setOnHidden(e -> view.closed());
            return s;
        });
        stage.show();
        stage.toFront();
    }

    private void openDesk() {
        if (desk == null) {
            desk = new Stage();
            desk.setTitle("Quản lý thẻ");
            desk.setScene(new DeskView(app).scene());
            desk.setMinWidth(900);
            desk.setMinHeight(600);
        }
        desk.show();
        desk.toFront();
    }
}
