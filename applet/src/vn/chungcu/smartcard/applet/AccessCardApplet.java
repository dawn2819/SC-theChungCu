package vn.chungcu.smartcard.applet;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.CryptoException;
import javacard.security.ECPublicKey;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.MessageDigest;
import javacard.security.RSAPrivateCrtKey;
import javacard.security.RSAPublicKey;
import javacard.security.RandomData;
import javacard.security.Signature;

/**
 * Applet thẻ ra vào chung cư, giao thức v1 theo docs/giaoTiepThe.md.
 *
 * <p>Cá nhân hóa qua tham số cài đặt (applet data):
 * {@code độ dài mã thẻ (1) || mã thẻ ASCII || điểm công khai quản trị SEC1 (65) || PIN ban đầu (6)}.
 * Cài không có tham số thì thẻ ở trạng thái "mới".
 *
 * <p>Thẻ tự sinh cặp khóa RSA-1024 khi cá nhân hóa; khóa bí mật không bao giờ rời thẻ. Lượt quẹt và
 * biên nhận mở khóa được ký bằng RSA-SHA256 (PKCS#1 v1.5).
 *
 * <p>PIN không được lưu nguyên văn: thẻ chỉ giữ {@code SHA-256(bí mật thẻ || salt || PIN)}, salt ngẫu nhiên
 * đổi mỗi lần đổi PIN. Đọc trộm bộ nhớ bền cũng không ra PIN.
 *
 * <p>Hồ sơ được lưu trong hai khe. Mỗi khe gồm băm PIN, salt và bản ghi AES-GCM. Đổi PIN hay ghi hồ sơ
 * luôn ghi vào khe dự phòng rồi mới đổi byte {@code activeSlot}; phép ghi một byte trên thẻ là
 * nguyên tử nên rút thẻ giữa chừng vẫn còn nguyên trạng thái trước hoặc sau.
 */
public class AccessCardApplet extends Applet {

    // ------------------------------------------------------------------ Lệnh
    static final byte CLA_APP = (byte) 0x80;
    static final byte INS_GET_INFO = (byte) 0x10;
    static final byte INS_GET_PUBLIC_KEY = (byte) 0x11;
    static final byte INS_VERIFY_PIN = (byte) 0x20;
    static final byte INS_CHANGE_PIN = (byte) 0x21;
    static final byte INS_READ_PROFILE = (byte) 0x30;
    static final byte INS_WRITE_PROFILE = (byte) 0x31;
    static final byte INS_SIGN_ACCESS = (byte) 0x40;
    static final byte INS_UNBLOCK_PIN = (byte) 0x50;

    /** Mục đích của quyền do VERIFY_PIN cấp (giá trị P1). */
    static final byte PURPOSE_NONE = 0;
    static final byte PURPOSE_SIGN = 1;
    static final byte PURPOSE_READ = 2;
    static final byte PURPOSE_WRITE = 3;
    static final byte PURPOSE_CHANGE_PIN = 4;

    // ------------------------------------------------------------------ Mã trạng thái
    static final short SW_PIN_TRIES_BASE = (short) 0x63C0;
    static final short SW_PIN_BLOCKED = (short) 0x6983;
    /** Bản ghi hồ sơ không qua được kiểm tra tag. Không xảy ra khi thẻ hoạt động bình thường. */
    static final short SW_PROFILE_CORRUPTED = (short) 0x6984;

    // ------------------------------------------------------------------ Cấu hình
    static final byte VERSION = 0x01;
    static final short PIN_LENGTH = 6;
    static final byte PIN_TRY_LIMIT = 3;
    /** Số vòng PBKDF2 của cấu hình demo. Đo lại trên thẻ thật trước khi chốt. */
    static final short PBKDF2_ITERATIONS = 10000;

    static final short MAX_ID_LENGTH = 32;
    static final short SECRET_LENGTH = 32;
    static final short SALT_LENGTH = 16;
    static final short IV_PREFIX_LENGTH = 4;
    static final short IV_COUNTER_LENGTH = 8;
    static final short PROFILE_MAX = 185;
    static final short RECORD_MAX = (short) (ProfileCrypto.IV_LENGTH + PROFILE_MAX + ProfileCrypto.TAG_LENGTH);
    /** Chữ ký ECDSA DER của ban quản lý trong lệnh mở khóa. */
    static final short DER_SIGNATURE_MAX = 72;
    /** Khóa RSA của thẻ và độ dài chữ ký RSA (bằng độ dài modulus). */
    static final short RSA_BITS = KeyBuilder.LENGTH_RSA_1024;
    static final short RSA_SIGNATURE_LENGTH = (short) (RSA_BITS / 8);
    static final short UUID_LENGTH = 36;
    static final short NONCE_LENGTH = 43;
    static final short SEQUENCE_LENGTH = 4;
    static final short MAX_SEQUENCE_DIGITS = 10;

