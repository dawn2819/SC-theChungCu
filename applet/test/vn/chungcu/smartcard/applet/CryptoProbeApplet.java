package vn.chungcu.smartcard.applet;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.KeyBuilder;

/**
 * Applet chỉ dùng khi kiểm thử: gọi trực tiếp {@link ProfileCrypto} để đối chiếu với javax.crypto.
 * Không cài lên thẻ thật.
 *
 * <pre>
 * INS 01 HMAC    : độ dài khóa (1) | khóa | thông điệp            -> 32 byte
 * INS 02 PBKDF2  : số vòng (2) | mật liệu (32) | salt (16)        -> 16 byte
 * INS 03 GCM enc : khóa (16) | IV (12) | độ dài AAD (1) | AAD | rõ -> mã || tag
 * INS 04 GCM dec : khóa (16) | IV (12) | độ dài AAD (1) | AAD | mã || tag -> rõ, hoặc 6984
 * </pre>
 */
public class CryptoProbeApplet extends Applet {

    private final ProfileCrypto crypto = new ProfileCrypto();
    private final AESKey key = (AESKey) KeyBuilder.buildKey(
            KeyBuilder.TYPE_AES_TRANSIENT_DESELECT, KeyBuilder.LENGTH_AES_128, false);
    private final byte[] out = JCSystem.makeTransientByteArray((short) 256, JCSystem.CLEAR_ON_DESELECT);

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        new CryptoProbeApplet().register();
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        byte[] buf = apdu.getBuffer();
        short lc = apdu.setIncomingAndReceive();
        short off = ISO7816.OFFSET_CDATA;
        short end = (short) (off + lc);
        short len;
        switch (buf[ISO7816.OFFSET_INS]) {
            case 0x01: {
                short keyLen = (short) (buf[off] & 0xFF);
                short msgOff = (short) (off + 1 + keyLen);
                crypto.hmac(buf, (short) (off + 1), keyLen, buf, msgOff, (short) (end - msgOff), out, (short) 0);
                len = 32;
                break;
            }
            case 0x02: {
                short iterations = Util.getShort(buf, off);
                crypto.pbkdf2(buf, (short) (off + 2), (short) 32, buf, (short) (off + 34), (short) 16,
                        iterations, out, (short) 0, (short) 16);
                len = 16;
                break;
            }
            case 0x03:
            case 0x04: {
                key.setKey(buf, off);
                short ivOff = (short) (off + 16);
                short aadLen = (short) (buf[(short) (ivOff + 12)] & 0xFF);
                short aadOff = (short) (ivOff + 13);
                short dataOff = (short) (aadOff + aadLen);
                short dataLen = (short) (end - dataOff);
                if (buf[ISO7816.OFFSET_INS] == 0x03) {
                    crypto.gcmEncrypt(key, buf, ivOff, buf, aadOff, aadLen, buf, dataOff, dataLen, out, (short) 0);
                    len = (short) (dataLen + 16);
                } else {
                    len = (short) (dataLen - 16);
                    if (!crypto.gcmDecrypt(key, buf, ivOff, buf, aadOff, aadLen, buf, dataOff, len, out, (short) 0)) {
                        ISOException.throwIt(AccessCardApplet.SW_PROFILE_CORRUPTED);
                    }
                }
                break;
            }
            default:
                ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
                return;
        }
        Util.arrayCopyNonAtomic(out, (short) 0, buf, (short) 0, len);
        apdu.setOutgoingAndSend((short) 0, len);
    }
}
