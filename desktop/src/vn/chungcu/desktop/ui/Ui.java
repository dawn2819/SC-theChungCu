package vn.chungcu.desktop.ui;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class Ui {
    /** Một luồng duy nhất cho thẻ và mạng: giao diện không treo, APDU không chen nhau. */
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "card-io");
        thread.setDaemon(true);
        return thread;
    });

    private Ui() {}

    static <T> void run(Callable<T> task, Consumer<T> done, Consumer<Throwable> failed) {
        IO.execute(() -> {
            try {
                T value = task.call();
                Platform.runLater(() -> done.accept(value));
            } catch (Throwable error) {
                Platform.runLater(() -> failed.accept(error));
            }
        });
    }

    static Scene scene(javafx.scene.Parent root, double width, double height) {
        Scene scene = new Scene(root, width, height);
        scene.getStylesheets().add(Ui.class.getResource("app.css").toExternalForm());
        return scene;
    }

    static Label label(String text, String... styles) {
        Label label = new Label(text);
        label.getStyleClass().addAll(styles);
        label.setWrapText(true);
        return label;
    }

    static Button button(String id, String text, Runnable action, String... styles) {
        Button button = new Button(text);
        button.setId(id);
        button.getStyleClass().addAll(styles);
        button.setOnAction(event -> action.run());
        return button;
    }

    static VBox field(String caption, Node input) {
        return new VBox(4, label(caption, "muted"), input);
    }

    /** Thông điệp ngắn cho người dùng từ một lỗi bất kỳ. */
    static String message(Throwable error) {
        if (vn.chungcu.desktop.BackendApiClient.isNetworkException(error)) {
            return "Không kết nối được máy chủ.";
        }
        if (error instanceof vn.chungcu.desktop.BackendApiClient.ApiError api) {
            switch (api.code()) {
                case "HEAD_APPROVAL_REQUIRED":
                    return "Chủ hộ chưa xác nhận hoặc lần xác nhận đã hết hạn.";
                case "NOT_HOUSEHOLD_HEAD":
                    return "Thẻ này không phải chủ hộ đang hoạt động.";
                case "NOT_SAME_HOUSEHOLD":
                    return "Chủ hộ chỉ khóa được thẻ thành viên cùng phòng.";
                default:
            }
            return switch (api.status()) {
                case 401 -> "Sai tài khoản hoặc phiên đăng nhập đã hết.";
                case 404 -> "Thẻ chưa được đăng ký trên hệ thống.";
                case 409 -> "Thẻ này đã được đăng ký.";
                default -> "Máy chủ từ chối yêu cầu (HTTP " + api.status() + ").";
            };
        }
        return error.getMessage() != null ? error.getMessage() : error.getClass().getSimpleName();
    }
}
