package vn.chungcu.desktop.ui;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import vn.chungcu.desktop.BackendApiClient;
import vn.chungcu.desktop.BackendApiClient.IssuedCard;
import vn.chungcu.desktop.CardSlot;
import vn.chungcu.desktop.IssueService;
import vn.chungcu.desktop.SmartCardService;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * Quầy quản lý thẻ. Đầu đọc của quầy ở trên cùng; menu bên trái gồm thẻ đang cắm, danh sách cư dân
 * và cấp thẻ mới. Cắm thẻ thì tự chuyển sang trang của thẻ đó.
 */
final class DeskView {
    private static final String[] STEPS = {"1. Cư dân", "2. Mã PIN", "3. Chủ hộ duyệt", "4. Xác nhận"};
    private static final String PAGE_CARD = "menu-card";
    private static final String PAGE_LIST = "menu-list";
    private static final String PAGE_NEW = "menu-new";

    private final AppContext app;
    private final BorderPane root = new BorderPane();
    private final Label message = Ui.label("", "error");
    private final Map<String, Button> menu = new LinkedHashMap<>();
    private final Label readerHint = Ui.label("", "muted");
    private VBox sidebar;
    private String current = PAGE_LIST;
    /** Tăng mỗi lần đổi trang, để kết quả về muộn không đè trang mới. */
    private int generation;

    // Lượt cấp thẻ đang làm, giữ nguyên khi chủ hộ cắm thẻ để duyệt.
    private final TextField floor = field("f-floor");
    private final TextField roomNo = field("f-roomno");
    private final TextField name = field("f-name");
    private final TextField phone = field("f-phone");
    private final TextField plate = field("f-plate");
    private final PasswordField initialPin = secret("f-initial-pin");
    private final PasswordField newPin = secret("f-new-pin");
    private final PasswordField confirmPin = secret("f-confirm-pin");
    private int step = -1;
    private String newCardId;
    private IssueService.Household household;
    private BackendApiClient.Approval approval;

    DeskView(AppContext app) {
        this.app = app;
        message.setId("desk-message");
        readerHint.setId("reader-hint");
        app.slot.onChange(() -> Platform.runLater(this::cardChanged));
        login();
    }

    Scene scene() {
        return Ui.scene(root, 1040, 740);
    }

    // ------------------------------------------------------------------ Đăng nhập và khung

    private void login() {
        TextField user = field("f-user");
        PasswordField password = secret("f-password");
        message.setText("");
        Button submit = Ui.button("login", "Đăng nhập", () -> {}, "primary");
        submit.setDefaultButton(true);
        submit.setMaxWidth(Double.MAX_VALUE);
        submit.setOnAction(e -> {
            if (user.getText().isBlank() || password.getText().isEmpty()) {
                error("Nhập tài khoản và mật khẩu.");
                return;
            }
            String username = user.getText().trim();
            String secret = password.getText();
            busy(submit, () -> {
                app.api.loginAdmin(username, secret);
                return null;
            }, ignored -> {
                password.clear();
                shell();
                resetWizard();
                go(app.slot.present() ? PAGE_CARD : PAGE_LIST);
            });
        });

        VBox card = new VBox(14,
                Ui.label("Quản lý thẻ", "title"),
                Ui.label("Đăng nhập bằng tài khoản ban quản lý.", "muted"),
                Ui.field("Tài khoản", user),
                Ui.field("Mật khẩu", password),
                submit,
                message);
        card.getStyleClass().add("card");
        card.setMaxSize(360, Region.USE_PREF_SIZE);
        sidebar = null;
        root.setTop(null);
        root.setLeft(null);
        root.setCenter(new StackPane(card));
    }

    private void shell() {
        sidebar = new VBox(4, Ui.label("Ban quản lý", "section"), spacer(8));
        sidebar.getStyleClass().add("sidebar");
        menu.clear();
        addMenu(PAGE_CARD, "Thẻ trên đầu đọc");
        sidebar.getChildren().add(readerHint);
        addMenu(PAGE_LIST, "Danh sách cư dân");
        addMenu(PAGE_NEW, "Cấp thẻ mới");
        Region gap = new Region();
        VBox.setVgrow(gap, Priority.ALWAYS);
        sidebar.getChildren().addAll(gap, Ui.button("logout", "Đăng xuất", () -> {
            app.api.logout();
            resetWizard();
            login();
        }, "link"));
        sidebar.setPrefWidth(210);
        sidebar.setMinWidth(210);
        root.setLeft(sidebar);
        root.setTop(new ReaderPanel(app));
        updateReaderHint();
    }

