package vn.chungcu.desktop;

public interface CardTransport {
    void connect() throws Exception;
    byte[] transmit(byte[] apduCommand) throws Exception;
    default void resetCard() throws Exception {}
    void disconnect();
    boolean isConnected();
}