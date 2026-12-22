package vn.chungcu.desktop.ui;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import vn.chungcu.desktop.GateService;

import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * Đầu đọc tại một cổng, chỉ để đi ra vào. Bên trái là danh sách thẻ đã cấp (vì là giả lập nên chọn thẻ
 * thay cho việc cầm thẻ đưa vào), bên phải là màn hình đầu đọc: cắm thẻ, chọn Vào/Ra, nhập PIN, xem kết quả.
 * Xem thông tin và đổi PIN làm ở quầy quản lý.
 * Mỗi cổng một cửa sổ, mỗi cổng giữ một thẻ tại một thời điểm.
 */
final class GateView {
    private enum Action {
        IN("Vào"), OUT("Ra");

        final String text;

        Action(String text) {
            this.text = text;
        }
    }

    private final AppContext app;
    private final AppContext.Point point;
    private final ListView<String> cards = new ListView<>();
    private final Button insert = Ui.button("insert", "Cắm thẻ vào đầu đọc", this::insertSelected, "primary");
    private final Label status = Ui.label("", "muted");
    private final Label notice = Ui.label("", "ok");
    private final StackPane screen = new StackPane();
    private final PinPad pad = new PinPad();
    private final PauseTransition autoEject = new PauseTransition(Duration.seconds(6));

    /** Thẻ đang nằm trong đầu đọc này; null là đầu đọc trống. */
    private String held;
    private Action action;
    private boolean working;