    private void addMenu(String id, String text) {
        Button item = Ui.button(id, text, () -> {
            if (step >= 0 && !PAGE_CARD.equals(id)) {
                resetWizard();
            }
            go(id);
        }, "menu-item");
        item.setMaxWidth(Double.MAX_VALUE);
        menu.put(id, item);
        sidebar.getChildren().add(item);
    }

    private void updateReaderHint() {
        readerHint.setText(app.slot.present() ? "   " + app.slot.label() : "   Chưa cắm thẻ");
    }

    private void cardChanged() {
        if (sidebar == null) {
            return;
        }
        updateReaderHint();
        // Bước chủ hộ duyệt cần đổi qua lại hai thẻ, nên giữ nguyên lượt cấp.
        if (step >= 2) {
            return;
        }
        resetWizard();
        go(app.slot.present() ? PAGE_CARD : PAGE_CARD.equals(current) ? PAGE_LIST : current);
    }

    private void go(String page) {
        current = page;
        message.setText("");
        switch (page) {
            case PAGE_CARD -> insertedCard();
            case PAGE_NEW -> newCardPage();
            default -> residentList();
        }
    }

    /** Dựng trang: tiêu đề, các khối nội dung và dòng thông báo. */
    private void page(String title, Node... blocks) {
        generation++;
        menu.forEach((id, item) -> {
            item.getStyleClass().remove("current");
            if (id.equals(current)) {
                item.getStyleClass().add("current");
            }
        });
        VBox column = new VBox(14, Ui.label(title, "title"));
        column.getChildren().addAll(blocks);
        column.getChildren().add(message);
        column.setMaxWidth(720);
        column.setStyle("-fx-padding: 24;");
        HBox center = new HBox(column);
        center.setAlignment(Pos.TOP_CENTER);
        HBox.setHgrow(column, Priority.ALWAYS);
        ScrollPane scroll = new ScrollPane(center);
        scroll.setFitToWidth(true);
        root.setCenter(scroll);
    }

    private static VBox block(String title, Node... content) {
        VBox box = new VBox(12);
        if (title != null) {
            box.getChildren().add(Ui.label(title, "section"));
        }
        box.getChildren().addAll(content);
        box.getStyleClass().add("card");
        return box;
    }

    // ------------------------------------------------------------------ Thẻ trên đầu đọc

    private void insertedCard() {
        if (!app.slot.present()) {
            page("Thẻ trên đầu đọc", block(null,
                    Ui.label("Chưa có thẻ trên đầu đọc của quầy.", "section"),
                    Ui.label("Chọn thẻ ở thanh đầu đọc phía trên rồi bấm Cắm thẻ, hoặc vào Cấp thẻ mới để tạo "
                            + "thẻ trắng.", "muted")));
            return;
        }
        page("Thẻ trên đầu đọc", block(null, Ui.label("Đang đọc thẻ…", "muted")));
        int mine = generation;
        Ui.run(() -> {
            String cardId = app.slot.card().getInfo().cardId();
            return new Object[] {cardId, app.api.findCard(cardId)};
        }, found -> {
            if (mine != generation) {
                return;
            }
            if (found[1] == null) {
                newCardId = (String) found[0];
                wizard(0);
            } else {
                board((IssuedCard) found[1], true);
            }
        }, failure -> {
            if (mine == generation) {
                page("Thẻ trên đầu đọc", block(null, Ui.label("Không đọc được thẻ.", "section")));
                error(Ui.message(failure));
            }
        });
    }

    // ------------------------------------------------------------------ Cấp thẻ mới

    private void newCardPage() {
        if (app.slot.present()) {
            current = PAGE_CARD;
            insertedCard();
            return;
        }
        String pending = app.slot.pendingSim();
        if (pending == null) {
            Button create = Ui.button("new-card", "Tạo thẻ trắng và cắm vào đầu đọc", () -> {}, "primary");
            create.setOnAction(e -> busy(create, () -> app.slot.createSim(app.adminPublicKeyOrNull()), ignored -> {}));
            page("Cấp thẻ mới", block(null,
                    Ui.label("Giả lập một thẻ trắng mới. Thẻ được cắm vào đầu đọc của quầy, sau đó điền thông "
                            + "tin cư dân để cấp.", "muted"), create));
        } else {
            Label warning = Ui.label("Thẻ " + pending + " đã tạo nhưng chưa cấp xong.", "section");
            warning.setId("sim-warning");
            Button resume = Ui.button("sim-resume", "Tiếp tục cấp thẻ này", () -> {}, "primary");
            resume.setOnAction(e -> busy(resume, () -> {
                app.slot.insertSim(pending, app.adminPublicKeyOrNull());
                return null;
            }, ignored -> {}));
            page("Cấp thẻ mới", block(null, warning, new HBox(8, resume, discardButton(pending))));
        }
    }

