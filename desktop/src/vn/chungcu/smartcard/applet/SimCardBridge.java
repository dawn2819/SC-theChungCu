package vn.chungcu.smartcard.applet;

import java.util.Arrays;
import javax.smartcardio.ResponseAPDU;

public class SimCardBridge {
    private final TestCard card;
    private final boolean backendAdminKey;

    /** Thẻ với khóa quản trị ngẫu nhiên: lệnh mở khóa PIN của backend sẽ không được chấp nhận. */
    public SimCardBridge(String cardId, String pin) {
        this(cardId, pin, null);
    }

    /**
     * @param adminSec1Point khóa công khai quản trị của backend (SEC1 không nén 65 byte), để thẻ chấp
     *        nhận lệnh SC1-UNBLOCK do backend ký; {@code null} thì dùng khóa ngẫu nhiên
     */
    public SimCardBridge(String cardId, String pin, byte[] adminSec1Point) {
        byte[] adminPoint = adminSec1Point != null
                ? adminSec1Point.clone()
                : TestCard.sec1Point(TestCard.newP256KeyPair().getPublic());
        this.card = new TestCard(cardId, adminPoint, pin);
        this.backendAdminKey = adminSec1Point != null;
    }

    /** Thẻ được cá nhân hóa bằng khóa quản trị của backend (không phải khóa ngẫu nhiên). */
    public boolean hasBackendAdminKey() {
        return backendAdminKey;
    }

    public byte[] transmit(byte[] apdu) {
        int ins = apdu[1] & 0xFF;
        int p1 = apdu[2] & 0xFF;
        byte[] data = null;
        if (apdu.length > 5) {
            int lc = apdu[4] & 0xFF;
            data = Arrays.copyOfRange(apdu, 5, 5 + lc);
        }
        ResponseAPDU resp = card.send(ins, p1, data);
        return resp.getBytes();
    }

    public void reinsert() {
        card.reinsert();
    }
}