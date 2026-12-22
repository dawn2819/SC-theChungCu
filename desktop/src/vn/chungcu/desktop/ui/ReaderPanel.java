package vn.chungcu.desktop.ui;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.util.Duration;
import vn.chungcu.desktop.CardSlot;
import vn.chungcu.desktop.PcscCardTransport;

/**
 * Thanh đầu đọc duy nhất của quầy: đầu đọc PC/SC tự nhận thẻ, hoặc thẻ giả lập cắm/rút bằng nút.
 */
final class ReaderPanel extends HBox {
    private static final String SIM = "Thẻ giả lập";

    private final AppContext app;
    private final CardSlot slot;
    private final ComboBox<String> source = new ComboBox<>();
    private final ComboBox<String> cards = new ComboBox<>();
    private final Label status = Ui.label("", "muted");

    ReaderPanel(AppContext app) {
        super(8);
        this.app = app;
        this.slot = app.slot;
        getStyleClass().add("reader-bar");
        setAlignment(Pos.CENTER_LEFT);
        source.setId("reader-source");
        cards.setId("reader-cards");
        cards.setPromptText("Chọn thẻ");
        cards.setPrefWidth(190);
        status.setId("reader-status");
        status.setWrapText(false);

        HBox simControls = new HBox(8, cards,
                Ui.button("sim-insert", "Cắm thẻ", () -> {
                    if (cards.getValue() != null) {
                        insert(cards.getValue());
                    }
                }, "primary"),
                Ui.button("sim-remove", "Rút thẻ", () -> Ui.run(() -> {
                    app.slot.remove();
                    return null;
                }, ignored -> {}, this::fail)));
        getChildren().addAll(Ui.label("Đầu đọc quầy", "section"), source, simControls, status);

        source.setOnShowing(event -> listSources());
        source.setOnAction(event -> {
            boolean sim = SIM.equals(source.getValue());
            simControls.setVisible(sim);
            simControls.setManaged(sim);
        });
        listSources();
        source.setValue(source.getItems().size() > 1 ? source.getItems().get(1) : SIM);
        source.getOnAction().handle(null);

        slot.onChange(() -> Platform.runLater(this::refresh));
        refresh();

        Timeline poll = new Timeline(new KeyFrame(Duration.seconds(1), event -> {
            String reader = source.getValue();
            if (reader != null && !SIM.equals(reader)) {
                Ui.run(() -> {
                    slot.pollReader(reader);
                    return null;
                }, ignored -> {}, this::fail);
            }
        }));
        poll.setCycleCount(Timeline.INDEFINITE);
        poll.play();
    }

    private void listSources() {
        String current = source.getValue();
        source.getItems().setAll(SIM);
        source.getItems().addAll(PcscCardTransport.listReaders());
        if (current != null && source.getItems().contains(current)) {
            source.setValue(current);
        }
    }

    private void insert(String cardId) {
        Ui.run(() -> {
            slot.insertSim(cardId, app.adminPublicKeyOrNull());
            return null;
        }, ignored -> {}, this::fail);
    }

    private void refresh() {
        // Giữ thẻ đang chọn qua lúc rút, để "Cắm" cắm lại đúng thẻ đó.
        String selected = slot.present() ? slot.label() : cards.getValue();
        cards.getItems().setAll(slot.simCards());
        if (cards.getItems().contains(selected)) {
            cards.setValue(selected);
        } else if (!cards.getItems().isEmpty()) {
            cards.setValue(cards.getItems().get(cards.getItems().size() - 1));
        }
        status.setText(slot.present() ? "Đang cắm: " + slot.label() : "Chưa có thẻ");
    }

    private void fail(Throwable error) {
        status.setText(Ui.message(error));
    }
}