    private Button discardButton(String cardId) {
        Button discard = Ui.button("sim-discard", "Bỏ thẻ trắng này", () -> {});
        discard.setOnAction(e -> busy(discard, () -> {
            app.slot.discardSim(cardId);
            return null;
        }, ignored -> {
            resetWizard();
            go(PAGE_NEW);
        }));
        return discard;
    }

    private void resetWizard() {
        for (TextField input : new TextField[] {floor, roomNo, name, phone, plate, initialPin, newPin, confirmPin}) {
            input.clear();
        }
        step = -1;
        newCardId = null;
        household = null;
        approval = null;
    }

    private void wizard(int target) {
        message.setText("");
        step = target;
        HBox progress = new HBox(4);
        for (int i = 0; i < STEPS.length; i++) {
            // Phòng chưa có chủ hộ thì bỏ qua bước duyệt.
            if (i == 2 && household != null && !household.needsApproval()) {
                continue;
            }
            Label chip = Ui.label(STEPS[i], "step");
            chip.setWrapText(false);
            chip.setMinWidth(Region.USE_PREF_SIZE);
            if (i == step) {
                chip.getStyleClass().add("current");
            }
            progress.getChildren().add(chip);
        }

        Button next = Ui.button("next", step == 3 ? "Cấp thẻ" : step == 2 ? "Duyệt" : "Tiếp tục", () -> {}, "primary");
        next.setDefaultButton(true);
        next.setOnAction(e -> advance(next));
        HBox actions = new HBox(8);
        actions.setAlignment(Pos.CENTER_RIGHT);
        if (step > 0) {
            actions.getChildren().add(Ui.button("previous", "Quay lại",
                    () -> wizard(step == 3 && !household.needsApproval() ? 1 : step - 1)));
        }
        actions.getChildren().add(next);

        PasswordField headPin = secret("f-head-pin");
        Node body = switch (step) {
            case 0 -> {
                GridPane grid = grid();
                grid.add(Ui.field("Tầng (1–99)", floor), 0, 0);
                grid.add(Ui.field("Phòng số (1–99)", roomNo), 1, 0);
                grid.add(Ui.field("Họ và tên", name), 0, 1, 2, 1);
                grid.add(Ui.field("Số điện thoại", phone), 0, 2);
                grid.add(Ui.field("Biển số xe (nếu có)", plate), 1, 2);
                yield grid;
            }
            case 1 -> new VBox(12,
                    Ui.label(householdSummary(), "muted"),
                    Ui.field("PIN ban đầu của thẻ (thẻ giả lập: " + CardSlot.SIM_INITIAL_PIN + ")", initialPin),
                    Ui.field("PIN mới do cư dân tự đặt (6 số)", newPin),
                    Ui.field("Nhập lại PIN mới", confirmPin));
            case 2 -> new VBox(12,
                    Ui.label("Phòng " + household.room() + " đã có chủ hộ (" + household.head().cardId()
                            + "). Chủ hộ cần duyệt thêm thành viên.", "muted"),
                    Ui.label("Rút thẻ mới, cắm thẻ chủ hộ vào đầu đọc quầy, rồi để chủ hộ nhập PIN.", "muted"),
                    Ui.field("PIN của chủ hộ", headPin));
            default -> new VBox(8,
                    Ui.label(householdSummary(), "muted"),
                    Ui.label(name.getText().trim(), "section"),
                    Ui.label(phone.getText().trim() + (plate.getText().isBlank() ? "" : " · Xe " + plate.getText().trim())),
                    Ui.label(household != null && household.needsApproval()
                            ? "Rút thẻ chủ hộ, cắm lại thẻ mới " + newCardId + " rồi bấm Cấp thẻ."
                            : "Bấm Cấp thẻ để ghi thông tin vào thẻ và đăng ký với hệ thống.", "muted"));
        };
        next.setUserData(headPin);
        Node discard = newCardId != null && newCardId.equals(app.slot.pendingSim()) && step == 0
                ? discardButton(newCardId) : spacer(0);
        page("Cấp thẻ " + newCardId, progress, block(null, body, new HBox(8, discard, grow(), actions)));
    }

