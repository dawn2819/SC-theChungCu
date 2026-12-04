package vn.chungcu.desktop;

import javax.swing.*;
import java.awt.*;
import java.util.UUID;

public class DesktopApp {
    private static CardTransport transport;
    private static SmartCardService cardService;
    private static final BackendApiClient apiClient = new BackendApiClient();

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("SC-theChungCu Desktop — Trạm Cấp Phát & Cổng Kiểm Soát");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setSize(680, 620);
            frame.setLocationRelativeTo(null);
            frame.setLayout(new BorderLayout(10, 10));

            // ==================== THANH KẾT NỐI THẺ PHÍA TRÊN ====================
            JPanel topPanel = new JPanel(new BorderLayout(6, 6));
            topPanel.setBorder(BorderFactory.createTitledBorder("1. Kết nối Đầu đọc / Thẻ giả lập jCardSim"));

            JTextField txtSimCardId = new JTextField(randomSimCardId(), 16);
            JButton btnNewId = new JButton("Mã mới");
            JButton btnConnect = new JButton("Kết nối thẻ ảo");
            JButton btnReadInfo = new JButton("Đọc GET_INFO");
            JButton btnReinsert = new JButton("Rút & cắm lại");
            btnReadInfo.setEnabled(false);
            btnReinsert.setEnabled(false);

            JPanel connRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            connRow.add(new JLabel("Card ID:"));
            connRow.add(txtSimCardId);
            connRow.add(btnNewId);
            connRow.add(btnConnect);
            connRow.add(btnReadInfo);
            connRow.add(btnReinsert);

            JLabel lblCardSummary = new JLabel("Trạng thái thẻ: Chưa kết nối (PIN mặc định thẻ ảo: 123456)");
            lblCardSummary.setFont(new Font("Segoe UI", Font.BOLD, 13));
            lblCardSummary.setBorder(BorderFactory.createEmptyBorder(2, 8, 4, 8));

            topPanel.add(connRow, BorderLayout.NORTH);
            topPanel.add(lblCardSummary, BorderLayout.SOUTH);
            frame.add(topPanel, BorderLayout.NORTH);