    GateView(AppContext app, AppContext.Point point) {
        this.app = app;
        this.point = point;
        status.setId("gate-status");
        notice.setId("manual-open-notice");
        cards.setId("card-list");
        cards.setPlaceholder(Ui.label("Chưa có thẻ nào được cấp.\nCấp thẻ ở phần Quản lý thẻ.", "muted"));
        cards.setCellFactory(list -> new CardCell());
        cards.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> refreshInsert());
        cards.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                insertSelected();
            }
        });
        insert.setMaxWidth(Double.MAX_VALUE);
        pad.onComplete(this::submit);
        autoEject.setOnFinished(e -> eject(""));

        Runnable refresh = () -> Platform.runLater(this::refresh);
        app.slot.onChange(refresh);
        app.points.forEach(p -> p.slot.onChange(refresh));
        app.manualOpenListeners.add((p, direction) -> {
            if (p == point) {
                notice.setText("Ban quản lý vừa mở cổng " + ("IN".equals(direction) ? "cho vào." : "cho ra."));
            }
        });
        refresh();
        idle("");
    }

    Scene scene() {
        Label title = Ui.label(point.name, "title");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox top = new HBox(12, title, gap, status);
        top.setAlignment(Pos.CENTER_LEFT);
        top.getStyleClass().add("reader-bar");

        VBox side = new VBox(10,
                Ui.label("Thẻ đã cấp", "section"),
                Ui.label("Giả lập: chọn thẻ rồi cắm vào đầu đọc.", "muted"),
                cards,
                insert);
        VBox.setVgrow(cards, Priority.ALWAYS);
        side.getStyleClass().add("sidebar");
        side.setPrefWidth(260);

        VBox terminal = new VBox(8, screen, notice);
        VBox.setVgrow(screen, Priority.ALWAYS);
        terminal.getStyleClass().add("terminal");
        terminal.setAlignment(Pos.CENTER);

        BorderPane root = new BorderPane(terminal);
        root.setTop(top);
        root.setLeft(side);

        Scene scene = Ui.scene(root, 820, 640);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (working) {
                return;
            }
            if (event.getCode() == KeyCode.ESCAPE && held != null) {
                eject("");
                event.consume();
            } else if (action != null && pad.handle(event)) {
                event.consume();
            }
        });
        return scene;
    }

    /** Đóng cửa sổ thì rút thẻ đang cắm, để thẻ dùng được ở nơi khác. */
    void closed() {
        eject("");
    }

    // ------------------------------------------------------------------ Danh sách thẻ

    private void refresh() {
        String selected = cards.getSelectionModel().getSelectedItem();
        cards.getItems().setAll(app.slot.simCards().stream()
                .filter(id -> !id.equals(app.slot.pendingSim()))
                .toList());
        if (selected != null && cards.getItems().contains(selected)) {
            cards.getSelectionModel().select(selected);
        }
        cards.refresh();
        status.setText(point.slot.present() ? "Đang có thẻ" : "Đầu đọc trống");
        if (held != null && !held.equals(point.slot.label()) && !working) {
            held = null;
            idle("Thẻ đã được rút ra.");
        }
        refreshInsert();
    }

    private void refreshInsert() {
        insert.setDisable(held != null || working || cards.getSelectionModel().getSelectedItem() == null);
    }

    /** Nơi thẻ đang nằm, hoặc null nếu thẻ đang ở ngoài. */
    private String whereIs(String cardId) {
        if (cardId.equals(app.slot.label())) {
            return "Quầy quản lý";
        }
        for (AppContext.Point p : app.points) {
            if (cardId.equals(p.slot.label())) {
                return p.name;
            }
        }
        return null;
    }

    private final class CardCell extends ListCell<String> {
        @Override
        protected void updateItem(String cardId, boolean empty) {
            super.updateItem(cardId, empty);
            if (empty || cardId == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            String where = whereIs(cardId);
            Label name = Ui.label(app.cardName(cardId), "section");
            Label detail = Ui.label(cardId, "muted");
            VBox box = new VBox(2, name, detail);
            if (where != null) {
                box.getChildren().add(Ui.label("Đang ở " + where, "badge-ok"));
            }
            for (javafx.scene.Node n : box.getChildren()) {
                ((Label) n).setWrapText(false);
            }
            // Không cho ô rộng hơn danh sách, để không hiện thanh cuộn ngang.
            setPrefWidth(0);
            setGraphic(box);
            setText(null);
        }
    }

    // ------------------------------------------------------------------ Màn hình đầu đọc

    private void insertSelected() {
        String cardId = cards.getSelectionModel().getSelectedItem();
        if (cardId == null || held != null || working) {
            return;
        }
        String where = whereIs(cardId);
        if (where != null && !where.equals(point.name)) {
            idle(app.cardName(cardId) + " đang ở " + where + ". Rút thẻ ở đó trước.");
            return;
        }
        run(() -> {
            point.slot.insertSim(cardId, app.adminPublicKeyOrNull());
            // Thẻ đã khóa PIN: thực thi luôn yêu cầu mở khóa đang chờ của ban quản lý (nếu có).
            if (point.slot.card().getInfo().triesRemaining() > 0) {
                return null;
            }
            return point.service.unblockIfPending();
        }, unblocked -> {
            held = cardId;
            if (unblocked == null) {
                menu();
            } else if (unblocked) {
                result(new GateService.Outcome(GateService.Kind.GRANTED, "Đã mở khóa PIN",
                        "Ban quản lý đã mở khóa. Hãy dùng lại PIN của bạn."));
            } else {
                result(new GateService.Outcome(GateService.Kind.DENIED, "Thẻ bị khóa PIN",
                        "Nhập sai PIN quá 3 lần. Hãy liên hệ ban quản lý."));
            }
        });
    }

    private void idle(String message) {
        autoEject.stop();
        action = null;
        pad.clear();
        Label icon = Ui.label("▭", "reader-icon");
        Label note = Ui.label(message, "muted");
        note.setId("notice");
        show(column(icon, Ui.label("Mời cắm thẻ", "title"),
                Ui.label("Chọn thẻ ở danh sách bên trái rồi bấm Cắm thẻ.", "muted"), note));
        refreshInsert();
    }

    /** Thẻ đã cắm: chọn đi vào hay đi ra. */
    private void menu() {
        autoEject.stop();
        action = null;
        HBox choices = new HBox(12, big("act-in", Action.IN, "primary"), big("act-out", Action.OUT, "primary"));
        choices.setAlignment(Pos.CENTER);
        show(column(Ui.label(app.cardName(held), "muted"), Ui.label("Bạn đi vào hay đi ra?", "title"), choices,
                Ui.button("remove", "Rút thẻ", () -> eject(""), "link")));
        refreshInsert();
    }

    private Button big(String id, Action value, String... styles) {
        Button button = Ui.button(id, value.text, () -> choose(value), styles);
        button.getStyleClass().add("big-action");
        return button;
    }

    private void choose(Action value) {
        action = value;
        askPin("Nhập mã PIN");
    }

    private void askPin(String title) {
        pad.clear();
        show(column(Ui.label(app.cardName(held) + " · " + action.text, "muted"), Ui.label(title, "title"), pad,
                new HBox(8, Ui.button("back", "Quay lại", this::menu, "link"),
                        Ui.button("remove", "Rút thẻ", () -> eject(""), "link"))));
    }

    private void submit(String pin) {
        if (held == null || action == null || working) {
            return;
        }
        switch (action) {
            case IN -> finish(() -> point.service.swipe(pin, "IN"));
            case OUT -> finish(() -> point.service.swipe(pin, "OUT"));
        }
    }

    private void finish(Callable<GateService.Outcome> task) {
        run(task, this::result);
    }

    private <T> void run(Callable<T> task, Consumer<T> done) {
        working = true;
        refreshInsert();
        show(column(new ProgressIndicator(), Ui.label("Đang xử lý…", "title")));
        Ui.run(task, value -> {
            working = false;
            done.accept(value);
            refreshInsert();
        }, failure -> {
            working = false;
            result(new GateService.Outcome(GateService.Kind.PROBLEM, "Không thực hiện được", Ui.message(failure)));
            refreshInsert();
        });
    }

    private void result(GateService.Outcome outcome) {
        String icon = switch (outcome.kind()) {
            case GRANTED -> "✓";
            case DENIED -> "✕";
            case PROBLEM -> "!";
        };
        Label title = Ui.label(outcome.title(), "result-title");
        title.setId("result-title");
        Label detail = Ui.label(outcome.detail(), "result-detail");
        detail.setId("result-detail");
        HBox buttons = new HBox(10,
                Ui.button("again", "Quẹt lại", () -> {
                    if (held != null) {
                        menu();
                    } else {
                        idle("");
                    }
                }),
                Ui.button("done", "Rút thẻ", () -> eject("")));
        buttons.setAlignment(Pos.CENTER);
        VBox panel = column(Ui.label(icon, "result-icon"), title, detail, buttons,
                Ui.label("Tự rút thẻ sau vài giây.", "result-hint"));
        panel.getStyleClass().add("result");
        if (outcome.kind() == GateService.Kind.DENIED) {
            panel.getStyleClass().add("denied");
        } else if (outcome.kind() == GateService.Kind.PROBLEM) {
            panel.getStyleClass().add("problem");
        }
        show(panel);
        autoEject.playFromStart();
    }

    /** Rút thẻ: trả đầu đọc cho thẻ khác. */
    private void eject(String message) {
        String cardId = held;
        held = null;
        action = null;
        if (cardId != null) {
            Ui.run(() -> {
                if (cardId.equals(point.slot.label())) {
                    point.slot.remove();
                }
                return null;
            }, ignored -> {}, failure -> {});
        }
        idle(message);
    }

    private void show(Node node) {
        screen.getChildren().setAll(node);
    }

    private static VBox column(Node... children) {
        VBox box = new VBox(18, children);
        box.setAlignment(Pos.CENTER);
        box.setFillWidth(false);
        box.setStyle("-fx-padding: 24;");
        return box;
    }
}