    private String householdSummary() {
        return "Phòng " + household.room() + " · Mã cư dân " + household.nextResidentCode()
                + (household.head() == null ? " · Chủ hộ" : " · Thành viên");
    }

    private void advance(Button next) {
        message.setText("");
        switch (step) {
            case 0 -> {
                if (!floor.getText().trim().matches("[1-9][0-9]?") || !roomNo.getText().trim().matches("0?[1-9]|[1-9][0-9]")) {
                    error("Tầng và phòng số là số từ 1 đến 99.");
                } else if (name.getText().isBlank() || phone.getText().isBlank()) {
                    error("Điền họ tên và số điện thoại.");
                } else {
                    int level = number(floor);
                    int room = number(roomNo);
                    busy(next, () -> app.issue.household(level, room), found -> {
                        household = found;
                        approval = null;
                        wizard(1);
                    });
                }
            }
            case 1 -> {
                if (!initialPin.getText().matches("\\d{6}") || !newPin.getText().matches("\\d{6}")) {
                    error("PIN phải gồm đúng 6 chữ số.");
                } else if (!newPin.getText().equals(confirmPin.getText())) {
                    error("Hai lần nhập PIN mới không khớp.");
                } else {
                    wizard(household.needsApproval() ? 2 : 3);
                }
            }
            case 2 -> {
                PasswordField headPin = (PasswordField) next.getUserData();
                String code = headPin.getText();
                headPin.clear();
                busy(next, () -> app.issue.approveByHead(household.head().cardId(), code, "ADD_MEMBER", null), signed -> {
                    approval = signed;
                    wizard(3);
                });
            }
            default -> {
                String cardId = newCardId;
                String from = initialPin.getText();
                String to = newPin.getText();
                int level = number(floor);
                int room = number(roomNo);
                IssueService.Resident resident =
                        new IssueService.Resident(name.getText(), phone.getText(), plate.getText());
                BackendApiClient.Approval signed = approval;
                busy(next, () -> app.issue.issue(cardId, from, to, level, room, resident, signed),
                        code -> issued(cardId, code));
            }
        }
    }

    private void issued(String cardId, String code) {
        resetWizard();
        current = PAGE_CARD;
        Ui.run(() -> app.api.findCard(cardId), card -> {
            board(card, true);
            info("Đã cấp thẻ " + cardId + " · mã cư dân " + code + ".");
        }, failure -> error(Ui.message(failure)));
    }

    // ------------------------------------------------------------------ Danh sách cư dân

    private void residentList() {
        TextField code = field("f-search");
        code.setPromptText("Mã thẻ");
        TextField level = field("f-filter-floor");
        level.setPromptText("Tầng");
        level.setPrefColumnCount(4);
        TextField room = field("f-filter-room");
        room.setPromptText("Phòng, ví dụ 1204");
        room.setPrefColumnCount(10);
        VBox rows = new VBox(6);
        Label count = Ui.label("", "muted");
        count.setId("card-count");

        Runnable load = () -> {
            String query = code.getText().trim() + "|" + level.getText().trim() + "|" + room.getText().trim();
            String[] parts = query.split("\\|", -1);
            Ui.run(() -> app.api.listCards(parts[0], parts[1], parts[2]), result -> {
                if (!query.equals(code.getText().trim() + "|" + level.getText().trim() + "|" + room.getText().trim())) {
                    return;   // kết quả của bộ lọc cũ về muộn
                }
                count.setText(result.total() > result.items().size()
                        ? "Hiện " + result.items().size() + " / " + result.total() + " thẻ, hãy lọc để thu hẹp."
                        : result.total() + " thẻ");
                rows.getChildren().setAll(result.items().stream().map(this::cardRow).toList());
                if (result.items().isEmpty()) {
                    rows.getChildren().add(Ui.label("Không có thẻ nào.", "muted"));
                }
            }, failure -> error(Ui.message(failure)));
        };
        for (TextField input : new TextField[] {code, level, room}) {
            input.textProperty().addListener((observable, previous, next) -> load.run());
        }
        load.run();

        HBox.setHgrow(code, Priority.ALWAYS);
        HBox filters = new HBox(8, level, room, code);
        page("Danh sách cư dân", filters, count, rows);
    }