            // ==================== TAB 1: QUẢN TRỊ & CẤP PHÁT THẺ ====================
            JPanel adminTab = new JPanel(new BorderLayout(8, 8));
            adminTab.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));

            // Khung đăng nhập Backend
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

            // Khung hồ sơ 5 trường & đăng ký thẻ
            JPanel profilePanel = new JPanel(new GridBagLayout());
            profilePanel.setBorder(BorderFactory.createTitledBorder("Cá nhân hóa hồ sơ trên thẻ & Đăng ký lên hệ thống"));
            GridBagConstraints gbc = new GridBagConstraints();
            gbc.insets = new Insets(4, 4, 4, 4);
            gbc.fill = GridBagConstraints.HORIZONTAL;

            JPasswordField txtProfilePin = new JPasswordField("123456");
            JTextField txtMaCD = new JTextField("CD-00102");
            JTextField txtMaPhong = new JTextField("A12-08");
            JTextField txtHoTen = new JTextField("Nguyễn Văn An");
            JTextField txtSdt = new JTextField("0912345678");
            JTextField txtBienSo = new JTextField("29A-123.45");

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
            JPasswordField txtGatePin = new JPasswordField("123456");
            JButton btnSwipe = new JButton("QUẸT THẺ MỞ CỬA (Challenge -> Sign -> Verify)");
            btnSwipe.setFont(new Font("Segoe UI", Font.BOLD, 13));
            btnSwipe.setEnabled(false);

            ggbc.gridx = 0; ggbc.gridy = 0; ggbc.weightx = 0.3;
            gateForm.add(new JLabel("X-Gate-Key:"), ggbc);
            ggbc.gridx = 1; ggbc.weightx = 0.7;
            gateForm.add(txtGateKey, ggbc);

            ggbc.gridx = 0; ggbc.gridy = 1;
            gateForm.add(new JLabel("Chiều di chuyển:"), ggbc);
            ggbc.gridx = 1;
            gateForm.add(cboDirection, ggbc);

            ggbc.gridx = 0; ggbc.gridy = 2;
            gateForm.add(new JLabel("Nhập PIN cư dân (6 số):"), ggbc);
            ggbc.gridx = 1;
            gateForm.add(txtGatePin, ggbc);

            ggbc.gridx = 0; ggbc.gridy = 3; ggbc.gridwidth = 2;
            gateForm.add(btnSwipe, ggbc);

            JLabel lblDoorBanner = new JLabel("SẴN SÀNG QUẸT THẺ", SwingConstants.CENTER);
            lblDoorBanner.setOpaque(true);
            lblDoorBanner.setBackground(new Color(230, 235, 240));
            lblDoorBanner.setForeground(Color.DARK_GRAY);
            lblDoorBanner.setFont(new Font("Segoe UI", Font.BOLD, 18));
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

            JPasswordField txtOldPin = new JPasswordField("123456");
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

            // ==================== SỰ KIỆN XỬ LÝ ====================
            Runnable refreshCardInfo = () -> {
                try {
                    SmartCardService.CardInfo info = cardService.getInfo();
                    lblCardSummary.setText(String.format(
                        "Đã kết nối | Mã thẻ: %s | Cấp phát: %s | Lượt PIN còn lại: %d",
                        info.cardId(),
                        info.provisioned() ? "Đã cấp" : "Chưa cấp",
                        info.triesRemaining()
                    ));
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(frame, ex.getMessage(), "Lỗi đọc thẻ", JOptionPane.ERROR_MESSAGE);
                }
            };

            btnNewId.addActionListener(e -> txtSimCardId.setText(randomSimCardId()));

            btnConnect.addActionListener(e -> {
                try {
                    String cid = txtSimCardId.getText().trim();
                    if (cid.isEmpty()) throw new IllegalArgumentException("Card ID không được để trống.");
                    transport = new SimCardTransport(cid, "123456");
                    transport.connect();
                    cardService = new SmartCardService(transport);

                    btnReadInfo.setEnabled(true);
                    btnReinsert.setEnabled(true);
                    btnWriteProfile.setEnabled(true);
                    btnReadProfile.setEnabled(true);
                    btnRegisterCard.setEnabled(true);
                    btnSwipe.setEnabled(true);
                    btnChangePin.setEnabled(true);
                    refreshCardInfo.run();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(frame, "Lỗi kết nối: " + ex.getMessage());
                }
            });

            btnReadInfo.addActionListener(e -> refreshCardInfo.run());

            btnReinsert.addActionListener(e -> {
                try {
                    transport.resetCard();
                    refreshCardInfo.run();
                    JOptionPane.showMessageDialog(frame, "Đã mô phỏng rút thẻ và cắm lại.");
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(frame, ex.getMessage());
                }
            });

            btnAdminLogin.addActionListener(e -> {
                try {
                    apiClient.setBaseUrl(txtApiUrl.getText().trim());
                    apiClient.loginAdmin(txtAdminUser.getText().trim(), new String(txtAdminPass.getPassword()));
                    lblAdminStatus.setText("Đã đăng nhập Backend (Bearer Token sẵn sàng)");
                    lblAdminStatus.setForeground(new Color(0, 130, 50));
                } catch (Exception ex) {
                    lblAdminStatus.setText("Đăng nhập thất bại");
                    lblAdminStatus.setForeground(Color.RED);
                    JOptionPane.showMessageDialog(frame, ex.getMessage(), "Lỗi Backend", JOptionPane.ERROR_MESSAGE);
                }
            });

            btnWriteProfile.addActionListener(e -> {
                try {
                    String pin = new String(txtProfilePin.getPassword());
                    SmartCardService.ResidentProfile profile = new SmartCardService.ResidentProfile(
                        txtMaCD.getText(), txtMaPhong.getText(), txtHoTen.getText(),
                        txtSdt.getText(), txtBienSo.getText()
                    );
                    cardService.writeProfile(pin, profile);
                    refreshCardInfo.run();
                    JOptionPane.showMessageDialog(frame, "Đã ghi hồ sơ cư dân xuống thẻ thành công!");
                } catch (Exception ex) {
                    refreshCardInfo.run();
                    JOptionPane.showMessageDialog(frame, ex.getMessage(), "Lỗi ghi hồ sơ", JOptionPane.ERROR_MESSAGE);
                }
            });

            btnReadProfile.addActionListener(e -> {
                try {
                    String pin = new String(txtProfilePin.getPassword());
                    SmartCardService.ResidentProfile p = cardService.readProfile(pin);
                    txtMaCD.setText(p.maCD());
                    txtMaPhong.setText(p.maphong());
                    txtHoTen.setText(p.hoten());
                    txtSdt.setText(p.sdt());
                    txtBienSo.setText(p.biensoxe());
                    refreshCardInfo.run();
                    JOptionPane.showMessageDialog(frame, "Đọc hồ sơ từ thẻ thành công!");
                } catch (Exception ex) {
                    refreshCardInfo.run();
                    JOptionPane.showMessageDialog(frame, ex.getMessage(), "Lỗi đọc hồ sơ", JOptionPane.ERROR_MESSAGE);
                }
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
                try {
                    apiClient.setBaseUrl(txtApiUrl.getText().trim());
                    String gateKey = txtGateKey.getText().trim();
                    String direction = (String) cboDirection.getSelectedItem();
                    String pin = new String(txtGatePin.getPassword());

                    // 1. Đọc cardId từ thẻ
                    SmartCardService.CardInfo info = cardService.getInfo();
                    txtGateLog.append("1. [APDU] GET_INFO -> cardId = " + info.cardId() + "\n");

                    // 2. Xin challenge từ Backend
                    String eventId = UUID.randomUUID().toString();
                    BackendApiClient.ChallengeResult ch = apiClient.requestChallenge(gateKey, eventId, info.cardId(), direction);
                    txtGateLog.append("2. [HTTP] POST /access/challenges -> challengeId = " + ch.challengeId() + "\n");
                    txtGateLog.append("   Payload cần ký: " + ch.payload() + "\n");

                    // 3. Xác thực PIN (P1=01) & Ký challenge bằng khóa riêng trên thẻ
                    byte[] derSig = cardService.signAccess(pin, ch.payload());
                    txtGateLog.append("3. [APDU] VERIFY_PIN + SIGN_ACCESS -> Chữ ký DER (" + derSig.length + " bytes)\n");

                    // 4. Gửi chữ ký lên Backend xác minh mở cửa
                    BackendApiClient.VerifyResult vr = apiClient.verifyAccess(gateKey, eventId, ch.challengeId(), derSig);
                    txtGateLog.append("4. [HTTP] POST /access/verify -> result=" + vr.result()
                            + ", openDoor=" + vr.openDoor() + ", duplicate=" + vr.duplicate() + "\n");

                    refreshCardInfo.run();
                    if (vr.openDoor()) {
                        lblDoorBanner.setText("MỞ CỬA — CHO PHÉP " + direction + " (" + info.cardId() + ")");
                        lblDoorBanner.setBackground(new Color(25, 135, 84));
                        lblDoorBanner.setForeground(Color.WHITE);
                    } else {
                        lblDoorBanner.setText("TỪ CHỐI (" + vr.reasonCode() + ")");
                        lblDoorBanner.setBackground(new Color(220, 53, 69));
                        lblDoorBanner.setForeground(Color.WHITE);
                    }
                } catch (Exception ex) {
                    refreshCardInfo.run();
                    txtGateLog.append("[LỖI] " + ex.getMessage() + "\n");
                    lblDoorBanner.setText("LỖI XÁC THỰC — KHÔNG MỞ CỬA");
                    lblDoorBanner.setBackground(new Color(220, 53, 69));
                    lblDoorBanner.setForeground(Color.WHITE);
                }
            });

            btnChangePin.addActionListener(e -> {
                try {
                    String oldPin = new String(txtOldPin.getPassword());
                    String newPin = new String(txtNewPin.getPassword());
                    String confirm = new String(txtConfirmPin.getPassword());
                    if (!newPin.equals(confirm)) {
                        throw new IllegalArgumentException("PIN mới và xác nhận PIN mới không khớp.");
                    }
                    cardService.changePin(oldPin, newPin);
                    txtOldPin.setText("");
                    txtNewPin.setText("");
                    txtConfirmPin.setText("");
                    txtProfilePin.setText(newPin);
                    txtGatePin.setText(newPin);
                    refreshCardInfo.run();
                    JOptionPane.showMessageDialog(frame, "Đổi mã PIN thành công!");
                } catch (Exception ex) {
                    refreshCardInfo.run();
                    JOptionPane.showMessageDialog(frame, ex.getMessage(), "Lỗi đổi PIN", JOptionPane.ERROR_MESSAGE);
                }
            });

            frame.setVisible(true);
        });
    }

    private static String randomSimCardId() {
        return "SIM-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}