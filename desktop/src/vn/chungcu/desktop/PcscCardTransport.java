package vn.chungcu.desktop;

import javax.smartcardio.Card;
import javax.smartcardio.CardChannel;
import javax.smartcardio.CardException;
import javax.smartcardio.CardTerminal;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import javax.smartcardio.TerminalFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class PcscCardTransport implements CardTransport {
    // AID của AccessCardApplet: F0 53 43 43 01 01
    public static final byte[] APPLET_AID = new byte[]{
        (byte) 0xF0, 0x53, 0x43, 0x43, 0x01, 0x01
    };

    private final String preferredReaderName;
    private CardTerminal terminal;
    private Card card;
    private CardChannel channel;

    public PcscCardTransport() {
        this(null);
    }

    public PcscCardTransport(String preferredReaderName) {
        this.preferredReaderName = preferredReaderName;
    }

    /**
     * Lấy danh sách tên các đầu đọc PC/SC đang cắm vào máy tính.
     */
    public static List<String> listReaders() {
        try {
            TerminalFactory factory = TerminalFactory.getDefault();
            List<CardTerminal> terminals = factory.terminals().list();
            List<String> names = new ArrayList<>();
            for (CardTerminal t : terminals) {
                names.add(t.getName());
            }
            return names;
        } catch (CardException e) {
            return Collections.emptyList();
        }
    }

    @Override
    public void connect() throws Exception {
        disconnect();

        TerminalFactory factory = TerminalFactory.getDefault();
        List<CardTerminal> terminals;
        try {
            terminals = factory.terminals().list();
        } catch (CardException e) {
            throw new IllegalStateException("Không tìm thấy dịch vụ đầu đọc PC/SC hoặc chưa cắm đầu đọc thẻ.", e);
        }

        if (terminals == null || terminals.isEmpty()) {
            throw new IllegalStateException("Không có đầu đọc thẻ PC/SC nào được kết nối với máy tính.");
        }

        CardTerminal selected = null;
        if (preferredReaderName != null && !preferredReaderName.isBlank()) {
            for (CardTerminal t : terminals) {
                if (t.getName().equals(preferredReaderName)) {
                    selected = t;
                    break;
                }
            }
            if (selected == null) {
                throw new IllegalStateException("Không tìm thấy đầu đọc: " + preferredReaderName);
            }
        } else {
            // Ưu tiên đầu đọc đang có thẻ sẵn
            for (CardTerminal t : terminals) {
                if (t.isCardPresent()) {
                    selected = t;
                    break;
                }
            }
            if (selected == null) {
                selected = terminals.get(0);
            }
        }

        if (!selected.isCardPresent()) {
            throw new IllegalStateException("Đầu đọc '" + selected.getName() + "' chưa có thẻ. Vui lòng đặt thẻ lên đầu đọc.");
        }

        this.terminal = selected;
        // Kết nối tự động thương lượng giao thức T=0 hoặc T=1
        this.card = selected.connect("*");
        this.channel = this.card.getBasicChannel();

        // Gửi lệnh SELECT AID: 00 A4 04 00 06 F0 53 43 43 01 01
        CommandAPDU selectApdu = new CommandAPDU(0x00, 0xA4, 0x04, 0x00, APPLET_AID);
        ResponseAPDU selectResp = this.channel.transmit(selectApdu);
        if (selectResp.getSW() != 0x9000) {
            disconnect();
            throw new IllegalStateException(String.format(
                "Chọn Applet AID F05343430101 thất bại (SW=%04X). Kiểm tra thẻ đã nạp đúng Applet chưa.",
                selectResp.getSW()
            ));
        }
    }

    @Override
    public byte[] transmit(byte[] apduCommand) throws Exception {
        if (channel == null || card == null) {
            throw new IllegalStateException("Chưa kết nối tới thẻ vật lý trên đầu đọc PC/SC.");
        }
        try {
            ResponseAPDU response = channel.transmit(new CommandAPDU(apduCommand));
            return response.getBytes();
        } catch (CardException e) {
            // Đánh dấu mất kết nối để lớp trên ghi nhận lỗi CARD_REMOVED
            disconnect();
            throw new IllegalStateException("Lỗi truyền nhận APDU hoặc thẻ đã bị rút khỏi đầu đọc: " + e.getMessage(), e);
        }
    }

    @Override
    public void resetCard() throws Exception {
        // Ngắt kết nối (kèm reset thẻ) rồi kết nối lại và SELECT lại AID để xóa trạng thái RAM trên thẻ
        if (card != null) {
            try {
                card.disconnect(true);
            } catch (Exception ignored) {
            }
            card = null;
            channel = null;
        }
        connect();
    }

    @Override
    public void disconnect() {
        if (card != null) {
            try {
                card.disconnect(false);
            } catch (Exception ignored) {
            }
        }
        this.channel = null;
        this.card = null;
        this.terminal = null;
    }

    @Override
    public boolean isConnected() {
        if (card == null || terminal == null) {
            return false;
        }
        try {
            return terminal.isCardPresent();
        } catch (CardException e) {
            return false;
        }
    }

    public String getReaderName() {
        return terminal != null ? terminal.getName() : (preferredReaderName != null ? preferredReaderName : "PC/SC");
    }
}