    private Node cardRow(IssuedCard card) {
        Label who = Ui.label(card.residentName() == null || card.residentName().isBlank()
                ? "(chưa có tên)" : card.residentName(), "section");
        Label where = Ui.label(place(card) + " · " + card.cardId(), "muted");
        Label state = Ui.label(state(card), stateStyle(card));
        for (Label l : new Label[] {who, where, state}) {
            l.setWrapText(false);
        }
        HBox line = new HBox(12, new VBox(2, who, where), grow(), state);
        line.setAlignment(Pos.CENTER_LEFT);
        Button row = Ui.button("row-" + card.cardId(), "", () -> {
            message.setText("");
            board(card, false);
        }, "row");
        row.setGraphic(line);
        line.prefWidthProperty().bind(row.widthProperty().subtract(32));
        row.setMaxWidth(Double.MAX_VALUE);
        return row;
    }

    private static String place(IssuedCard card) {
        return card.room() == null ? "Chưa gắn phòng"
                : "Phòng " + card.room() + " · " + (card.householdHead() ? "Chủ hộ" : "Thành viên");
    }

    private static String state(IssuedCard card) {
        String s = switch (card.status()) {
            case "LOCKED" -> "Đã khóa";
            case "CANCELLED" -> "Đã hủy";
            default -> "Hoạt động";
        };
        return card.pinBlocked() && !"CANCELLED".equals(card.status()) ? s + " · Khóa PIN" : s;
    }

    private static String stateStyle(IssuedCard card) {
        return "ACTIVE".equals(card.status()) && !card.pinBlocked() ? "badge-ok" : "badge-bad";
    }

    // ------------------------------------------------------------------ Trang của một thẻ

    /** @param inserted thẻ đang nằm trên đầu đọc quầy; false khi mở từ danh sách. */
    private void board(IssuedCard card, boolean inserted) {
        if (!inserted) {
            current = PAGE_LIST;
        }
        Label badge = Ui.label(state(card), stateStyle(card));
        badge.setWrapText(false);
        Label owner = Ui.label(card.residentName() == null ? "" : card.residentName(), "section");
        HBox summary = new HBox(12, new VBox(2,
                owner,
                Ui.label(place(card) + (card.room() == null ? "" : " · Mã cư dân " + card.residentCode()), "muted")),
                grow(), badge);
        summary.setAlignment(Pos.CENTER_LEFT);

        VBox blocks = new VBox(14, block(null, summary));
        boolean cancelled = "CANCELLED".equals(card.status());
        if (inserted) {
            blocks.getChildren().add(profileBlock(card, owner));
            if (!cancelled) {
                blocks.getChildren().add(changePinBlock(card));
            }
        } else if (!cancelled) {
            blocks.getChildren().add(block("Thông tin trên thẻ",
                    Ui.label("Cắm thẻ này vào đầu đọc quầy để xem hoặc sửa thông tin (cần PIN của chủ thẻ).",
                            "muted")));
        }
        if (!cancelled) {
            blocks.getChildren().addAll(statusBlock(card, inserted), cancelBlock(card, inserted));
        }
        if (!inserted) {
            blocks.getChildren().add(Ui.button("back", "← Về danh sách", () -> go(PAGE_LIST), "link"));
        }
        page("Thẻ " + card.cardId(), blocks);
    }

    private void reload(IssuedCard card, boolean inserted, String done) {
        int mine = generation;
        Ui.run(() -> app.api.findCard(card.cardId()), updated -> {
            if (mine == generation) {
                board(updated, inserted);
                info(done);
            }
        }, failure -> error(Ui.message(failure)));
    }

    private void act(Button button, Callable<Void> task, IssuedCard card, boolean inserted, String done) {
        busy(button, task, ignored -> reload(card, inserted, done));
    }

