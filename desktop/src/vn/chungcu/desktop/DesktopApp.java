package vn.chungcu.desktop;

import javax.swing.*;
import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public class DesktopApp {
    private static CardTransport transport;
    private static SmartCardService cardService;
    private static final BackendApiClient apiClient = new BackendApiClient();
    private static final Set<String> openedEventIds = new HashSet<>();
    private static final OfflineSyncManager syncManager = new OfflineSyncManager();
    private static String lastKnownCardId = "UNKNOWN";

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("SC-theChungCu Desktop — Trạm Cấp Phát & Cổng Kiểm Soát");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setSize(760, 720);
            frame.setLocationRelativeTo(null);
            frame.setLayout(new BorderLayout(10, 10));

            // ==================== THANH KẾT NỐI THẺ PHÍA TRÊN ====================
            JPanel topPanel = new JPanel(new BorderLayout(6, 6));
            topPanel.setBorder(BorderFactory.createTitledBorder("1. Kết nối Đầu đọc PC/SC thật hoặc Thẻ giả lập"));

            JComboBox<String> cboMode = new JComboBox<>(new String[]{
                "Đầu đọc thẻ vật lý (PC/SC)",
                "Thẻ giả lập (SimulatedCard)"
            });
            if (PcscCardTransport.listReaders().isEmpty()) {
                cboMode.setSelectedIndex(1);
            }

            JComboBox<String> cboReaders = new JComboBox<>();
            cboReaders.setPreferredSize(new Dimension(230, 26));
            JButton btnRefreshReaders = new JButton("Làm mới");

            JTextField txtSimCardId = new JTextField(randomSimCardId(), 14);
            JButton btnNewId = new JButton("Mã mới");

            JButton btnConnect = new JButton("Kết nối thẻ");
            JButton btnReadInfo = new JButton("Đọc GET_INFO");
            JButton btnReinsert = new JButton("Rút & cắm lại");
            btnReadInfo.setEnabled(false);
            btnReinsert.setEnabled(false);

            JPanel modeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            modeRow.add(new JLabel("Chế độ:"));
            modeRow.add(cboMode);
            modeRow.add(btnConnect);
            modeRow.add(btnReadInfo);
            modeRow.add(btnReinsert);

            JPanel pcscPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            pcscPanel.add(new JLabel("Đầu đọc PC/SC:"));
            pcscPanel.add(cboReaders);
            pcscPanel.add(btnRefreshReaders);

            JPanel simPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            simPanel.add(new JLabel("Sim Card ID:"));
            simPanel.add(txtSimCardId);
            simPanel.add(btnNewId);

            JPanel targetCardPanel = new JPanel(new CardLayout());
            targetCardPanel.add(pcscPanel, "PCSC");
            targetCardPanel.add(simPanel, "SIM");

            JLabel lblCardSummary = new JLabel("Trạng thái thẻ: Chưa kết nối");
            lblCardSummary.setFont(new Font("Segoe UI", Font.BOLD, 13));
            lblCardSummary.setBorder(BorderFactory.createEmptyBorder(2, 8, 4, 8));

            JPanel topCenter = new JPanel(new BorderLayout());
            topCenter.add(modeRow, BorderLayout.NORTH);
            topCenter.add(targetCardPanel, BorderLayout.CENTER);

            topPanel.add(topCenter, BorderLayout.CENTER);
            topPanel.add(lblCardSummary, BorderLayout.SOUTH);
            frame.add(topPanel, BorderLayout.NORTH);

            // ==================== TAB 1: QUẢN TRỊ & CẤP PHÁT THẺ ====================
            JPanel adminTab = new JPanel(new BorderLayout(8, 8));
            adminTab.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));

            JPanel loginPanel = new JPanel(new GridBagLayout());
            loginPanel.setBorder(BorderFactory.createTitledBorder("Kết nối Backend (Admin)"));
            GridBagConstraints lgbc = new GridBagConstraints();
            lgbc.insets = new Insets(4, 4, 4, 4);
            lgbc.fill = GridBagConstraints.HORIZONTAL;

            JTextField txtApiUrl = new JTextField("http://localhost:8080/api/v1");
            JTextField txtAdminUser = new JTextField("admin-demo");
            JPasswordField txtAdminPass = new JPasswordField("DemoAdmin@2026");
            JButton btnAdminLogin = new JButton("Đăng nhập Admin");
            JLabel lblAdminStatus = new JLabel("Chưa đăng nhập Backend");
            lblAdminStatus.setForeground(new Color(180, 60, 0));

            lgbc.gridx = 0; lgbc.gridy = 0; lgbc.weightx = 0.25;
            loginPanel.add(new JLabel("API Base URL:"), lgbc);
            lgbc.gridx = 1; lgbc.weightx = 0.75; lgbc.gridwidth = 2;
            loginPanel.add(txtApiUrl, lgbc);

            lgbc.gridwidth = 1;
            lgbc.gridx = 0; lgbc.gridy = 1; lgbc.weightx = 0.25;
            loginPanel.add(new JLabel("Tài khoản / Mật khẩu:"), lgbc);
            lgbc.gridx = 1; lgbc.weightx = 0.38;
            loginPanel.add(txtAdminUser, lgbc);
            lgbc.gridx = 2; lgbc.weightx = 0.37;
            loginPanel.add(txtAdminPass, lgbc);

            lgbc.gridx = 0; lgbc.gridy = 2;
            loginPanel.add(btnAdminLogin, lgbc);
            lgbc.gridx = 1; lgbc.gridwidth = 2;
            loginPanel.add(lblAdminStatus, lgbc);

            JPanel profilePanel = new JPanel(new GridBagLayout());
            profilePanel.setBorder(BorderFactory.createTitledBorder("Cá nhân hóa hồ sơ trên thẻ & Đăng ký lên hệ thống"));
            GridBagConstraints gbc = new GridBagConstraints();
            gbc.insets = new Insets(4, 4, 4, 4);
            gbc.fill = GridBagConstraints.HORIZONTAL;

            // Khởi tạo trống toàn bộ thông tin ban đầu
            JPasswordField txtProfilePin = new JPasswordField("");
            JTextField txtMaCD = new JTextField("");
            JTextField txtMaPhong = new JTextField("");
            JTextField txtHoTen = new JTextField("");
            JTextField txtSdt = new JTextField("");
            JTextField txtBienSo = new JTextField("");

            String[] labels = {"Mã PIN thẻ (6 số):", "Mã cư dân (maCD):", "Mã phòng (maphong):",
                               "Họ và tên (hoten):", "Số điện thoại (sdt):", "Biển số xe (tùy chọn):"};
            JComponent[] inputs = {txtProfilePin, txtMaCD, txtMaPhong, txtHoTen, txtSdt, txtBienSo};

            for (int i = 0; i < labels.length; i++) {
                gbc.gridx = 0; gbc.gridy = i; gbc.weightx = 0.32;
                profilePanel.add(new JLabel(labels[i]), gbc);
                gbc.gridx = 1; gbc.weightx = 0.68;
                profilePanel.add(inputs[i], gbc);
            }

            JPanel profileBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
            JButton btnWriteProfile = new JButton("Ghi hồ sơ xuống thẻ");
            JButton btnReadProfile = new JButton("Đọc hồ sơ từ thẻ");
            JButton btnRegisterCard = new JButton("Đăng ký thẻ lên Backend (POST /cards)");
            btnWriteProfile.setEnabled(false);
            btnReadProfile.setEnabled(false);
            btnRegisterCard.setEnabled(false);

            profileBtns.add(btnWriteProfile);
            profileBtns.add(btnReadProfile);
            profileBtns.add(btnRegisterCard);

            gbc.gridx = 0; gbc.gridy = labels.length; gbc.gridwidth = 2;
            profilePanel.add(profileBtns, gbc);

            adminTab.add(loginPanel, BorderLayout.NORTH);
            adminTab.add(profilePanel, BorderLayout.CENTER);

            // ==================== TAB 2: CỔNG KIỂM SOÁT RA/VÀO ====================
            JPanel gateTab = new JPanel(new BorderLayout(8, 8));
            gateTab.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

            JPanel gateForm = new JPanel(new GridBagLayout());
            gateForm.setBorder(BorderFactory.createTitledBorder("Cấu hình Cổng & Xác thực quẹt thẻ"));
            GridBagConstraints ggbc = new GridBagConstraints();
            ggbc.insets = new Insets(5, 5, 5, 5);
            ggbc.fill = GridBagConstraints.HORIZONTAL;

            JTextField txtGateKey = new JTextField("demo-gate-01-secret-key-32-bytes!");
            JComboBox<String> cboDirection = new JComboBox<>(new String[]{"IN", "OUT"});
            JPasswordField txtGatePin = new JPasswordField();
            JTextField txtLastEventId = new JTextField("Chưa phát sinh lượt quẹt");
            txtLastEventId.setEditable(false);
            txtLastEventId.setFont(new Font("Consolas", Font.BOLD, 12));
            txtLastEventId.setBackground(new Color(245, 247, 250));

            JButton btnSwipe = new JButton("QUẸT THẺ MỞ CỬA (Challenge -> Sign -> Verify)");
            btnSwipe.setFont(new Font("Segoe UI", Font.BOLD, 13));
            btnSwipe.setEnabled(false);

            JButton btnSyncOffline = new JButton("Đồng bộ ngoại tuyến (" + syncManager.getPendingCount() + ")");
            JButton btnRemoteUnblock = new JButton("Mở khóa PIN từ xa (80 50)");
            btnRemoteUnblock.setEnabled(false);

            ggbc.gridx = 0; ggbc.gridy = 0; ggbc.weightx = 0.32;
            gateForm.add(new JLabel("X-Gate-Key:"), ggbc);
            ggbc.gridx = 1; ggbc.weightx = 0.68;
            gateForm.add(txtGateKey, ggbc);

            ggbc.gridx = 0; ggbc.gridy = 1;
            gateForm.add(new JLabel("Chiều di chuyển:"), ggbc);
            ggbc.gridx = 1;
            gateForm.add(cboDirection, ggbc);

            ggbc.gridx = 0; ggbc.gridy = 2;
            gateForm.add(new JLabel("Nhập PIN cư dân (bắt buộc mỗi lượt):"), ggbc);
            ggbc.gridx = 1;
            gateForm.add(txtGatePin, ggbc);

            ggbc.gridx = 0; ggbc.gridy = 3;
            gateForm.add(new JLabel("Event ID lượt gần nhất:"), ggbc);
            ggbc.gridx = 1;
            gateForm.add(txtLastEventId, ggbc);

            ggbc.gridx = 0; ggbc.gridy = 4; ggbc.gridwidth = 2;
            gateForm.add(btnSwipe, ggbc);

            JPanel gateAuxBtns = new JPanel(new GridLayout(1, 2, 8, 0));
            gateAuxBtns.add(btnSyncOffline);
            gateAuxBtns.add(btnRemoteUnblock);
            ggbc.gridx = 0; ggbc.gridy = 5; ggbc.gridwidth = 2;
            gateForm.add(gateAuxBtns, ggbc);

            JLabel lblDoorBanner = new JLabel("CỬA ĐANG ĐÓNG — SẴN SÀNG QUẸT THẺ", SwingConstants.CENTER);
            lblDoorBanner.setOpaque(true);
            lblDoorBanner.setBackground(new Color(230, 235, 240));
            lblDoorBanner.setForeground(Color.DARK_GRAY);
            lblDoorBanner.setFont(new Font("Segoe UI", Font.BOLD, 17));
            lblDoorBanner.setPreferredSize(new Dimension(0, 56));

            JTextArea txtGateLog = new JTextArea();
            txtGateLog.setEditable(false);
            txtGateLog.setFont(new Font("Consolas", Font.PLAIN, 12));
            JScrollPane logScroll = new JScrollPane(txtGateLog);
            logScroll.setBorder(BorderFactory.createTitledBorder("Nhật ký giao dịch APDU & HTTP"));

            JPanel gateCenter = new JPanel(new BorderLayout(8, 8));
            gateCenter.add(lblDoorBanner, BorderLayout.NORTH);
            gateCenter.add(logScroll, BorderLayout.CENTER);

            gateTab.add(gateForm, BorderLayout.NORTH);
            gateTab.add(gateCenter, BorderLayout.CENTER);

            // ==================== TAB 3: ĐỔI MÃ PIN ====================
            JPanel pinTab = new JPanel(new GridBagLayout());
            pinTab.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
            GridBagConstraints pgbc = new GridBagConstraints();
            pgbc.insets = new Insets(8, 8, 8, 8);
            pgbc.fill = GridBagConstraints.HORIZONTAL;

            JPasswordField txtOldPin = new JPasswordField();
            JPasswordField txtNewPin = new JPasswordField();
            JPasswordField txtConfirmPin = new JPasswordField();
            JButton btnChangePin = new JButton("Xác nhận đổi PIN");
            btnChangePin.setEnabled(false);

            pgbc.gridx = 0; pgbc.gridy = 0; pgbc.weightx = 0.4;
            pinTab.add(new JLabel("Mã PIN hiện tại (6 số):"), pgbc);
            pgbc.gridx = 1; pgbc.weightx = 0.6;
            pinTab.add(txtOldPin, pgbc);

            pgbc.gridx = 0; pgbc.gridy = 1;
            pinTab.add(new JLabel("Mã PIN mới (6 số):"), pgbc);
            pgbc.gridx = 1;
            pinTab.add(txtNewPin, pgbc);

            pgbc.gridx = 0; pgbc.gridy = 2;
            pinTab.add(new JLabel("Nhập lại PIN mới:"), pgbc);
            pgbc.gridx = 1;
            pinTab.add(txtConfirmPin, pgbc);

            pgbc.gridx = 1; pgbc.gridy = 3;
            pinTab.add(btnChangePin, pgbc);

            JTabbedPane tabs = new JTabbedPane();
            tabs.addTab("Quản trị & Cấp phát thẻ", adminTab);
            tabs.addTab("Cổng Kiểm soát Ra/Vào (Gate)", gateTab);
            tabs.addTab("Đổi mã PIN", pinTab);
            frame.add(tabs, BorderLayout.CENTER);

            // ==================== HÀM HỖ TRỢ TRẠNG THÁI ====================
            Runnable clearProfileFields = () -> {
                txtProfilePin.setText("");
                txtMaCD.setText("");
                txtMaPhong.setText("");
                txtHoTen.setText("");
                txtSdt.setText("");
                txtBienSo.setText("");
            };

            Runnable populateReaders = () -> {
                cboReaders.removeAllItems();
                List<String> readers = PcscCardTransport.listReaders();
                if (readers.isEmpty()) {
                    cboReaders.addItem("(Không tìm thấy đầu đọc PC/SC)");
                } else {
                    readers.forEach(cboReaders::addItem);
                }
            };

            Runnable syncModeUi = () -> {
                CardLayout cl = (CardLayout) targetCardPanel.getLayout();
                boolean isPcsc = cboMode.getSelectedIndex() == 0;
                cl.show(targetCardPanel, isPcsc ? "PCSC" : "SIM");
                if (isPcsc) {
                    populateReaders.run();
                }
            };

            populateReaders.run();
            syncModeUi.run();
            cboMode.addActionListener(e -> syncModeUi.run());
            btnRefreshReaders.addActionListener(e -> populateReaders.run());

            Runnable updateSyncButton = () ->
                btnSyncOffline.setText("Đồng bộ ngoại tuyến (" + syncManager.getPendingCount() + ")");

            Runnable refreshCardInfo = () -> {
                try {
                    SmartCardService.CardInfo info = cardService.getInfo();
                    lastKnownCardId = info.cardId();
                    String sourceTag;
                    if (transport instanceof PcscCardTransport pcsc) {
                        sourceTag = "PC/SC: " + pcsc.getReaderName();
                    } else if (transport instanceof SimCardTransport sim) {
                        sourceTag = sim.hasAdminPublicKey() ? "Sim (Khóa Admin: Đã nạp)" : "Sim (Khóa Admin: Mặc định)";
                    } else {
                        sourceTag = "Đã kết nối";
                    }
                    lblCardSummary.setText(String.format(
                        "%s | Mã thẻ: %s | Cấp phát: %s | Lượt PIN còn lại: %d",
                        sourceTag,
                        info.cardId(),
                        info.provisioned() ? "Đã cấp" : "Chưa cấp",
                        info.triesRemaining()
                    ));
                } catch (SmartCardService.CardException cex) {
                    if (cex.getErrorCode() == SmartCardService.ErrorCode.CARD_REMOVED) {
                        lblCardSummary.setText("Trạng thái thẻ: Mất kết nối / Đã rút khỏi đầu đọc");
                    } else {
                        lblCardSummary.setText("Lỗi trạng thái thẻ: " + cex.getMessage());
                    }
                } catch (Exception ex) {
                    lblCardSummary.setText("Lỗi đọc thẻ: " + ex.getMessage());
                }
            };

            // Lần nhập sai PIN ngoài cổng (đọc/ghi hồ sơ, đổi PIN) cũng trừ lượt thử trên thẻ, nên phải lên
            // nhật ký và báo backend khi thẻ bị khóa PIN. Không có chiều ra/vào: gửi direction = null.
            Consumer<Throwable> reportStationPinFailure = ex -> {
                if (!(ex instanceof SmartCardService.CardException cex)) {
                    return;
                }
                String reasonCode = switch (cex.getErrorCode()) {
                    case PIN_INVALID -> "PIN_INVALID";
                    case PIN_BLOCKED -> "PIN_BLOCKED";
                    default -> null;
                };
                if (reasonCode == null || "UNKNOWN".equals(lastKnownCardId)) {
                    return;
                }
                syncManager.enqueueOfflineEvent(UUID.randomUUID().toString(), lastKnownCardId, null, reasonCode);
                updateSyncButton.run();
                String apiUrl = txtApiUrl.getText().trim();
                String gateKey = txtGateKey.getText().trim();
                runBackground(
                    () -> {
                        apiClient.setBaseUrl(apiUrl);
                        return syncManager.flushAll(apiClient, gateKey);
                    },
                    report -> {
                        report.logs().forEach(line -> txtGateLog.append(line + "\n"));
                        updateSyncButton.run();
                    },
                    err -> txtGateLog.append("[SYNC-OFFLINE] Chưa gửi được: " + err.getMessage() + "\n")
                );
            };

            // ==================== SỰ KIỆN XỬ LÝ ====================
            btnNewId.addActionListener(e -> txtSimCardId.setText(randomSimCardId()));

            btnConnect.addActionListener(e -> {
                boolean isPcsc = cboMode.getSelectedIndex() == 0;
                btnConnect.setEnabled(false);
                frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));

                runBackground(
                    () -> {
                        if (transport != null) {
                            try {
                                transport.disconnect();
                            } catch (Exception ignored) {
                            }
                        }

                        if (isPcsc) {
                            String selectedReader = (String) cboReaders.getSelectedItem();
                            if (selectedReader == null || selectedReader.startsWith("(Không tìm thấy")) {
                                throw new IllegalStateException("Chưa có đầu đọc PC/SC khả dụng. Hãy cắm đầu đọc và bấm Làm mới.");
                            }
                            PcscCardTransport pcsc = new PcscCardTransport(selectedReader);
                            pcsc.connect();
                            return pcsc;
                        } else {
                            String cid = txtSimCardId.getText().trim();
                            if (cid.isEmpty()) {
                                throw new IllegalArgumentException("Card ID không được để trống.");
                            }
                            String adminPem = null;
                            try {
                                apiClient.setBaseUrl(txtApiUrl.getText().trim());
                                adminPem = apiClient.getManagementPublicKeyPem();
                            } catch (Exception ignored) {
                            }
                            SimCardTransport sim = new SimCardTransport(cid, "123456", adminPem);
                            sim.connect();
                            return sim;
                        }
                    },
                    newTransport -> {
                        transport = newTransport;
                        cardService = new SmartCardService(transport);
                        clearProfileFields.run();
                        txtGatePin.setText("");
                        btnReadInfo.setEnabled(true);
                        btnReinsert.setEnabled(true);
                        btnWriteProfile.setEnabled(true);
                        btnReadProfile.setEnabled(true);
                        btnRegisterCard.setEnabled(true);
                        btnSwipe.setEnabled(true);
                        btnRemoteUnblock.setEnabled(true);
                        btnChangePin.setEnabled(true);
                        refreshCardInfo.run();
                        btnConnect.setEnabled(true);
                        frame.setCursor(Cursor.getDefaultCursor());
                    },
                    ex -> {
                        btnConnect.setEnabled(true);
                        frame.setCursor(Cursor.getDefaultCursor());
                        JOptionPane.showMessageDialog(frame, "Lỗi kết nối thẻ: " + ex.getMessage(),
                                "Lỗi kết nối", JOptionPane.ERROR_MESSAGE);
                    }
                );
            });

            btnReadInfo.addActionListener(e -> refreshCardInfo.run());

            btnReinsert.addActionListener(e -> {
                try {
                    transport.resetCard();
                    txtGatePin.setText("");
                    refreshCardInfo.run();
                    JOptionPane.showMessageDialog(frame, "Đã reset phiên thẻ (tương đương rút thẻ và cắm lại).");
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(frame, ex.getMessage(), "Lỗi reset thẻ", JOptionPane.ERROR_MESSAGE);
                }
            });

            btnAdminLogin.addActionListener(e -> {
                char[] passChars = txtAdminPass.getPassword();
                try {
                    apiClient.setBaseUrl(txtApiUrl.getText().trim());
                    apiClient.loginAdmin(txtAdminUser.getText().trim(), new String(passChars));
                    lblAdminStatus.setText("Đã đăng nhập Backend (Bearer Token sẵn sàng)");
                    lblAdminStatus.setForeground(new Color(0, 130, 50));
                } catch (Exception ex) {
                    lblAdminStatus.setText("Đăng nhập thất bại");
                    lblAdminStatus.setForeground(Color.RED);
                    JOptionPane.showMessageDialog(frame, ex.getMessage(), "Lỗi Backend", JOptionPane.ERROR_MESSAGE);
                } finally {
                    Arrays.fill(passChars, '\0');
                }
            });

            btnWriteProfile.addActionListener(e -> {
                char[] pinChars = txtProfilePin.getPassword();
                String pin = new String(pinChars);
                Arrays.fill(pinChars, '\0');
                SmartCardService.ResidentProfile profile = new SmartCardService.ResidentProfile(
                    txtMaCD.getText(), txtMaPhong.getText(), txtHoTen.getText(),
                    txtSdt.getText(), txtBienSo.getText()
                );

                btnWriteProfile.setEnabled(false);
                frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
                runBackground(
                    () -> {
                        cardService.writeProfile(pin, profile);
                        return null;
                    },
                    ok -> {
                        btnWriteProfile.setEnabled(true);
                        frame.setCursor(Cursor.getDefaultCursor());
                        clearProfileFields.run();
                        refreshCardInfo.run();
                        JOptionPane.showMessageDialog(frame, "Đã ghi hồ sơ cư dân xuống thẻ thành công!");
                    },
                    ex -> {
                        btnWriteProfile.setEnabled(true);
                        frame.setCursor(Cursor.getDefaultCursor());
                        reportStationPinFailure.accept(ex);
                        refreshCardInfo.run();
                        JOptionPane.showMessageDialog(frame, ex.getMessage(), "Lỗi ghi hồ sơ", JOptionPane.ERROR_MESSAGE);
                    }
                );
            });

            btnReadProfile.addActionListener(e -> {
                char[] pinChars = txtProfilePin.getPassword();
                String pin = new String(pinChars);
                Arrays.fill(pinChars, '\0');

                btnReadProfile.setEnabled(false);
                frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
                runBackground(
                    () -> {
                        SmartCardService.CardInfo info = cardService.getInfo();
                        if (!info.provisioned()) {
                            return null;
                        }
                        if (pin.isEmpty()) {
                            throw new IllegalArgumentException("Vui lòng nhập mã PIN thẻ (6 số) để đọc hồ sơ.");
                        }
                        SmartCardService.ResidentProfile profile = cardService.readProfile(pin);
                        if (profile == null || profile.maCD() == null || profile.maCD().isBlank()) {
                            return null;
                        }
                        return profile;
                    },
                    p -> {
                        btnReadProfile.setEnabled(true);
                        frame.setCursor(Cursor.getDefaultCursor());
                        refreshCardInfo.run();
                        if (p == null) {
                            txtMaCD.setText("");
                            txtMaPhong.setText("");
                            txtHoTen.setText("");
                            txtSdt.setText("");
                            txtBienSo.setText("");
                            JOptionPane.showMessageDialog(frame, "Thẻ chưa được đăng ký",
                                    "Thông báo", JOptionPane.WARNING_MESSAGE);
                            return;
                        }
                        txtMaCD.setText(p.maCD());
                        txtMaPhong.setText(p.maphong());
                        txtHoTen.setText(p.hoten());
                        txtSdt.setText(p.sdt());
                        txtBienSo.setText(p.biensoxe());
                        JOptionPane.showMessageDialog(frame, "Đọc hồ sơ từ thẻ thành công!");
                    },
                    ex -> {
                        btnReadProfile.setEnabled(true);
                        frame.setCursor(Cursor.getDefaultCursor());
                        reportStationPinFailure.accept(ex);
                        refreshCardInfo.run();
                        String msg = ex.getMessage() != null ? ex.getMessage() : "";
                        boolean isUnprovisioned = msg.contains("6985")
                                || (ex instanceof SmartCardService.CardException cex
                                    && (cex.getErrorCode().name().contains("PROVISION")
                                        || cex.getErrorCode().name().contains("CONDITION")));
                        if (isUnprovisioned) {
                            txtMaCD.setText("");
                            txtMaPhong.setText("");
                            txtHoTen.setText("");
                            txtSdt.setText("");
                            txtBienSo.setText("");
                            JOptionPane.showMessageDialog(frame, "Thẻ chưa được đăng ký",
                                    "Thông báo", JOptionPane.WARNING_MESSAGE);
                        } else {
                            JOptionPane.showMessageDialog(frame, msg, "Lỗi đọc hồ sơ", JOptionPane.ERROR_MESSAGE);
                        }
                    }
                );
            });

            btnRegisterCard.addActionListener(e -> {
                try {
                    apiClient.setBaseUrl(txtApiUrl.getText().trim());
                    SmartCardService.CardInfo info = cardService.getInfo();
                    String pem = cardService.getPublicKeyPem();
                    String resp = apiClient.issueCard(info.cardId(), pem);
                    JOptionPane.showMessageDialog(frame,
                        "Đăng ký thẻ lên Backend thành công!\nCard ID: " + info.cardId() + "\nPhản hồi: " + resp);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(frame, ex.getMessage(), "Lỗi đăng ký thẻ", JOptionPane.ERROR_MESSAGE);
                }
            });

            btnSwipe.addActionListener(e -> {
                txtGateLog.setText("");
                char[] pinChars = txtGatePin.getPassword();
                String eventId = UUID.randomUUID().toString();
                txtLastEventId.setText(eventId);

                if (pinChars == null || pinChars.length == 0) {
                    txtGateLog.append("[CHẶN] Chưa nhập mã PIN cho lượt quẹt eventId=" + eventId + "\n");
                    lblDoorBanner.setText("TỪ CHỐI — CHƯA NHẬP MÃ PIN (CỬA ĐÓNG)");
                    lblDoorBanner.setBackground(new Color(220, 53, 69));
                    lblDoorBanner.setForeground(Color.WHITE);
                    return;
                }

                String pin = new String(pinChars);
                Arrays.fill(pinChars, '\0');
                txtGatePin.setText("");

                String apiUrl = txtApiUrl.getText().trim();
                String gateKey = txtGateKey.getText().trim();
                String direction = (String) cboDirection.getSelectedItem();

                btnSwipe.setEnabled(false);
                frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
                lblDoorBanner.setText("ĐANG XÁC THỰC VỚI THẺ & MÁY CHỦ...");
                lblDoorBanner.setBackground(new Color(255, 193, 7));
                lblDoorBanner.setForeground(Color.BLACK);

                new SwingWorker<Void, String>() {
                    boolean verifyRequestSent = false;
                    BackendApiClient.ChallengeResult ch = null;
                    byte[] derSig = null;

                    @Override
                    protected Void doInBackground() throws Exception {
                        apiClient.setBaseUrl(apiUrl);

                        SmartCardService.CardInfo info = cardService.getInfo();
                        lastKnownCardId = info.cardId();
                        publish("1. [APDU] GET_INFO -> cardId=" + info.cardId() + " | eventId=" + eventId);

                        ch = apiClient.requestChallenge(gateKey, eventId, info.cardId(), direction);
                        publish("2. [HTTP] POST /access/challenges -> challengeId=" + ch.challengeId());
                        publish("   Payload cần ký: " + ch.payload());

                        derSig = cardService.signAccess(pin, ch.payload());
                        publish("3. [APDU] VERIFY_PIN + SIGN_ACCESS -> Chữ ký DER (" + derSig.length + " bytes)");

                        verifyRequestSent = true;
                        BackendApiClient.VerifyResult vr = apiClient.verifyAccess(gateKey, eventId, ch.challengeId(), derSig);
                        publish("4. [HTTP] POST /access/verify -> eventId=" + vr.eventId()
                                + ", result=" + vr.result()
                                + ", openDoor=" + vr.openDoor()
                                + ", duplicate=" + vr.duplicate());

                        SwingUtilities.invokeLater(() -> {
                            if (!eventId.equals(vr.eventId())) {
                                txtGateLog.append("[CẢNH BÁO] eventId phản hồi (" + vr.eventId() + ") không khớp lượt hiện tại!\n");
                                lblDoorBanner.setText("LỆCH MÃ SỰ KIỆN — GIỮ CỬA ĐÓNG");
                                lblDoorBanner.setBackground(new Color(220, 53, 69));
                                lblDoorBanner.setForeground(Color.WHITE);
                            } else if (vr.duplicate()) {
                                txtGateLog.append("[BỎ QUA] Phản hồi trùng lặp (duplicate=true) -> Không kích mở cửa lại.\n");
                            } else if (vr.openDoor()) {
                                if (openedEventIds.add(eventId)) {
                                    lblDoorBanner.setText("MỞ CỬA — CHO PHÉP " + direction + " (" + info.cardId() + ")");
                                    lblDoorBanner.setBackground(new Color(25, 135, 84));
                                    lblDoorBanner.setForeground(Color.WHITE);
                                } else {
                                    txtGateLog.append("[BỎ QUA] Sự kiện " + eventId + " đã kích mở cửa trước đó.\n");
                                }
                            } else {
                                lblDoorBanner.setText("TỪ CHỐI (" + vr.reasonCode() + ") — CỬA ĐÓNG");
                                lblDoorBanner.setBackground(new Color(220, 53, 69));
                                lblDoorBanner.setForeground(Color.WHITE);
                            }
                        });

                        if (syncManager.getPendingCount() > 0) {
                            OfflineSyncManager.SyncReport report = syncManager.flushAll(apiClient, gateKey);
                            for (String line : report.logs()) {
                                publish(line);
                            }
                        }
                        return null;
                    }

                    @Override
                    protected void process(List<String> chunks) {
                        for (String msg : chunks) {
                            txtGateLog.append(msg + "\n");
                        }
                    }

                    @Override
                    protected void done() {
                        try {
                            get();
                        } catch (Exception wrapper) {
                            Throwable cause = wrapper.getCause() != null ? wrapper.getCause() : wrapper;
                            if (cause instanceof SmartCardService.CardException cex) {
                                String reasonCode = switch (cex.getErrorCode()) {
                                    case PIN_INVALID -> "PIN_INVALID";
                                    case PIN_BLOCKED -> "PIN_BLOCKED";
                                    case CARD_REMOVED -> "CARD_REMOVED";
                                    default -> cex.getErrorCode().name();
                                };
                                syncManager.enqueueOfflineEvent(eventId, lastKnownCardId, direction, reasonCode);
                                txtGateLog.append("[OFFLINE-LOG] " + cex.getMessage() + " -> Lưu cục bộ " + reasonCode
                                        + " | eventId=" + eventId + "\n");
                                lblDoorBanner.setText("TỪ CHỐI (" + reasonCode + ") — CỬA ĐÓNG");
                                // Có mạng thì gửi ngay để lượt bị từ chối hiện trên portal; mất mạng thì giữ trong hàng đợi.
                                runBackground(
                                    () -> syncManager.flushAll(apiClient, gateKey),
                                    report -> {
                                        report.logs().forEach(line -> txtGateLog.append(line + "\n"));
                                        updateSyncButton.run();
                                    },
                                    err -> txtGateLog.append("[SYNC-OFFLINE] Chưa gửi được: " + err.getMessage() + "\n")
                                );
                            } else if (BackendApiClient.isNetworkException(cause)) {
                                if (verifyRequestSent && ch != null && derSig != null) {
                                    syncManager.enqueuePendingVerify(eventId, ch.challengeId(), derSig);
                                    txtGateLog.append("[PENDING-VERIFY] Mất phản hồi sau /verify -> Đã lưu gói retry eventId=" + eventId + "\n");
                                } else {
                                    syncManager.enqueueOfflineEvent(eventId, lastKnownCardId, direction, "NETWORK_OFFLINE");
                                    txtGateLog.append("[OFFLINE-LOG] Mất kết nối mạng -> Đã lưu NETWORK_OFFLINE | eventId=" + eventId + "\n");
                                }
                                lblDoorBanner.setText("MẤT MẠNG — GIỮ CỬA ĐÓNG & ĐÃ LƯU HÀNG ĐỢI");
                            } else {
                                txtGateLog.append("[LỖI] (" + eventId + ") " + cause.getMessage() + "\n");
                                lblDoorBanner.setText("LỖI XÁC THỰC — GIỮ CỬA ĐÓNG");
                            }
                            lblDoorBanner.setBackground(new Color(220, 53, 69));
                            lblDoorBanner.setForeground(Color.WHITE);
                        } finally {
                            refreshCardInfo.run();
                            updateSyncButton.run();
                            btnSwipe.setEnabled(true);
                            frame.setCursor(Cursor.getDefaultCursor());
                        }
                    }
                }.execute();
            });

            btnSyncOffline.addActionListener(e -> {
                if (syncManager.getPendingCount() == 0) {
                    txtGateLog.append("[SYNC] Hàng đợi ngoại tuyến hiện đang trống.\n");
                    return;
                }
                apiClient.setBaseUrl(txtApiUrl.getText().trim());
                String gateKey = txtGateKey.getText().trim();
                OfflineSyncManager.SyncReport report = syncManager.flushAll(apiClient, gateKey);
                report.logs().forEach(line -> txtGateLog.append(line + "\n"));
                updateSyncButton.run();
            });

            btnRemoteUnblock.addActionListener(e -> {
                String apiUrl = txtApiUrl.getText().trim();
                String gateKey = txtGateKey.getText().trim();
                btnRemoteUnblock.setEnabled(false);
                frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));

                runBackground(
                    () -> {
                        apiClient.setBaseUrl(apiUrl);
                        SmartCardService.CardInfo info = cardService.getInfo();
                        BackendApiClient.PinUnblockTask task = apiClient.fetchNextPinUnblockRequest(gateKey, info.cardId());
                        if (task == null) {
                            return "Không có yêu cầu mở khóa PIN nào đang chờ cho thẻ " + info.cardId() + ".";
                        }

                        byte[] apduPayload;
                        if (task.apduPayloadBase64() != null && !task.apduPayloadBase64().isBlank()) {
                            apduPayload = Base64.getDecoder().decode(task.apduPayloadBase64());
                        } else {
                            if (task.command() == null || task.signatureBase64() == null) {
                                throw new IllegalStateException("Phản hồi thiếu dữ liệu command hoặc signature để mở khóa PIN.");
                            }
                            byte[] cmdBytes = task.command().getBytes(StandardCharsets.US_ASCII);
                            if (cmdBytes.length > 255) {
                                throw new IllegalArgumentException("Độ dài lệnh mở khóa vượt quá 255 byte.");
                            }
                            byte[] derSig = Base64.getDecoder().decode(task.signatureBase64());
                            ByteArrayOutputStream out = new ByteArrayOutputStream();
                            out.write(cmdBytes.length);
                            out.writeBytes(cmdBytes);
                            out.writeBytes(derSig);
                            apduPayload = out.toByteArray();
                        }

                        byte[] receiptSig = cardService.unblockPin(apduPayload);
                        apiClient.ackPinUnblockRequest(gateKey, task.requestId(), receiptSig);
                        return "Mở khóa PIN thành công (requestId=" + task.requestId() + ")! Đã gửi biên nhận /ack.";
                    },
                    msg -> {
                        btnRemoteUnblock.setEnabled(true);
                        frame.setCursor(Cursor.getDefaultCursor());
                        txtGateLog.append("[UNBLOCK] " + msg + "\n");
                        refreshCardInfo.run();
                        JOptionPane.showMessageDialog(frame, msg);
                    },
                    ex -> {
                        btnRemoteUnblock.setEnabled(true);
                        frame.setCursor(Cursor.getDefaultCursor());
                        refreshCardInfo.run();
                        txtGateLog.append("[UNBLOCK-LỖI] " + ex.getMessage() + "\n");
                        JOptionPane.showMessageDialog(frame, ex.getMessage(), "Lỗi mở khóa PIN từ xa", JOptionPane.ERROR_MESSAGE);
                    }
                );
            });

            btnChangePin.addActionListener(e -> {
                char[] oldPinChars = txtOldPin.getPassword();
                char[] newPinChars = txtNewPin.getPassword();
                char[] confirmChars = txtConfirmPin.getPassword();
                String oldPin = new String(oldPinChars);
                String newPin = new String(newPinChars);
                String confirm = new String(confirmChars);
                Arrays.fill(oldPinChars, '\0');
                Arrays.fill(newPinChars, '\0');
                Arrays.fill(confirmChars, '\0');
                txtOldPin.setText("");
                txtNewPin.setText("");
                txtConfirmPin.setText("");

                if (!newPin.equals(confirm)) {
                    JOptionPane.showMessageDialog(frame, "PIN mới và xác nhận PIN mới không khớp.",
                            "Lỗi đổi PIN", JOptionPane.ERROR_MESSAGE);
                    return;
                }

                btnChangePin.setEnabled(false);
                frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
                runBackground(
                    () -> {
                        cardService.changePin(oldPin, newPin);
                        return null;
                    },
                    ok -> {
                        btnChangePin.setEnabled(true);
                        frame.setCursor(Cursor.getDefaultCursor());
                        txtGatePin.setText("");
                        refreshCardInfo.run();
                        JOptionPane.showMessageDialog(frame, "Đổi mã PIN thành công! Vui lòng nhập PIN mới khi quẹt thẻ ở Cổng.");
                    },
                    ex -> {
                        btnChangePin.setEnabled(true);
                        frame.setCursor(Cursor.getDefaultCursor());
                        reportStationPinFailure.accept(ex);
                        refreshCardInfo.run();
                        JOptionPane.showMessageDialog(frame, ex.getMessage(), "Lỗi đổi PIN", JOptionPane.ERROR_MESSAGE);
                    }
                );
            });

            frame.setVisible(true);
        });
    }

    private static <T> void runBackground(Callable<T> task, Consumer<T> onSuccess, Consumer<Throwable> onError) {
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return task.call();
            }

            @Override
            protected void done() {
                try {
                    onSuccess.accept(get());
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    onError.accept(cause);
                }
            }
        }.execute();
    }

    private static String randomSimCardId() {
        return "SIM-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}