    /** Giới hạn byte của maCD, maphong, hoten, sdt, biensoxe. */
    private static final byte[] FIELD_MAX = {32, 16, 96, 20, 16};
    private static final short FIELD_COUNT = 5;
    private static final short REQUIRED_FIELDS = 4;

    private static final byte SEP = (byte) '|';
    private static final byte[] PREFIX_SWIPE = {'S', 'C', '1', '|'};
    private static final byte[] PREFIX_UNBLOCK = {'S', 'C', '1', '-', 'U', 'N', 'B', 'L', 'O', 'C', 'K', '|'};
    private static final byte[] PREFIX_ACK = {'S', 'C', '1', '-', 'A', 'C', 'K', '|'};
    private static final byte[] PREFIX_AAD = {'S', 'C', '1', '-', 'P', 'R', 'O', 'F', 'I', 'L', 'E', '|'};
    private static final byte[] SUFFIX_SUCCEEDED = {'|', 'S', 'U', 'C', 'C', 'E', 'E', 'D', 'E', 'D'};
    private static final byte[] DIRECTION_IN = {'I', 'N'};
    private static final byte[] DIRECTION_OUT = {'O', 'U', 'T'};

    private static final byte OUTCOME_SUCCEEDED = 0x01;

    // ------------------------------------------------------------------ Trạng thái bền
    private boolean provisioned;
    private final byte[] cardId;
    private byte cardIdLength;
    private final byte[] deviceSecret;
    private final byte[] ivPrefix;
    private final byte[] ivCounter;
    private byte triesRemaining;

    private byte activeSlot;
    private final byte[] slotPinHash;       // 2 x 32: SHA-256(deviceSecret || salt || PIN)
    private final byte[] slotSalt;          // 2 x 16
    private final byte[] slotRecord;        // 2 x (IV || bản mã || tag)
    private final short[] slotRecordLength; // 0 = chưa có hồ sơ

    private final KeyPair cardKeyPair;
    private final RSAPrivateCrtKey cardPrivateKey;
    private final RSAPublicKey cardPublicKey;
    private final ECPublicKey adminPublicKey;

    private final byte[] lastUnblockSequence;
    private final byte[] lastUnblockHash;
    private final byte[] lastReceipt;       // kết quả (1) || chữ ký RSA
    private short lastReceiptLength;        // 0 = chưa xử lý lệnh mở khóa nào

    // ------------------------------------------------------------------ Trạng thái tạm (RAM)
    private final byte[] session;           // [0] = mục đích của quyền một lần
    private final byte[] scratch;
    private final byte[] record;
    private final byte[] aad;
    private final byte[] iv;
    private final byte[] sequence;
    private final byte[] digest;
    private final short[] fields;           // vị trí các trường của lệnh mở khóa
    private final AESKey profileKey;
    private final ProfileCrypto crypto;
    private final Signature ecdsa;          // xác minh lệnh của ban quản lý
    private final Signature rsa;            // thẻ ký lượt quẹt và biên nhận
    private final MessageDigest pinDigest;
    private final RandomData random;

    private static final short F_REQUEST = 0;
    private static final short F_GATE = 1;
    private static final short F_GATE_LEN = 2;
    private static final short F_SEQ = 3;
    private static final short F_SEQ_LEN = 4;

    protected AccessCardApplet(byte[] bArray, short bOffset, byte bLength) {
        cardId = new byte[MAX_ID_LENGTH];
        deviceSecret = new byte[SECRET_LENGTH];
        ivPrefix = new byte[IV_PREFIX_LENGTH];
        ivCounter = new byte[IV_COUNTER_LENGTH];
        slotPinHash = new byte[(short) (2 * ProfileCrypto.HASH_LENGTH)];
        slotSalt = new byte[(short) (2 * SALT_LENGTH)];
        slotRecord = new byte[(short) (2 * RECORD_MAX)];
        slotRecordLength = new short[2];
        lastUnblockSequence = new byte[SEQUENCE_LENGTH];
        lastUnblockHash = new byte[ProfileCrypto.HASH_LENGTH];
        lastReceipt = new byte[(short) (1 + RSA_SIGNATURE_LENGTH)];

        cardKeyPair = new KeyPair(KeyPair.ALG_RSA_CRT, RSA_BITS);
        cardPrivateKey = (RSAPrivateCrtKey) cardKeyPair.getPrivate();
        cardPublicKey = (RSAPublicKey) cardKeyPair.getPublic();
        adminPublicKey = (ECPublicKey) KeyBuilder.buildKey(
                KeyBuilder.TYPE_EC_FP_PUBLIC, KeyBuilder.LENGTH_EC_FP_256, false);
        P256.setParams(adminPublicKey);

        session = JCSystem.makeTransientByteArray((short) 1, JCSystem.CLEAR_ON_DESELECT);
        scratch = JCSystem.makeTransientByteArray((short) 256, JCSystem.CLEAR_ON_DESELECT);
        record = JCSystem.makeTransientByteArray(RECORD_MAX, JCSystem.CLEAR_ON_DESELECT);
        aad = JCSystem.makeTransientByteArray((short) (PREFIX_AAD.length + MAX_ID_LENGTH), JCSystem.CLEAR_ON_DESELECT);
        iv = JCSystem.makeTransientByteArray(ProfileCrypto.IV_LENGTH, JCSystem.CLEAR_ON_DESELECT);
        sequence = JCSystem.makeTransientByteArray(SEQUENCE_LENGTH, JCSystem.CLEAR_ON_DESELECT);
        digest = JCSystem.makeTransientByteArray(ProfileCrypto.HASH_LENGTH, JCSystem.CLEAR_ON_DESELECT);
        fields = JCSystem.makeTransientShortArray((short) 5, JCSystem.CLEAR_ON_DESELECT);
        profileKey = (AESKey) KeyBuilder.buildKey(
                KeyBuilder.TYPE_AES_TRANSIENT_DESELECT, KeyBuilder.LENGTH_AES_128, false);
        crypto = new ProfileCrypto();
        ecdsa = Signature.getInstance(Signature.ALG_ECDSA_SHA_256, false);
        rsa = Signature.getInstance(Signature.ALG_RSA_SHA_256_PKCS1, false);
        pinDigest = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        random = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);