    /** Xem và sửa hồ sơ mã hóa trên thẻ: chủ thẻ nhập PIN để thẻ giải mã. */
    private Node profileBlock(IssuedCard card, Label owner) {
        TextField fullName = field("f-view-name");
        TextField mobile = field("f-view-phone");
        TextField vehicle = field("f-view-plate");
        PasswordField pin = secret("f-card-pin");
        pin.setPromptText("PIN của chủ thẻ");
        pin.setPrefColumnCount(8);
        SmartCardService.ResidentProfile[] shown = new SmartCardService.ResidentProfile[1];
        Button read = Ui.button("reveal", "Đọc thẻ", () -> {}, "primary");
        Button save = Ui.button("save", "Lưu vào thẻ", () -> {}, "primary");
        GridPane grid = grid();
        grid.add(Ui.field("Họ và tên", fullName), 0, 0, 2, 1);
        grid.add(Ui.field("Số điện thoại", mobile), 0, 1);
        grid.add(Ui.field("Biển số xe", vehicle), 1, 1);
        HBox saveRow = new HBox(8, grow(), save);
        VBox details = new VBox(12, grid, saveRow);
        HBox unlock = new HBox(8, pin, read);
        unlock.setAlignment(Pos.CENTER_LEFT);
        Label hint = Ui.label("Thông tin được mã hóa trên thẻ bằng khóa sinh từ PIN. Nhập PIN để đọc.", "muted");
        VBox box = block("Thông tin trên thẻ", hint, unlock);

        PauseTransition timeout = new PauseTransition(Duration.seconds(60));
        Runnable hide = () -> {
            timeout.stop();
            shown[0] = null;
            pin.clear();
            box.getChildren().setAll(box.getChildren().get(0), hint, unlock);
        };
        timeout.setOnFinished(e -> hide.run());

        read.setDefaultButton(true);
        read.setOnAction(e -> {
            String code = pin.getText();
            busy(read, () -> app.issue.read(card.cardId(), code), profile -> {
                shown[0] = profile;
                fullName.setText(profile.hoten());
                mobile.setText(profile.sdt());
                vehicle.setText(profile.biensoxe());
                box.getChildren().setAll(box.getChildren().get(0),
                        new HBox(8, Ui.label("Đã mở bằng PIN, tự ẩn sau 60 giây.", "muted"), grow(),
                                Ui.button("mask", "Ẩn", hide, "link")),
                        details);
                timeout.playFromStart();
            });
        });
        save.setOnAction(e -> {
            String code = pin.getText();
            SmartCardService.ResidentProfile value = new SmartCardService.ResidentProfile(shown[0].maCD(),
                    shown[0].maphong(), fullName.getText(), mobile.getText(), vehicle.getText());
            busy(save, () -> {
                app.issue.update(card.cardId(), code, value);
                return null;
            }, ignored -> {
                timeout.playFromStart();
                owner.setText(value.hoten());
                info("Đã mã hóa và lưu thông tin mới vào thẻ.");
            });
        });
        return box;
    }

    /** Cư dân tự đổi PIN tại quầy: thẻ kiểm PIN cũ, đổi PIN và mã hóa lại hồ sơ trong một lần. */
    private Node changePinBlock(IssuedCard card) {
        PasswordField current = secret("f-old-pin");
        PasswordField fresh = secret("f-change-new-pin");
        PasswordField again = secret("f-change-confirm-pin");
        GridPane grid = new GridPane();
        grid.setHgap(12);
        ColumnConstraints third = new ColumnConstraints();
        third.setPercentWidth(100.0 / 3);
        grid.getColumnConstraints().setAll(third, third, third);
        grid.add(Ui.field("PIN hiện tại", current), 0, 0);
        grid.add(Ui.field("PIN mới (6 số)", fresh), 1, 0);
        grid.add(Ui.field("Nhập lại PIN mới", again), 2, 0);
        Button change = Ui.button("change-pin", "Đổi PIN", () -> {});
        change.setOnAction(e -> {
            if (!current.getText().matches("\\d{6}") || !fresh.getText().matches("\\d{6}")) {
                error("PIN phải gồm đúng 6 chữ số.");
                return;
            }
            if (!fresh.getText().equals(again.getText())) {
                error("Hai lần nhập PIN mới không khớp.");
                return;
            }
            String from = current.getText();
            String to = fresh.getText();
            for (PasswordField f : new PasswordField[] {current, fresh, again}) {
                f.clear();
            }
            busy(change, () -> {
                SmartCardService reader = app.slot.card();
                if (!card.cardId().equals(reader.getInfo().cardId())) {
                    throw new IllegalStateException("Thẻ trên đầu đọc không phải thẻ " + card.cardId() + ".");
                }
                try {
                    reader.changePin(from, to);
                } catch (SmartCardService.CardException ex) {
                    app.points.get(0).service.reportPinFailure(reader, ex);
                    throw ex;
                }
                return null;
            }, ignored -> info("Đã đổi PIN. Dùng PIN mới ở cổng từ lượt sau."));
        });
        HBox row = new HBox(8, grow(), change);
        return block("Đổi mã PIN", Ui.label("Chủ thẻ tự nhập, ban quản lý không cần biết PIN.", "muted"), grid, row);
    }

