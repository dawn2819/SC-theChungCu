package vn.chungcu.smartcard.applet;

import java.util.Arrays;
import javax.smartcardio.ResponseAPDU;

public class SimCardBridge {
    private final TestCard card;

    public SimCardBridge(String cardId, String pin) {
        byte[] adminPoint = TestCard.sec1Point(TestCard.newP256KeyPair().getPublic());
        this.card = new TestCard(cardId, adminPoint, pin);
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