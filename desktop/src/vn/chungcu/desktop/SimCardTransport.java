package vn.chungcu.desktop;

import vn.chungcu.smartcard.applet.SimCardBridge;

public class SimCardTransport implements CardTransport {
    private final String cardId;
    private final String defaultPin;
    private SimCardBridge bridge;

    public SimCardTransport(String cardId, String defaultPin) {
        this.cardId = cardId;
        this.defaultPin = defaultPin;
    }

    @Override
    public void connect() {
        this.bridge = new SimCardBridge(cardId, defaultPin);
    }

    @Override
    public byte[] transmit(byte[] apduCommand) {
        if (bridge == null) {
            throw new IllegalStateException("Chưa kết nối tới thẻ giả lập.");
        }
        return bridge.transmit(apduCommand);
    }

    @Override
    public void resetCard() {
        if (bridge != null) {
            bridge.reinsert();
        }
    }

    @Override
    public void disconnect() {
        this.bridge = null;
    }

    @Override
    public boolean isConnected() {
        return this.bridge != null;
    }
}