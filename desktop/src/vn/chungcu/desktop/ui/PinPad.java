package vn.chungcu.desktop.ui;

import javafx.geometry.Pos;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;

import java.util.function.Consumer;

/** Sáu chấm và bàn phím số; đủ sáu số thì tự gửi. Nhận cả bàn phím máy tính. */
final class PinPad extends VBox {
    private static final int LENGTH = 6;

    private final StringBuilder digits = new StringBuilder();
    private final Circle[] dots = new Circle[LENGTH];
    private Consumer<String> complete = pin -> {};

    PinPad() {
        super(24);
        setAlignment(Pos.CENTER);

        HBox row = new HBox(16);
        row.setAlignment(Pos.CENTER);
        for (int i = 0; i < LENGTH; i++) {
            dots[i] = new Circle(9);
            dots[i].getStyleClass().add("pin-dot");
            row.getChildren().add(dots[i]);
        }

        GridPane keys = new GridPane();
        keys.setHgap(10);
        keys.setVgap(10);
        keys.setAlignment(Pos.CENTER);
        for (int n = 1; n <= 9; n++) {
            char digit = (char) ('0' + n);
            keys.add(key("key-" + n, String.valueOf(n), () -> type(digit)), (n - 1) % 3, (n - 1) / 3);
        }
        keys.add(key("key-0", "0", () -> type('0')), 1, 3);
        keys.add(key("key-back", "⌫", this::erase), 2, 3);

        getChildren().addAll(row, keys);
    }

    private static javafx.scene.control.Button key(String id, String text, Runnable action) {
        javafx.scene.control.Button button = Ui.button(id, text, action, "key");
        button.setFocusTraversable(false);
        return button;
    }

    void onComplete(Consumer<String> handler) {
        complete = handler;
    }

    boolean handle(KeyEvent event) {
        if (event.getCode() == KeyCode.BACK_SPACE) {
            erase();
            return true;
        }
        String text = event.getText();
        if (text.length() == 1 && text.charAt(0) >= '0' && text.charAt(0) <= '9') {
            type(text.charAt(0));
            return true;
        }
        return false;
    }

    void clear() {
        digits.setLength(0);
        paint();
    }

    private void type(char digit) {
        if (digits.length() >= LENGTH) {
            return;
        }
        digits.append(digit);
        paint();
        if (digits.length() == LENGTH) {
            String pin = digits.toString();
            clear();
            complete.accept(pin);
        }
    }

    private void erase() {
        if (digits.length() > 0) {
            digits.setLength(digits.length() - 1);
            paint();
        }
    }

    private void paint() {
        for (int i = 0; i < LENGTH; i++) {
            dots[i].getStyleClass().remove("filled");
            if (i < digits.length()) {
                dots[i].getStyleClass().add("filled");
            }
        }
    }
}