    private Node statusBlock(IssuedCard card, boolean inserted) {
        boolean locked = "LOCKED".equals(card.status());
        Button toggle = Ui.button("toggle-lock", locked ? "Mở khóa thẻ" : "Khóa thẻ", () -> {});
        toggle.setOnAction(e -> act(toggle, () -> {
            app.api.setCardStatus(card.cardId(), locked ? "ACTIVE" : "LOCKED");
            return null;
        }, card, inserted, locked ? "Đã mở khóa thẻ." : "Đã khóa thẻ."));
        Label text = Ui.label(locked ? "Thẻ đang bị khóa, không qua được cổng."
                : "Thẻ đang hoạt động. Khóa thẻ khi cư dân báo mất.", "muted");
        HBox row = new HBox(8, text, grow(), toggle);
        row.setAlignment(Pos.CENTER_LEFT);
        VBox box = block("Trạng thái", row);
        if (card.pinBlocked()) {
            AppContext.Point main = app.points.get(0);
            Button unblock = Ui.button("unblock-pin", "Mở khóa PIN", () -> {}, "primary");
            unblock.setOnAction(e -> act(unblock, () -> {
                app.api.requestPinUnblock(card.cardId(), main.gateId);
                if (inserted) {
                    // Thẻ đang ở quầy thì mở ngay; không thì mở khi thẻ được cắm ở cổng chính.
                    main.service.unblockIfPending(app.slot.card());
                }
                return null;
            }, card, inserted, inserted ? "Đã mở khóa PIN trên thẻ."
                    : "Đã tạo yêu cầu. PIN được mở khi thẻ cắm ở " + main.name + " hoặc ở quầy."));
            HBox pinRow = new HBox(8, Ui.label("Chủ thẻ nhập sai PIN 3 lần nên thẻ đã khóa PIN.", "error"),
                    grow(), unblock);
            pinRow.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().add(pinRow);
        }
        return box;
    }

    private Node cancelBlock(IssuedCard card, boolean inserted) {
        Button cancel = Ui.button("cancel-card", "Hủy thẻ", () -> {}, "danger");
        cancel.setOnAction(e -> {
            if (!"confirm".equals(cancel.getUserData())) {
                cancel.setUserData("confirm");
                cancel.setText("Bấm lần nữa để hủy hẳn");
                return;
            }
            act(cancel, () -> {
                app.api.cancelCard(card.cardId());
                return null;
            }, card, inserted, "Đã hủy thẻ.");
        });
        HBox row = new HBox(8, Ui.label("Hủy vĩnh viễn, không mở lại được. Lịch sử ra vào vẫn giữ.", "muted"),
                grow(), cancel);
        row.setAlignment(Pos.CENTER_LEFT);
        return block("Hủy thẻ", row);
    }

    // ------------------------------------------------------------------ Tiện ích

    private static Region grow() {
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        return gap;
    }

    private static Region spacer(double height) {
        Region gap = new Region();
        gap.setMinHeight(height);
        return gap;
    }

    private static TextField field(String id) {
        TextField input = new TextField();
        input.setId(id);
        return input;
    }

    private static PasswordField secret(String id) {
        PasswordField input = new PasswordField();
        input.setId(id);
        return input;
    }

    private static GridPane grid() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        ColumnConstraints half = new ColumnConstraints();
        half.setPercentWidth(50);
        grid.getColumnConstraints().setAll(half, half);
        return grid;
    }

    private static int number(TextField input) {
        return Integer.parseInt(input.getText().trim());
    }

    private <T> void busy(Button button, Callable<T> task, Consumer<T> done) {
        button.setDisable(true);
        info("Đang xử lý…");
        Ui.run(task, value -> {
            button.setDisable(false);
            message.setText("");
            done.accept(value);
        }, failure -> {
            button.setDisable(false);
            error(Ui.message(failure));
        });
    }

    private void error(String text) {
        message.getStyleClass().setAll("label", "error");
        message.setText(text);
    }

    private void info(String text) {
        message.getStyleClass().setAll("label", "ok");
        message.setText(text);
    }
}