        short dataOff = findAppletData(bArray, bOffset, bLength);
        if (dataOff >= 0) {
            personalize(bArray, dataOff, (short) (bArray[(short) (dataOff - 1)] & 0xFF));
        }
    }

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        AccessCardApplet applet = new AccessCardApplet(bArray, bOffset, bLength);
        if (bLength > 0 && bArray[bOffset] > 0) {
            applet.register(bArray, (short) (bOffset + 1), bArray[bOffset]);
        } else {
            applet.register();
        }
    }

    /**
     * Tìm phần applet data trong tham số cài đặt chuẩn {@code Li AID | Lc control | La data}.
     *
     * @return vị trí byte đầu của applet data, hoặc -1 nếu không có.
     */
    private static short findAppletData(byte[] b, short off, byte length) {
        short end = (short) (off + (length & 0xFF));
        if (length == 0) {
            return -1;
        }
        short p = (short) (off + 1 + (b[off] & 0xFF));          // bỏ AID
        if (p >= end) {
            return -1;
        }
        p = (short) (p + 1 + (b[p] & 0xFF));                     // bỏ control info
        if (p >= end) {
            return -1;
        }
        short dataLen = (short) (b[p] & 0xFF);
        p++;
        if (dataLen == 0) {
            return -1;
        }
        if ((short) (p + dataLen) > end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        return p;
    }

    private void personalize(byte[] b, short off, short len) {
        short idLen = (short) (b[off] & 0xFF);
        if (idLen < 1 || idLen > MAX_ID_LENGTH
                || len != (short) (1 + idLen + P256.POINT_LENGTH + PIN_LENGTH)
                || !isIdentifier(b, (short) (off + 1), idLen)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short keyOff = (short) (off + 1 + idLen);
        short pinOff = (short) (keyOff + P256.POINT_LENGTH);
        if (b[keyOff] != 0x04 || !isPin(b, pinOff)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        try {
            adminPublicKey.setW(b, keyOff, P256.POINT_LENGTH);
        } catch (CryptoException e) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        Util.arrayCopy(b, (short) (off + 1), cardId, (short) 0, idLen);
        cardIdLength = (byte) idLen;
        random.generateData(deviceSecret, (short) 0, SECRET_LENGTH);
        random.generateData(ivPrefix, (short) 0, IV_PREFIX_LENGTH);
        random.generateData(slotSalt, (short) 0, SALT_LENGTH);
        hashPin(b, pinOff, (byte) 0, slotPinHash, (short) 0);
        cardKeyPair.genKeyPair();

        activeSlot = 0;
        triesRemaining = PIN_TRY_LIMIT;
        provisioned = true;
    }

    // ------------------------------------------------------------------ Vòng đời phiên

    public boolean select() {
        endSession();
        return true;
    }

    public void deselect() {
        endSession();
    }

    /** Xóa quyền một lần, khóa AES tạm và mọi dữ liệu rõ trong RAM. */
    private void endSession() {
        session[0] = PURPOSE_NONE;
        profileKey.clearKey();
        crypto.wipe();
        Util.arrayFillNonAtomic(scratch, (short) 0, (short) scratch.length, (byte) 0);
        Util.arrayFillNonAtomic(record, (short) 0, RECORD_MAX, (byte) 0);
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        byte[] buf = apdu.getBuffer();
        // Mọi lệnh đều tiêu thụ quyền cũ, kể cả khi lệnh lỗi. Chỉ VERIFY_PIN thành công mới cấp lại.
        byte granted = session[0];
        session[0] = PURPOSE_NONE;
        try {
            if (buf[ISO7816.OFFSET_CLA] != CLA_APP) {
                ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
            }
            if (buf[ISO7816.OFFSET_P2] != 0) {
                ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
            }
            switch (buf[ISO7816.OFFSET_INS]) {
                case INS_GET_INFO:
                    getInfo(apdu);
                    break;
                case INS_GET_PUBLIC_KEY:
                    getPublicKey(apdu);
                    break;
                case INS_VERIFY_PIN:
                    verifyPin(apdu);
                    break;
                case INS_CHANGE_PIN:
                    changePin(apdu, granted);
                    break;
                case INS_READ_PROFILE:
                    readProfile(apdu, granted);
                    break;
                case INS_WRITE_PROFILE:
                    writeProfile(apdu, granted);
                    break;
                case INS_SIGN_ACCESS:
                    signAccess(apdu, granted);
                    break;
                case INS_UNBLOCK_PIN:
                    unblockPin(apdu);
                    break;
                default:
                    ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
            }
        } catch (CryptoException e) {
            ISOException.throwIt(ISO7816.SW_UNKNOWN);
        } finally {
            if (session[0] == PURPOSE_NONE) {
                endSession();
            }
        }
    }

    // ------------------------------------------------------------------ INS 10, 11

    private void getInfo(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        requireP1Zero(buf);
        buf[0] = VERSION;
        if (!provisioned) {
            buf[1] = 0;
            buf[2] = 0;
            buf[3] = 0;
            apdu.setOutgoingAndSend((short) 0, (short) 4);
            return;
        }
        buf[1] = 1;
        buf[2] = triesRemaining;
        buf[3] = cardIdLength;
        Util.arrayCopyNonAtomic(cardId, (short) 0, buf, (short) 4, cardIdLength);
        apdu.setOutgoingAndSend((short) 0, (short) (4 + cardIdLength));
    }

    private void getPublicKey(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        requireP1Zero(buf);
        requireProvisioned();
        // độ dài modulus (2) || modulus || số mũ công khai
        short modLen = cardPublicKey.getModulus(buf, (short) 2);
        Util.setShort(buf, (short) 0, modLen);
        short expLen = cardPublicKey.getExponent(buf, (short) (2 + modLen));
        apdu.setOutgoingAndSend((short) 0, (short) (2 + modLen + expLen));
    }

    // ------------------------------------------------------------------ INS 20, 21

    private void verifyPin(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        byte purpose = buf[ISO7816.OFFSET_P1];
        if (purpose < PURPOSE_SIGN || purpose > PURPOSE_CHANGE_PIN) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        requireProvisioned();
        if (receive(apdu) != PIN_LENGTH) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (!isPin(buf, ISO7816.OFFSET_CDATA)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        if (triesRemaining == 0) {
            ISOException.throwIt(SW_PIN_BLOCKED);
        }
        // Ghi bền lượt giảm trước khi so sánh: rút thẻ lúc này vẫn mất một lượt.
        triesRemaining = (byte) (triesRemaining - 1);
        hashPin(buf, ISO7816.OFFSET_CDATA, activeSlot, digest, (short) 0);
        if (!constantTimeEquals(digest, (short) 0, slotPinHash,
                (short) (activeSlot * ProfileCrypto.HASH_LENGTH), ProfileCrypto.HASH_LENGTH)) {
            if (triesRemaining == 0) {
                ISOException.throwIt(SW_PIN_BLOCKED);
            }
            ISOException.throwIt((short) (SW_PIN_TRIES_BASE | triesRemaining));
        }
        triesRemaining = PIN_TRY_LIMIT;

        if (purpose != PURPOSE_SIGN) {
            deriveKey(buf, ISO7816.OFFSET_CDATA, activeSlot);
        }
        session[0] = purpose;
    }

    private void changePin(APDU apdu, byte granted) {
        byte[] buf = apdu.getBuffer();
        requireP1Zero(buf);
        requireProvisioned();
        requirePermission(granted, PURPOSE_CHANGE_PIN);
        if (receive(apdu) != PIN_LENGTH) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (!isPin(buf, ISO7816.OFFSET_CDATA)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        byte active = activeSlot;
        byte spare = (byte) (1 - active);

        short plainLength = 0;
        if (slotRecordLength[active] > 0) {
            plainLength = decryptRecord(active, scratch, (short) 0);   // khóa cũ trong RAM
        }

        // Chuẩn bị khe dự phòng: salt mới, băm PIN mới, bản ghi mã hóa bằng khóa mới.
        random.generateData(slotSalt, (short) (spare * SALT_LENGTH), SALT_LENGTH);
        hashPin(buf, ISO7816.OFFSET_CDATA, spare, slotPinHash, (short) (spare * ProfileCrypto.HASH_LENGTH));
        deriveKey(buf, ISO7816.OFFSET_CDATA, spare);
        if (plainLength > 0) {
            encryptRecord(spare, scratch, (short) 0, plainLength);
        } else {
            slotRecordLength[spare] = 0;
        }

        activeSlot = spare;   // điểm chuyển nguyên tử
    }

    // ------------------------------------------------------------------ INS 30, 31

    private void readProfile(APDU apdu, byte granted) {
        byte[] buf = apdu.getBuffer();
        requireP1Zero(buf);
        requireProvisioned();
        requirePermission(granted, PURPOSE_READ);
        if (slotRecordLength[activeSlot] == 0) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        short len = decryptRecord(activeSlot, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, len);
    }

    private void writeProfile(APDU apdu, byte granted) {
        byte[] buf = apdu.getBuffer();
        requireP1Zero(buf);
        requireProvisioned();
        requirePermission(granted, PURPOSE_WRITE);
        short len = receive(apdu);
        if (len == 0 || len > PROFILE_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (!isValidProfile(buf, ISO7816.OFFSET_CDATA, len)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        byte active = activeSlot;
        byte spare = (byte) (1 - active);
        Util.arrayCopyNonAtomic(slotPinHash, (short) (active * ProfileCrypto.HASH_LENGTH),
                slotPinHash, (short) (spare * ProfileCrypto.HASH_LENGTH), ProfileCrypto.HASH_LENGTH);
        Util.arrayCopyNonAtomic(slotSalt, (short) (active * SALT_LENGTH), slotSalt, (short) (spare * SALT_LENGTH), SALT_LENGTH);
        encryptRecord(spare, buf, ISO7816.OFFSET_CDATA, len);
        activeSlot = spare;   // điểm chuyển nguyên tử
    }

    // ------------------------------------------------------------------ INS 40

    private void signAccess(APDU apdu, byte granted) {
        byte[] buf = apdu.getBuffer();
        requireP1Zero(buf);
        requireProvisioned();
        requirePermission(granted, PURPOSE_SIGN);
        short len = receive(apdu);
        if (!isValidSwipe(buf, ISO7816.OFFSET_CDATA, len)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        rsa.init(cardPrivateKey, Signature.MODE_SIGN);
        short sigLen = rsa.sign(buf, ISO7816.OFFSET_CDATA, len, scratch, (short) 0);
        Util.arrayCopyNonAtomic(scratch, (short) 0, buf, (short) 0, sigLen);
        apdu.setOutgoingAndSend((short) 0, sigLen);
    }

    // ------------------------------------------------------------------ INS 50

    private void unblockPin(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        requireP1Zero(buf);
        requireProvisioned();
        short lc = receive(apdu);
        if (lc < 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short msgLen = (short) (buf[ISO7816.OFFSET_CDATA] & 0xFF);
        short msgOff = (short) (ISO7816.OFFSET_CDATA + 1);
        short sigOff = (short) (msgOff + msgLen);
        short sigLen = (short) (lc - 1 - msgLen);
        if (msgLen == 0 || sigLen < 8 || sigLen > DER_SIGNATURE_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (buf[sigOff] != 0x30 || !parseUnblock(buf, msgOff, msgLen)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        boolean valid = false;
        try {
            ecdsa.init(adminPublicKey, Signature.MODE_VERIFY);
            valid = ecdsa.verify(buf, msgOff, msgLen, buf, sigOff, sigLen);
        } catch (CryptoException e) {
            valid = false;
        }
        if (!valid) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }

        crypto.sha256(buf, msgOff, msgLen, digest, (short) 0);
        if (lastReceiptLength > 0
                && constantTimeEquals(digest, (short) 0, lastUnblockHash, (short) 0, ProfileCrypto.HASH_LENGTH)) {
            sendReceipt(apdu);   // gửi lại đúng lệnh cuối: trả biên nhận đã lưu
            return;
        }
        if (compareUnsigned(sequence, lastUnblockSequence, SEQUENCE_LENGTH) <= 0) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }

        // SC1-ACK|requestId|cardId|targetGateId|sequence|SUCCEEDED
        short p = Util.arrayCopyNonAtomic(PREFIX_ACK, (short) 0, scratch, (short) 0, (short) PREFIX_ACK.length);
        p = Util.arrayCopyNonAtomic(buf, fields[F_REQUEST], scratch, p, UUID_LENGTH);
        scratch[p++] = SEP;
        p = Util.arrayCopyNonAtomic(cardId, (short) 0, scratch, p, cardIdLength);
        scratch[p++] = SEP;
        p = Util.arrayCopyNonAtomic(buf, fields[F_GATE], scratch, p, fields[F_GATE_LEN]);
        scratch[p++] = SEP;
        p = Util.arrayCopyNonAtomic(buf, fields[F_SEQ], scratch, p, fields[F_SEQ_LEN]);
        p = Util.arrayCopyNonAtomic(SUFFIX_SUCCEEDED, (short) 0, scratch, p, (short) SUFFIX_SUCCEEDED.length);

        record[0] = OUTCOME_SUCCEEDED;
        rsa.init(cardPrivateKey, Signature.MODE_SIGN);
        short receiptSigLen = rsa.sign(scratch, (short) 0, p, record, (short) 1);

        JCSystem.beginTransaction();
        triesRemaining = PIN_TRY_LIMIT;
        Util.arrayCopy(sequence, (short) 0, lastUnblockSequence, (short) 0, SEQUENCE_LENGTH);
        Util.arrayCopy(digest, (short) 0, lastUnblockHash, (short) 0, ProfileCrypto.HASH_LENGTH);
        Util.arrayCopy(record, (short) 0, lastReceipt, (short) 0, (short) (1 + receiptSigLen));
        lastReceiptLength = (short) (1 + receiptSigLen);
        JCSystem.commitTransaction();

        sendReceipt(apdu);
    }

    private void sendReceipt(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        Util.arrayCopyNonAtomic(lastReceipt, (short) 0, buf, (short) 0, lastReceiptLength);
        apdu.setOutgoingAndSend((short) 0, lastReceiptLength);
    }

    /**
     * Kiểm tra {@code SC1-UNBLOCK|requestId|cardId|targetGateId|sequence}, mã thẻ phải là của thẻ này.
     * Ghi vị trí các trường vào {@link #fields} và số thứ tự vào {@link #sequence}.
     */
    private boolean parseUnblock(byte[] b, short off, short len) {
        short end = (short) (off + len);
        short p = off;
        if (len < PREFIX_UNBLOCK.length
                || Util.arrayCompare(b, p, PREFIX_UNBLOCK, (short) 0, (short) PREFIX_UNBLOCK.length) != 0) {
            return false;
        }
        p += PREFIX_UNBLOCK.length;
        if (!isUuid(b, p, end)) {
            return false;
        }
        fields[F_REQUEST] = p;
        p += UUID_LENGTH;
        if (!expectSeparator(b, p, end)) {
            return false;
        }
        p++;
        if (!matchesCardId(b, p, end)) {
            return false;
        }
        p += cardIdLength;
        if (!expectSeparator(b, p, end)) {
            return false;
        }
        p++;
        short gateLen = identifierLength(b, p, end);
        if (gateLen < 1 || !expectSeparator(b, (short) (p + gateLen), end)) {
            return false;
        }
        fields[F_GATE] = p;
        fields[F_GATE_LEN] = gateLen;
        p += (short) (gateLen + 1);
        fields[F_SEQ] = p;
        fields[F_SEQ_LEN] = (short) (end - p);
        return parseSequence(b, p, (short) (end - p));
    }

    /** Số thập phân 1..4294967295, không có số 0 đầu, ghi vào {@link #sequence} dạng big-endian. */
    private boolean parseSequence(byte[] b, short off, short len) {
        if (len < 1 || len > MAX_SEQUENCE_DIGITS || b[off] == '0') {
            return false;
        }
        Util.arrayFillNonAtomic(sequence, (short) 0, SEQUENCE_LENGTH, (byte) 0);
        for (short i = 0; i < len; i++) {
            byte c = b[(short) (off + i)];
            if (c < '0' || c > '9') {
                return false;
            }
            short carry = (short) (c - '0');
            for (short j = (short) (SEQUENCE_LENGTH - 1); j >= 0; j--) {
                short value = (short) ((short) ((sequence[j] & 0xFF) * 10) + carry);
                sequence[j] = (byte) value;
                carry = (short) ((value >> 8) & 0xFF);
            }
            if (carry != 0) {
                return false;   // vượt 4294967295
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ Băm PIN

    /**
     * {@code SHA-256(bí mật thẻ || salt của khe || PIN)}. Bí mật thẻ khiến bảng tra sẵn vô dụng kể cả khi
     * lộ salt; salt đổi theo mỗi lần đổi PIN nên cùng một PIN cũng ra băm khác.
     */
    private void hashPin(byte[] pin, short pinOff, byte slot, byte[] out, short outOff) {
        pinDigest.reset();
        pinDigest.update(deviceSecret, (short) 0, SECRET_LENGTH);
        pinDigest.update(slotSalt, (short) (slot * SALT_LENGTH), SALT_LENGTH);
        pinDigest.doFinal(pin, pinOff, PIN_LENGTH, out, outOff);
    }

    // ------------------------------------------------------------------ Hồ sơ mã hóa

    private void deriveKey(byte[] pin, short pinOff, byte slot) {
        crypto.deriveProfileKey(deviceSecret, (short) 0, SECRET_LENGTH,
                pin, pinOff, PIN_LENGTH,
                slotSalt, (short) (slot * SALT_LENGTH), SALT_LENGTH,
                PBKDF2_ITERATIONS, profileKey);
    }

    private short buildAad() {
        short p = Util.arrayCopyNonAtomic(PREFIX_AAD, (short) 0, aad, (short) 0, (short) PREFIX_AAD.length);
        return Util.arrayCopyNonAtomic(cardId, (short) 0, aad, p, cardIdLength);
    }

    /** Giải mã bản ghi của khe {@code slot} bằng khóa đang có trong RAM. */
    private short decryptRecord(byte slot, byte[] out, short outOff) {
        short recOff = (short) (slot * RECORD_MAX);
        short cipherLen = (short) (slotRecordLength[slot] - ProfileCrypto.IV_LENGTH - ProfileCrypto.TAG_LENGTH);
        short aadLen = buildAad();
        if (!crypto.gcmDecrypt(profileKey, slotRecord, recOff, aad, (short) 0, aadLen,
                slotRecord, (short) (recOff + ProfileCrypto.IV_LENGTH), cipherLen, out, outOff)) {
            ISOException.throwIt(SW_PROFILE_CORRUPTED);
        }
        return cipherLen;
    }

    /** Mã hóa hồ sơ vào khe {@code slot} (khe này chưa được dùng). */
    private void encryptRecord(byte slot, byte[] in, short inOff, short len) {
        reserveIv();
        short aadLen = buildAad();
        Util.arrayCopyNonAtomic(iv, (short) 0, record, (short) 0, ProfileCrypto.IV_LENGTH);
        crypto.gcmEncrypt(profileKey, iv, (short) 0, aad, (short) 0, aadLen,
                in, inOff, len, record, ProfileCrypto.IV_LENGTH);
        short total = (short) (ProfileCrypto.IV_LENGTH + len + ProfileCrypto.TAG_LENGTH);
        Util.arrayCopyNonAtomic(record, (short) 0, slotRecord, (short) (slot * RECORD_MAX), total);
        slotRecordLength[slot] = total;
    }

    /**
     * IV = tiền tố ngẫu nhiên 4 byte || bộ đếm 8 byte. Bộ đếm mới được ghi bền trước khi mã hóa,
     * nên một giá trị không bao giờ được dùng hai lần kể cả khi lần ghi bị gián đoạn.
     */
    private void reserveIv() {
        Util.arrayCopyNonAtomic(ivCounter, (short) 0, iv, IV_PREFIX_LENGTH, IV_COUNTER_LENGTH);
        short i = (short) (ProfileCrypto.IV_LENGTH - 1);
        for (; i >= IV_PREFIX_LENGTH; i--) {
            iv[i]++;
            if (iv[i] != 0) {
                break;
            }
        }
        if (i < IV_PREFIX_LENGTH) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);   // hết miền đếm: cấp lại thẻ
        }
        Util.arrayCopy(iv, IV_PREFIX_LENGTH, ivCounter, (short) 0, IV_COUNTER_LENGTH);
        Util.arrayCopyNonAtomic(ivPrefix, (short) 0, iv, (short) 0, IV_PREFIX_LENGTH);
    }

    /** Đúng 5 trường độ dài-giá trị, UTF-8 hợp lệ, trong giới hạn, 4 trường đầu khác rỗng. */
    private static boolean isValidProfile(byte[] b, short off, short len) {
        short end = (short) (off + len);
        short p = off;
        for (short i = 0; i < FIELD_COUNT; i++) {
            if (p >= end) {
                return false;
            }
            short fieldLen = (short) (b[p] & 0xFF);
            p++;
            if (fieldLen > FIELD_MAX[i] || (i < REQUIRED_FIELDS && fieldLen == 0)
                    || (short) (p + fieldLen) > end
                    || !isUtf8(b, p, fieldLen)) {
                return false;
            }
            p += fieldLen;
        }
        return p == end;
    }

    /** UTF-8 chuẩn (RFC 3629): không mã hóa thừa, không surrogate, không ký tự điều khiển C0/DEL. */
    private static boolean isUtf8(byte[] b, short off, short len) {
        short end = (short) (off + len);
        short p = off;
        while (p < end) {
            short c = (short) (b[p] & 0xFF);
            short extra;
            short lo = 0x80;
            short hi = 0xBF;
            if (c < 0x80) {
                if (c < 0x20 || c == 0x7F) {
                    return false;
                }
                p++;
                continue;
            } else if (c >= 0xC2 && c <= 0xDF) {
                extra = 1;
            } else if (c == 0xE0) {
                extra = 2;
                lo = 0xA0;
            } else if ((c >= 0xE1 && c <= 0xEC) || c == 0xEE || c == 0xEF) {
                extra = 2;
            } else if (c == 0xED) {
                extra = 2;
                hi = 0x9F;
            } else if (c == 0xF0) {
                extra = 3;
                lo = 0x90;
            } else if (c >= 0xF1 && c <= 0xF3) {
                extra = 3;
            } else if (c == 0xF4) {
                extra = 3;
                hi = 0x8F;
            } else {
                return false;
            }
            if ((short) (p + extra) >= end) {
                return false;
            }
            for (short k = 1; k <= extra; k++) {
                short cc = (short) (b[(short) (p + k)] & 0xFF);
                if (k == 1) {
                    if (cc < lo || cc > hi) {
                        return false;
                    }
                } else if (cc < 0x80 || cc > 0xBF) {
                    return false;
                }
            }
            p += (short) (extra + 1);
        }
        return true;
    }

    // ------------------------------------------------------------------ Thông điệp lượt quẹt

    /** {@code SC1|challengeId|nonce|cardId|gateId|IN|OUT}, mã thẻ phải là của thẻ này. */
    private boolean isValidSwipe(byte[] b, short off, short len) {
        short end = (short) (off + len);
        short p = off;
        if (len < PREFIX_SWIPE.length
                || Util.arrayCompare(b, p, PREFIX_SWIPE, (short) 0, (short) PREFIX_SWIPE.length) != 0) {
            return false;
        }
        p += PREFIX_SWIPE.length;
        if (!isUuid(b, p, end)) {
            return false;
        }
        p += UUID_LENGTH;
        if (!expectSeparator(b, p, end)) {
            return false;
        }
        p++;
        if ((short) (p + NONCE_LENGTH) > end) {
            return false;
        }
        for (short i = 0; i < NONCE_LENGTH; i++) {
            if (!isBase64Url(b[(short) (p + i)])) {
                return false;
            }
        }
        p += NONCE_LENGTH;
        if (!expectSeparator(b, p, end)) {
            return false;
        }
        p++;
        if (!matchesCardId(b, p, end)) {
            return false;
        }
        p += cardIdLength;
        if (!expectSeparator(b, p, end)) {
            return false;
        }
        p++;
        short gateLen = identifierLength(b, p, end);
        if (gateLen < 1 || !expectSeparator(b, (short) (p + gateLen), end)) {
            return false;
        }
        p += (short) (gateLen + 1);
        short rest = (short) (end - p);
        if (rest == DIRECTION_IN.length) {
            return Util.arrayCompare(b, p, DIRECTION_IN, (short) 0, rest) == 0;
        }
        if (rest == DIRECTION_OUT.length) {
            return Util.arrayCompare(b, p, DIRECTION_OUT, (short) 0, rest) == 0;
        }
        return false;
    }

    // ------------------------------------------------------------------ Tiện ích

    private short receive(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        short lc = (short) (buf[ISO7816.OFFSET_LC] & 0xFF);
        short read = apdu.setIncomingAndReceive();
        if (read != lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        return lc;
    }

    private static void requireP1Zero(byte[] buf) {
        if (buf[ISO7816.OFFSET_P1] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
    }

    private void requireProvisioned() {
        if (!provisioned) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
    }

    private static void requirePermission(byte granted, byte purpose) {
        if (granted != purpose) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
    }

    private boolean matchesCardId(byte[] b, short p, short end) {
        return (short) (p + cardIdLength) <= end
                && Util.arrayCompare(b, p, cardId, (short) 0, cardIdLength) == 0;
    }

    private static boolean expectSeparator(byte[] b, short p, short end) {
        return p < end && b[p] == SEP;
    }

    /** Độ dài mã định danh (1–32 ký tự chữ, số, '_' hoặc '-') bắt đầu tại {@code p}, 0 nếu sai. */
    private static short identifierLength(byte[] b, short p, short end) {
        short n = 0;
        while ((short) (p + n) < end && b[(short) (p + n)] != SEP) {
            if (!isIdentifierChar(b[(short) (p + n)]) || n >= MAX_ID_LENGTH) {
                return 0;
            }
            n++;
        }
        return n;
    }

    private static boolean isIdentifier(byte[] b, short off, short len) {
        for (short i = 0; i < len; i++) {
            if (!isIdentifierChar(b[(short) (off + i)])) {
                return false;
            }
        }
        return true;
    }

    private static boolean isIdentifierChar(byte c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-';
    }

    private static boolean isBase64Url(byte c) {
        return isIdentifierChar(c);   // A-Z a-z 0-9 - _
    }

    /** UUID chữ thường có gạch nối: 8-4-4-4-12. */
    private static boolean isUuid(byte[] b, short p, short end) {
        if ((short) (p + UUID_LENGTH) > end) {
            return false;
        }
        for (short i = 0; i < UUID_LENGTH; i++) {
            byte c = b[(short) (p + i)];
            if (i == 8 || i == 13 || i == 18 || i == 23) {
                if (c != '-') {
                    return false;
                }
            } else if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isPin(byte[] b, short off) {
        for (short i = 0; i < PIN_LENGTH; i++) {
            byte c = b[(short) (off + i)];
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static boolean constantTimeEquals(byte[] a, short aOff, byte[] b, short bOff, short len) {
        byte diff = 0;
        for (short i = 0; i < len; i++) {
            diff |= (byte) (a[(short) (aOff + i)] ^ b[(short) (bOff + i)]);
        }
        return diff == 0;
    }

    private static short compareUnsigned(byte[] a, byte[] b, short len) {
        for (short i = 0; i < len; i++) {
            short x = (short) (a[i] & 0xFF);
            short y = (short) (b[i] & 0xFF);
            if (x != y) {
                return x < y ? (short) -1 : (short) 1;
            }
        }
        return 0;
    }
}
