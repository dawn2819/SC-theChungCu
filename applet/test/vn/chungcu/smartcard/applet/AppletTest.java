package vn.chungcu.smartcard.applet;

import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import javacard.framework.AID;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import vn.chungcu.smartcard.sim.SimulatedCard;

/**
 * Bộ kiểm thử applet trên jCardSim. Chạy: {@code test.bat} (hoặc xem README).
 * Mỗi ca in ĐẠT/LỖI; thoát mã 1 nếu có ca lỗi.
 */
public final class AppletTest {

    static final String CARD_ID = "DEMO-CARD-01";
    static final String PIN = "123456";
    static final String NEW_PIN = "654321";
    static final String GATE = "GATE-01";

    private static final SecureRandom RNG = new SecureRandom();
    private static final KeyPair ADMIN = TestCard.newP256KeyPair();

    private int passed;
    private int failed;
    private String current;

    public static void main(String[] args) throws Exception {
        AppletTest t = new AppletTest();
        t.run();
        System.out.println();
        System.out.println("Tổng: " + t.passed + " đạt, " + t.failed + " lỗi");
        System.exit(t.failed == 0 ? 0 : 1);
    }

    private void run() throws Exception {
        newCard();
        getInfoAndPublicKey();
        signOncePerPin();
        twoSwipesNeedTwoPins();
        permissionIsSinglePurpose();
        permissionConsumedByAnyCommand();
        permissionClearedOnReselectAndRemoval();
        swipeMessageValidation();
        wrongPinCounterSurvivesRemoval();
        verifyPinFormat();
        profileWriteAndRead();
        profileValidation();
        acceptanceEditPlateChangePinReinsert();
        changePinWithoutProfile();
        changePinRejectsBadPin();
        pinStoredAsHash();
        unblockPin();
        unblockRejections();
        simulatedCardWithBackendKey();
        cryptoMatchesJdk();
        randomness();
        timing();
    }

    // ------------------------------------------------------------------ Ca kiểm thử

    /**
     * jCardSim gốc dùng bộ sinh số không có hạt giống: mọi thẻ trùng khóa và chữ ký dùng k = khóa riêng.
     * Ca này bắt lỗi đó nếu ai dùng jCardSim chưa vá (tools/patch).
     */
    private void randomness() {
        begin("Mỗi thẻ tự sinh cặp khóa RSA riêng (bắt lỗi bộ sinh số không hạt giống của jCardSim)");
        TestCard a = personalized();
        TestCard b = personalized();
        byte[] pa = a.send(0x11, 0, (byte[]) null).getData();
        byte[] pb = b.send(0x11, 0, (byte[]) null).getData();
        check("hai thẻ có khóa công khai khác nhau", !Arrays.equals(pa, pb));

        String payload = swipe(CARD_ID, GATE, "IN");
        a.verifyPin(1, PIN);
        byte[] s1 = a.send(0x40, 0, payload).getData();
        a.verifyPin(1, PIN);
        byte[] s2 = a.send(0x40, 0, payload).getData();
        // RSA PKCS#1 v1.5 là tất định: cùng khóa, cùng thông điệp thì cùng chữ ký.
        check("chữ ký RSA tất định, dài 128 byte", Arrays.equals(s1, s2) && s1.length == 128);
        check("hai thẻ có modulus khác nhau", !Arrays.equals(Arrays.copyOfRange(pa, 2, 130), Arrays.copyOfRange(pb, 2, 130)));
    }

    /** Soi bộ nhớ bền của thẻ: chỉ có băm SHA-256(bí mật thẻ || salt || PIN), không có PIN rõ. */
    private void pinStoredAsHash() throws Exception {
        begin("PIN lưu dạng băm có salt: không thấy PIN trong bộ nhớ thẻ, đổi PIN thì băm và salt đổi");
        TestCard card = personalized();
        byte[] hashes = ((byte[]) card.field("slotPinHash")).clone();
        byte[] salts = ((byte[]) card.field("slotSalt")).clone();
        byte[] secret = (byte[]) card.field("deviceSecret");
        byte active = (byte) card.field("activeSlot");
        check("không còn trường PIN rõ", !hasField("slotPin"));
        check("PIN không xuất hiện trong vùng băm", indexOf(hashes, ascii(PIN)) < 0);
        byte[] expect = java.security.MessageDigest.getInstance("SHA-256").digest(concat(secret,
                Arrays.copyOfRange(salts, active * 16, active * 16 + 16), ascii(PIN)));
        check("băm khớp SHA-256(bí mật || salt || PIN)",
                Arrays.equals(expect, Arrays.copyOfRange(hashes, active * 32, active * 32 + 32)));

        TestCard other = personalized();
        byte[] otherHash = (byte[]) other.field("slotPinHash");
        check("hai thẻ cùng PIN có băm khác nhau", !Arrays.equals(
                Arrays.copyOfRange(hashes, active * 32, active * 32 + 32), Arrays.copyOfRange(otherHash, 0, 32)));

        expectSw(card.verifyPin(4, PIN), 0x9000);
        expectSw(card.send(0x21, 0, "654321"), 0x9000);
        byte now = (byte) card.field("activeSlot");
        byte[] newHashes = (byte[]) card.field("slotPinHash");
        byte[] newSalts = (byte[]) card.field("slotSalt");
        check("đổi PIN tạo salt mới", !Arrays.equals(Arrays.copyOfRange(newSalts, now * 16, now * 16 + 16),
                Arrays.copyOfRange(salts, active * 16, active * 16 + 16)));
        check("PIN mới cũng không lưu rõ", indexOf(newHashes, ascii("654321")) < 0);
        expectSw(card.verifyPin(1, "654321"), 0x9000);
        expectSw(card.verifyPin(1, PIN), 0x63C2);
    }

    private static boolean hasField(String name) {
        try {
            AccessCardApplet.class.getDeclaredField(name);
            return true;
        } catch (NoSuchFieldException e) {
            return false;
        }
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= haystack.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private void newCard() {
        begin("Thẻ mới: GET_INFO trả 01 00 00 00, các lệnh khác báo 6985");
        TestCard card = new TestCard();
        ResponseAPDU r = card.send(0x10, 0, (byte[]) null);
        expectSw(r, 0x9000);
        expectData(r, new byte[] {1, 0, 0, 0});
        expectSw(card.send(0x11, 0, (byte[]) null), 0x6985);
        expectSw(card.verifyPin(1, PIN), 0x6985);
        expectSw(card.send(0x50, 0, new byte[] {1, 0x41, 0x30, 1, 2, 3, 4, 5, 6, 7}), 0x6985);
    }

    private void getInfoAndPublicKey() {
        begin("GET_INFO và GET_PUBLIC_KEY sau cá nhân hóa");
        TestCard card = personalized();
        ResponseAPDU r = card.send(0x10, 0, (byte[]) null);
        expectSw(r, 0x9000);
        byte[] id = CARD_ID.getBytes(StandardCharsets.US_ASCII);
        byte[] expected = new byte[4 + id.length];
        expected[0] = 1;
        expected[1] = 1;
        expected[2] = 3;
        expected[3] = (byte) id.length;
        System.arraycopy(id, 0, expected, 4, id.length);
        expectData(r, expected);

        r = card.send(0x11, 0, (byte[]) null);
        expectSw(r, 0x9000);
        check("khóa công khai RSA-1024: 00 80 || modulus 128 || số mũ", r.getData().length > 130
                && r.getData()[0] == 0 && (r.getData()[1] & 0xFF) == 128);
        check("khóa bọc được thành SPKI RSA", parsesAsSpki(r.getData()));

        expectSw(card.send(0x10, 1, (byte[]) null), 0x6A86);
        expectSw(card.sim.transmitCommand(new CommandAPDU(0x80, 0x10, 0, 1, 256)), 0x6A86);
        expectSw(card.send(0x7F, 0, (byte[]) null), 0x6D00);
        expectSw(card.sim.transmitCommand(new CommandAPDU(0x90, 0x10, 0, 0, 256)), 0x6E00);
    }

    private void signOncePerPin() {
        begin("Ký lượt quẹt: backend xác minh được, đổi chiều thì không, ký lần hai cần PIN mới");
        TestCard card = personalized();
        byte[] point = card.send(0x11, 0, (byte[]) null).getData();
        String payload = swipe(CARD_ID, GATE, "IN");

        expectSw(card.send(0x40, 0, payload), 0x6982);
        expectSw(card.verifyPin(1, PIN), 0x9000);
        ResponseAPDU r = card.send(0x40, 0, payload);
        expectSw(r, 0x9000);
        byte[] sig = r.getData();
        check("chữ ký RSA-SHA256 dài 128 byte", sig.length == 128);
        check("backend xác minh được bản gốc", TestCard.backendVerify(point, payload, sig));
        check("backend từ chối bản đổi chiều OUT", !TestCard.backendVerify(point, payload.replace("|IN", "|OUT"), sig));
        check("backend từ chối bản đổi cổng",
                !TestCard.backendVerify(point, payload.replace("|" + GATE + "|", "|GATE-02|"), sig));
        expectSw(card.send(0x40, 0, payload), 0x6982);
    }

    private void twoSwipesNeedTwoPins() {
        begin("Quẹt vào rồi ra, giữ thẻ trên đầu đọc: mỗi lượt cần PIN riêng");
        TestCard card = personalized();
        byte[] point = card.send(0x11, 0, (byte[]) null).getData();
        String in = swipe(CARD_ID, GATE, "IN");
        String out = swipe(CARD_ID, GATE, "OUT");
        expectSw(card.verifyPin(1, PIN), 0x9000);
        ResponseAPDU r1 = card.send(0x40, 0, in);
        expectSw(card.send(0x40, 0, out), 0x6982);
        expectSw(card.verifyPin(1, PIN), 0x9000);
        ResponseAPDU r2 = card.send(0x40, 0, out);
        check("lượt IN hợp lệ", TestCard.backendVerify(point, in, r1.getData()));
        check("lượt OUT hợp lệ", TestCard.backendVerify(point, out, r2.getData()));
    }

    private void permissionIsSinglePurpose() {
        begin("Quyền chỉ dùng đúng mục đích của P1");
        TestCard card = personalized();
        writeProfile(card, sampleProfile("30A-123.45"));
        expectSw(card.verifyPin(2, PIN), 0x9000);
        expectSw(card.send(0x40, 0, swipe(CARD_ID, GATE, "IN")), 0x6982);
        expectSw(card.verifyPin(1, PIN), 0x9000);
        expectSw(card.send(0x30, 0, (byte[]) null), 0x6982);
        expectSw(card.verifyPin(3, PIN), 0x9000);
        expectSw(card.send(0x21, 0, NEW_PIN), 0x6982);
        expectSw(card.verifyPin(4, PIN), 0x9000);
        expectSw(card.send(0x31, 0, sampleProfile("X")), 0x6982);
        expectSw(card.verifyPin(5, PIN), 0x6A86);
        expectSw(card.verifyPin(0, PIN), 0x6A86);
    }

    private void permissionConsumedByAnyCommand() {
        begin("Lệnh khác hoặc dữ liệu sai đều tiêu thụ quyền");
        TestCard card = personalized();
        String payload = swipe(CARD_ID, GATE, "IN");
        expectSw(card.verifyPin(1, PIN), 0x9000);
        expectSw(card.send(0x10, 0, (byte[]) null), 0x9000);
        expectSw(card.send(0x40, 0, payload), 0x6982);

        expectSw(card.verifyPin(1, PIN), 0x9000);
        expectSw(card.send(0x40, 0, payload.replace("|IN", "|UP")), 0x6A80);
        expectSw(card.send(0x40, 0, payload), 0x6982);

        expectSw(card.verifyPin(1, PIN), 0x9000);
        expectSw(card.verifyPin(1, "000000"), 0x63C2);
        expectSw(card.send(0x40, 0, payload), 0x6982);
    }

    private void permissionClearedOnReselectAndRemoval() {
        begin("Chọn lại applet hoặc rút thẻ xóa quyền");
        TestCard card = personalized();
        String payload = swipe(CARD_ID, GATE, "IN");
        expectSw(card.verifyPin(1, PIN), 0x9000);
        card.select();
        expectSw(card.send(0x40, 0, payload), 0x6982);
        expectSw(card.verifyPin(1, PIN), 0x9000);
        card.reinsert();
        expectSw(card.send(0x40, 0, payload), 0x6982);
    }

    private void swipeMessageValidation() {
        begin("Applet kiểm tra cấu trúc và mã thẻ trong thông điệp ký");
        TestCard card = personalized();
        String ok = swipe(CARD_ID, GATE, "OUT");
        String uuid = ok.substring(4, 40);
        String nonce = ok.substring(41, 84);
        String[] bad = {
            swipe("DEMO-CARD-02", GATE, "IN"),                                  // thẻ khác
            "SC1|" + uuid.toUpperCase() + "|" + nonce + "|" + CARD_ID + "|" + GATE + "|IN",
            "SC1|" + uuid + "|" + nonce.substring(1) + "|" + CARD_ID + "|" + GATE + "|IN",
            "SC1|" + uuid + "|" + nonce.substring(0, 42) + "+|" + CARD_ID + "|" + GATE + "|IN",
            "SC1|" + uuid + "|" + nonce + "|" + CARD_ID + "|" + "G".repeat(33) + "|IN",
            "SC1|" + uuid + "|" + nonce + "|" + CARD_ID + "||IN",
            "SC1|" + uuid + "|" + nonce + "|" + CARD_ID + "|" + GATE + "|in",
            "SC1|" + uuid + "|" + nonce + "|" + CARD_ID + "|" + GATE + "|IN|",
            "SC2|" + uuid + "|" + nonce + "|" + CARD_ID + "|" + GATE + "|IN",
            "SC1|" + uuid + "|" + nonce + "|" + CARD_ID + "X|" + GATE + "|IN",
        };
        for (String message : bad) {
            expectSw(card.verifyPin(1, PIN), 0x9000);
            expectSw(card.send(0x40, 0, message), 0x6A80);
        }
        expectSw(card.verifyPin(1, PIN), 0x9000);
        expectSw(card.send(0x40, 0, "SC1|" + uuid + "|" + nonce + "|" + CARD_ID + "|" + "G".repeat(32) + "|OUT"), 0x9000);
    }

    private void wrongPinCounterSurvivesRemoval() {
        begin("Sai PIN 2 lần, rút/cắm, sai lần 3 thì khóa; GET_INFO vẫn dùng được");
        TestCard card = personalized();
        expectSw(card.verifyPin(1, "111111"), 0x63C2);
        expectSw(card.verifyPin(1, "111111"), 0x63C1);
        card.reinsert();
        expectSw(card.send(0x10, 0, (byte[]) null), 0x9000);
        check("GET_INFO báo còn 1 lượt", card.send(0x10, 0, (byte[]) null).getData()[2] == 1);
        expectSw(card.verifyPin(1, "111111"), 0x6983);
        expectSw(card.verifyPin(1, PIN), 0x6983);
        check("GET_INFO báo còn 0 lượt", card.send(0x10, 0, (byte[]) null).getData()[2] == 0);

        begin("PIN đúng đặt lại mức thử về 3");
        TestCard card2 = personalized();
        expectSw(card2.verifyPin(2, "999999"), 0x63C2);
        expectSw(card2.verifyPin(2, PIN), 0x9000);
        check("GET_INFO báo còn 3 lượt", card2.send(0x10, 0, (byte[]) null).getData()[2] == 3);
    }

    private void verifyPinFormat() {
        begin("PIN sai định dạng bị từ chối và không trừ lượt");
        TestCard card = personalized();
        expectSw(card.verifyPin(1, "12345"), 0x6700);
        expectSw(card.verifyPin(1, "1234567"), 0x6700);
        expectSw(card.verifyPin(1, "12a456"), 0x6A80);
        expectSw(card.send(0x20, 1, (byte[]) null), 0x6700);
        check("vẫn còn 3 lượt", card.send(0x10, 0, (byte[]) null).getData()[2] == 3);
    }

    private void profileWriteAndRead() {
        begin("Ghi hồ sơ tiếng Việt rồi đọc lại; mỗi lần đọc cần PIN");
        TestCard card = personalized();
        expectSw(card.verifyPin(2, PIN), 0x9000);
        expectSw(card.send(0x30, 0, (byte[]) null), 0x6985);   // chưa có hồ sơ

        byte[] profile = TestCard.profile("CD-0001", "A1-1203", "Nguyễn Thị Ánh Tuyết", "0912345678", "30A-123.45");
        expectSw(card.send(0x31, 0, profile), 0x6982);
        writeProfile(card, profile);
        expectSw(card.send(0x30, 0, (byte[]) null), 0x6982);
        expectSw(card.verifyPin(2, PIN), 0x9000);
        ResponseAPDU r = card.send(0x30, 0, (byte[]) null);
        expectSw(r, 0x9000);
        expectData(r, profile);
        expectSw(card.send(0x30, 0, (byte[]) null), 0x6982);

        byte[] noPlate = TestCard.profile("CD-0002", "B2", "Trần Văn B", "0901000000", "");
        writeProfile(card, noPlate);
        expectSw(card.verifyPin(2, PIN), 0x9000);
        expectData(card.send(0x30, 0, (byte[]) null), noPlate);

        byte[] max = TestCard.profile("M".repeat(32), "P".repeat(16), "ữ".repeat(32), "9".repeat(20), "B".repeat(16));
        check("hồ sơ lớn nhất dài 185 byte", max.length == 185);
        writeProfile(card, max);
        card.reinsert();
        expectSw(card.verifyPin(2, PIN), 0x9000);
        expectData(card.send(0x30, 0, (byte[]) null), max);
    }

    private void profileValidation() {
        begin("WRITE_PROFILE kiểm tra toàn bộ trường trước khi thay hồ sơ");
        TestCard card = personalized();
        byte[] good = sampleProfile("30A-123.45");
        writeProfile(card, good);
        byte[][] bad = {
            TestCard.profile("CD-1", "A1", "", "0912", "X"),                   // họ tên rỗng
            TestCard.profile("", "A1", "Tên", "0912", "X"),                    // mã cư dân rỗng
            TestCard.profile("C".repeat(33), "A1", "Tên", "0912", "X"),        // maCD quá 32 byte
            TestCard.profile("CD", "A1", "Tên", "0".repeat(21), "X"),          // sdt quá 20 byte
            TestCard.profile("CD", "A1", "Tên", "0912", "B".repeat(17)),       // biển số quá 16 byte
            TestCard.profile("CD", "A1", "ữ".repeat(33), "0912", "X"),         // họ tên 99 byte
            Arrays.copyOf(good, good.length + 1),                                // thừa byte
            Arrays.copyOf(good, good.length - 1),                                // thiếu byte
            fourFields(),
            withRawName(new byte[] {(byte) 0xC0, (byte) 0x80}),                  // mã hóa thừa
            withRawName(new byte[] {(byte) 0xED, (byte) 0xA0, (byte) 0x80}),     // surrogate
            withRawName(new byte[] {(byte) 0xE1, (byte) 0xBB}),                  // cụt
            withRawName(new byte[] {0x41, 0x0A}),                                // ký tự điều khiển
        };
        for (byte[] p : bad) {
            expectSw(card.verifyPin(3, PIN), 0x9000);
            expectSw(card.send(0x31, 0, p), 0x6A80);
        }
        expectSw(card.verifyPin(3, PIN), 0x9000);
        expectSw(card.send(0x31, 0, new byte[186]), 0x6700);
        expectSw(card.verifyPin(2, PIN), 0x9000);
        expectData(card.send(0x30, 0, (byte[]) null), good);
    }

    private void acceptanceEditPlateChangePinReinsert() {
        begin("Nghiệm thu: sửa biển số, đổi PIN, rút/cắm; PIN cũ bị từ chối, PIN mới đọc đủ 5 trường");
        TestCard card = personalized();
        writeProfile(card, sampleProfile("30A-123.45"));
        byte[] edited = sampleProfile("29B-678.90");
        writeProfile(card, edited);
        expectSw(card.verifyPin(4, PIN), 0x9000);
        expectSw(card.send(0x21, 0, NEW_PIN), 0x9000);
        card.reinsert();
        expectSw(card.verifyPin(2, PIN), 0x63C2);
        expectSw(card.verifyPin(2, NEW_PIN), 0x9000);
        ResponseAPDU r = card.send(0x30, 0, (byte[]) null);
        expectSw(r, 0x9000);
        expectData(r, edited);

        begin("Sau đổi PIN, ký lượt quẹt bằng PIN mới vẫn dùng khóa cũ của thẻ");
        byte[] point = card.send(0x11, 0, (byte[]) null).getData();
        String payload = swipe(CARD_ID, GATE, "IN");
        expectSw(card.verifyPin(1, NEW_PIN), 0x9000);
        check("backend xác minh được", TestCard.backendVerify(point, payload, card.send(0x40, 0, payload).getData()));

        begin("Đổi PIN hai lần liên tiếp vẫn đọc được hồ sơ");
        expectSw(card.verifyPin(4, NEW_PIN), 0x9000);
        expectSw(card.send(0x21, 0, PIN), 0x9000);
        expectSw(card.verifyPin(2, PIN), 0x9000);
        expectData(card.send(0x30, 0, (byte[]) null), edited);
    }

    private void changePinWithoutProfile() {
        begin("Đổi PIN khi chưa có hồ sơ");
        TestCard card = personalized();
        expectSw(card.verifyPin(4, PIN), 0x9000);
        expectSw(card.send(0x21, 0, NEW_PIN), 0x9000);
        expectSw(card.verifyPin(3, NEW_PIN), 0x9000);
        byte[] p = sampleProfile("");
        expectSw(card.send(0x31, 0, p), 0x9000);
        expectSw(card.verifyPin(2, NEW_PIN), 0x9000);
        expectData(card.send(0x30, 0, (byte[]) null), p);
    }

    private void changePinRejectsBadPin() {
        begin("CHANGE_PIN với PIN mới sai định dạng giữ nguyên PIN cũ");
        TestCard card = personalized();
        writeProfile(card, sampleProfile("30A-123.45"));
        expectSw(card.verifyPin(4, PIN), 0x9000);
        expectSw(card.send(0x21, 0, "12345a"), 0x6A80);
        expectSw(card.verifyPin(4, PIN), 0x9000);
        expectSw(card.send(0x21, 0, "12345"), 0x6700);
        expectSw(card.send(0x21, 0, NEW_PIN), 0x6982);
        expectSw(card.verifyPin(2, PIN), 0x9000);
        expectData(card.send(0x30, 0, (byte[]) null), sampleProfile("30A-123.45"));
    }

    private void unblockPin() {
        begin("Mở khóa PIN bằng lệnh quản trị có chữ ký, thẻ trả biên nhận có chữ ký");
        TestCard card = personalized();
        byte[] point = card.send(0x11, 0, (byte[]) null).getData();
        for (int i = 0; i < 3; i++) {
            card.verifyPin(1, "000000");
        }
        expectSw(card.verifyPin(1, PIN), 0x6983);

        UUID requestId = UUID.randomUUID();
        String command = unblockCommand(requestId, CARD_ID, GATE, "1");
        byte[] data = TestCard.unblockData(command, TestCard.adminSign(ADMIN.getPrivate(), command));
        ResponseAPDU r = card.send(0x50, 0, data);
        expectSw(r, 0x9000);
        byte[] resp = r.getData();
        check("byte kết quả 01", resp.length > 1 && resp[0] == 0x01);
        String ack = "SC1-ACK|" + requestId + "|" + CARD_ID + "|" + GATE + "|1|SUCCEEDED";
        check("backend xác minh được biên nhận",
                TestCard.backendVerify(point, ack, Arrays.copyOfRange(resp, 1, resp.length)));
        check("GET_INFO báo 3 lượt", card.send(0x10, 0, (byte[]) null).getData()[2] == 3);
        expectSw(card.verifyPin(1, PIN), 0x9000);

        begin("Gửi lại đúng lệnh cuối trả lại nguyên biên nhận đã lưu");
        card.reinsert();
        ResponseAPDU again = card.send(0x50, 0, data);
        expectSw(again, 0x9000);
        expectData(again, resp);

        begin("Số thứ tự phải tăng; lệnh mới với số lớn hơn được chấp nhận");
        String stale = unblockCommand(UUID.randomUUID(), CARD_ID, GATE, "1");
        expectSw(card.send(0x50, 0, TestCard.unblockData(stale, TestCard.adminSign(ADMIN.getPrivate(), stale))), 0x6985);
        UUID next = UUID.randomUUID();
        String seq7 = unblockCommand(next, CARD_ID, "GATE-02", "7");
        r = card.send(0x50, 0, TestCard.unblockData(seq7, TestCard.adminSign(ADMIN.getPrivate(), seq7)));
        expectSw(r, 0x9000);
        check("biên nhận số 7 hợp lệ", TestCard.backendVerify(point,
                "SC1-ACK|" + next + "|" + CARD_ID + "|GATE-02|7|SUCCEEDED",
                Arrays.copyOfRange(r.getData(), 1, r.getData().length)));
        expectSw(card.send(0x50, 0, data), 0x6985);   // lệnh số 1 cũ giờ đã lỗi thời

        begin("Số thứ tự tối đa 4294967295");
        String maxSeq = unblockCommand(UUID.randomUUID(), CARD_ID, GATE, "4294967295");
        expectSw(card.send(0x50, 0, TestCard.unblockData(maxSeq, TestCard.adminSign(ADMIN.getPrivate(), maxSeq))), 0x9000);
    }

    private void unblockRejections() {
        begin("Lệnh mở khóa sai chữ ký, sai thẻ hoặc sai định dạng bị từ chối");
        TestCard card = personalized();
        card.verifyPin(1, "000000");
        KeyPair attacker = TestCard.newP256KeyPair();
        String cmd = unblockCommand(UUID.randomUUID(), CARD_ID, GATE, "1");
        expectSw(card.send(0x50, 0, TestCard.unblockData(cmd, TestCard.adminSign(attacker.getPrivate(), cmd))), 0x6982);
        String other = unblockCommand(UUID.randomUUID(), "DEMO-CARD-02", GATE, "1");
        expectSw(card.send(0x50, 0, TestCard.unblockData(other, TestCard.adminSign(ADMIN.getPrivate(), other))), 0x6A80);
        for (String seq : new String[] {"0", "01", "4294967296", "12a", "", "99999999999"}) {
            String m = unblockCommand(UUID.randomUUID(), CARD_ID, GATE, seq);
            expectSw(card.send(0x50, 0, TestCard.unblockData(m, TestCard.adminSign(ADMIN.getPrivate(), m))), 0x6A80);
        }
        // Đúng nội dung nhưng chữ ký bị sửa một byte.
        byte[] sig = TestCard.adminSign(ADMIN.getPrivate(), cmd);
        sig[sig.length - 1] ^= 0x01;
        expectSw(card.send(0x50, 0, TestCard.unblockData(cmd, sig)), 0x6982);
        check("lượt thử không đổi sau các lệnh bị từ chối", card.send(0x10, 0, (byte[]) null).getData()[2] == 2);
    }

    /**
     * Thẻ giả lập cho desktop: cá nhân hóa bằng khóa công khai PEM của backend; backend ký lệnh
     * bằng khóa riêng PKCS#8 PEM như ManagementKeyProvider; mọi APDU gửi dạng byte thô.
     */
    private void simulatedCardWithBackendKey() throws Exception {
        begin("SimulatedCard nhận khóa quản trị PEM của backend, mở khóa PIN đầu-cuối");
        KeyPair backend = TestCard.newP256KeyPair();
        String pubPem = pem("PUBLIC KEY", backend.getPublic().getEncoded());
        String privPem = pem("PRIVATE KEY", backend.getPrivate().getEncoded());
        PrivateKey signer = KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(
                Base64.getMimeDecoder().decode(privPem.replaceAll("-----[A-Z ]+-----", ""))));

        SimulatedCard card = new SimulatedCard(CARD_ID, pubPem, PIN);
        byte[] point = data(card.transmit(apdu(0x11, 0, null)));
        check("đọc được khóa công khai RSA của thẻ", point.length > 130 && (point[1] & 0xFF) == 128);
        check("PIN sai lần 1 còn 2", sw(card.transmit(apdu(0x20, 1, ascii("000000")))) == 0x63C2);
        check("PIN sai lần 2 còn 1", sw(card.transmit(apdu(0x20, 1, ascii("000000")))) == 0x63C1);
        check("PIN sai lần 3 khóa", sw(card.transmit(apdu(0x20, 1, ascii("000000")))) == 0x6983);
        card.reinsert();
        check("vẫn khóa sau khi rút thẻ", sw(card.transmit(apdu(0x20, 1, ascii(PIN)))) == 0x6983);

        // Khóa ngẫu nhiên như SimCardBridge cũ: thẻ từ chối.
        UUID requestId = UUID.randomUUID();
        String command = "SC1-UNBLOCK|" + requestId + "|" + CARD_ID + "|" + GATE + "|1";
        byte[] wrong = TestCard.adminSign(TestCard.newP256KeyPair().getPrivate(), command);
        check("lệnh ký bằng khóa khác bị từ chối",
                sw(card.transmit(apdu(0x50, 0, TestCard.unblockData(command, wrong)))) == 0x6982);

        byte[] resp = card.transmit(apdu(0x50, 0, TestCard.unblockData(command, TestCard.adminSign(signer, command))));
        check("lệnh của backend được chấp nhận", sw(resp) == 0x9000 && resp[0] == 0x01);
        byte[] receipt = Arrays.copyOfRange(resp, 1, resp.length - 2);
        check("backend xác minh được biên nhận", TestCard.backendVerify(point,
                "SC1-ACK|" + requestId + "|" + CARD_ID + "|" + GATE + "|1|SUCCEEDED", receipt));
        check("PIN đúng dùng lại được", sw(card.transmit(apdu(0x20, 1, ascii(PIN)))) == 0x9000);
        String payload = "SC1|" + UUID.randomUUID() + "|" + "A".repeat(43) + "|" + CARD_ID + "|" + GATE + "|IN";
        byte[] sig = card.transmit(apdu(0x40, 0, ascii(payload)));
        check("ký lượt quẹt sau mở khóa", sw(sig) == 0x9000
                && TestCard.backendVerify(point, payload, Arrays.copyOf(sig, sig.length - 2)));
        check("ký lần hai không nhập PIN bị từ chối", sw(card.transmit(apdu(0x40, 0, ascii(payload)))) == 0x6982);

        begin("SimulatedCard đọc khóa quản trị từ PEM, Base64, hex SEC1, thuộc tính JVM và tệp");
        byte[] expected = TestCard.sec1Point(backend.getPublic());
        check("PEM", Arrays.equals(SimulatedCard.parseAdminPublicKey(pubPem), expected));
        check("PEM có \\n thoát", Arrays.equals(SimulatedCard.parseAdminPublicKey(pubPem.replace("\n", "\\n")), expected));
        check("Base64 SPKI", Arrays.equals(SimulatedCard.parseAdminPublicKey(
                Base64.getEncoder().encodeToString(backend.getPublic().getEncoded())), expected));
        check("hex SEC1", Arrays.equals(SimulatedCard.parseAdminPublicKey(TestCard.HEX.formatHex(expected)), expected));
        Path file = Files.createTempFile("sc-admin", ".pem");
        try {
            Files.writeString(file, pubPem);
            System.setProperty("sc.admin.publicKeyFile", file.toString());
            check("tệp", Arrays.equals(SimulatedCard.parseAdminPublicKey(SimulatedCard.adminPublicKeyFromEnvironment()), expected));
            System.setProperty("sc.admin.publicKey", pubPem.replace("\n", "\\n"));
            check("thuộc tính JVM được ưu tiên", Arrays.equals(
                    SimulatedCard.parseAdminPublicKey(SimulatedCard.adminPublicKeyFromEnvironment()), expected));
        } finally {
            System.clearProperty("sc.admin.publicKeyFile");
            System.clearProperty("sc.admin.publicKey");
            Files.deleteIfExists(file);
        }

        begin("SimulatedCard từ chối khóa và tham số sai");
        byte[] offCurve = expected.clone();
        offCurve[64] ^= 0x01;
        check("điểm không nằm trên đường cong", rejects(() -> new SimulatedCard(CARD_ID, offCurve, PIN)));
        KeyPairGenerator p384 = KeyPairGenerator.getInstance("EC");
        p384.initialize(new ECGenParameterSpec("secp384r1"));
        String p384Pem = pem("PUBLIC KEY", p384.generateKeyPair().getPublic().getEncoded());
        check("khóa P-384", rejects(() -> SimulatedCard.parseAdminPublicKey(p384Pem)));
        check("chuỗi rác", rejects(() -> SimulatedCard.parseAdminPublicKey("khong-phai-khoa")));
        check("khóa rỗng", rejects(() -> SimulatedCard.parseAdminPublicKey(" ")));
        check("PIN 5 số", rejects(() -> new SimulatedCard(CARD_ID, pubPem, "12345")));
        check("mã thẻ có '|'", rejects(() -> new SimulatedCard("A|B", pubPem, PIN)));
        check("mã thẻ có dấu cách", rejects(() -> new SimulatedCard("DEMO CARD", pubPem, PIN)));
        check("mã thẻ 33 ký tự", rejects(() -> new SimulatedCard("A".repeat(33), pubPem, PIN)));
        check("mã thẻ 32 ký tự hợp lệ", new SimulatedCard("A".repeat(32), pubPem, PIN).cardId().length() == 32);
        check("APDU quá ngắn", rejects(() -> card.transmit(new byte[] {(byte) 0x80, 0x10})));
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n"
                + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der)
                + "\n-----END " + type + "-----\n";
    }

    private static byte[] apdu(int ins, int p1, byte[] data) {
        return (data == null ? new CommandAPDU(0x80, ins, p1, 0, 256) : new CommandAPDU(0x80, ins, p1, 0, data, 256)).getBytes();
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    private static int sw(byte[] r) {
        return ((r[r.length - 2] & 0xFF) << 8) | (r[r.length - 1] & 0xFF);
    }

    private static byte[] data(byte[] r) {
        return Arrays.copyOf(r, r.length - 2);
    }

    private static boolean rejects(Runnable r) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    private void cryptoMatchesJdk() throws Exception {
        begin("HMAC, PBKDF2 và AES-GCM của applet khớp javax.crypto");
        CardSimulator sim = new CardSimulator();
        AID probe = AIDUtil.create("F05343430102");
        sim.installApplet(probe, CryptoProbeApplet.class);
        sim.selectApplet(probe);

        for (int keyLen : new int[] {0, 6, 32, 64}) {
            byte[] key = random(keyLen);
            byte[] msg = random(1 + RNG.nextInt(100));
            byte[] data = concat(new byte[] {(byte) keyLen}, key, msg);
            byte[] got = sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, data, 256)).getData();
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keyLen == 0 ? new byte[1] : key, "HmacSHA256"));
            byte[] expected = keyLen == 0 ? hmacEmptyKey(msg) : mac.doFinal(msg);
            check("HMAC khóa " + keyLen + " byte", Arrays.equals(got, expected));
        }

        for (int iterations : new int[] {1, 2, 1000, 10000}) {
            byte[] pw = random(32);
            byte[] salt = random(16);
            byte[] data = concat(new byte[] {(byte) (iterations >> 8), (byte) iterations}, pw, salt);
            byte[] got = sim.transmitCommand(new CommandAPDU(0x80, 0x02, 0, 0, data, 256)).getData();
            check("PBKDF2 " + iterations + " vòng", Arrays.equals(got, pbkdf2Reference(pw, salt, iterations)));
        }

        // Mỗi lệnh thăm dò phải vừa 254 byte dữ liệu (jCardSim trả 6F00 với Lc = 255 kèm Le).
        int[][] cases = {{0, 0}, {0, 1}, {24, 15}, {24, 16}, {24, 17}, {44, 165}, {24, 185}, {20, 33}, {16, 64}};
        for (int[] c : cases) {
            byte[] key = random(16);
            byte[] iv = random(12);
            byte[] aad = random(c[0]);
            byte[] pt = random(c[1]);
            byte[] header = concat(key, iv, new byte[] {(byte) aad.length}, aad);

            Cipher jdk = Cipher.getInstance("AES/GCM/NoPadding");
            jdk.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            jdk.updateAAD(aad);
            byte[] expected = jdk.doFinal(pt);

            ResponseAPDU enc = sim.transmitCommand(new CommandAPDU(0x80, 0x03, 0, 0, concat(header, pt), 256));
            check("GCM mã hóa AAD " + c[0] + ", rõ " + c[1], enc.getSW() == 0x9000 && Arrays.equals(enc.getData(), expected));

            ResponseAPDU dec = sim.transmitCommand(new CommandAPDU(0x80, 0x04, 0, 0, concat(header, expected), 256));
            check("GCM giải mã AAD " + c[0] + ", rõ " + c[1], dec.getSW() == 0x9000 && Arrays.equals(dec.getData(), pt));

            byte[] tampered = expected.clone();
            tampered[RNG.nextInt(tampered.length)] ^= 0x10;
            ResponseAPDU bad = sim.transmitCommand(new CommandAPDU(0x80, 0x04, 0, 0, concat(header, tampered), 256));
            check("GCM phát hiện dữ liệu bị sửa", bad.getSW() == 0x6984);
        }
    }

    private void timing() {
        begin("Thời gian trên jCardSim (chỉ để tham khảo, thẻ thật chậm hơn nhiều)");
        TestCard card = personalized();
        writeProfile(card, sampleProfile("30A-123.45"));
        long t0 = System.nanoTime();
        card.verifyPin(2, PIN);
        long t1 = System.nanoTime();
        card.send(0x30, 0, (byte[]) null);
        long t2 = System.nanoTime();
        card.verifyPin(1, PIN);
        card.send(0x40, 0, swipe(CARD_ID, GATE, "IN"));
        long t3 = System.nanoTime();
        System.out.printf("    VERIFY_PIN có dẫn xuất khóa (%d vòng PBKDF2): %d ms%n",
                AccessCardApplet.PBKDF2_ITERATIONS, (t1 - t0) / 1_000_000);
        System.out.printf("    READ_PROFILE: %d ms, VERIFY_PIN + SIGN_ACCESS: %d ms%n",
                (t2 - t1) / 1_000_000, (t3 - t2) / 1_000_000);
        passed++;
    }

    // ------------------------------------------------------------------ Dữ liệu mẫu

    static TestCard personalized() {
        return new TestCard(CARD_ID, TestCard.sec1Point(ADMIN.getPublic()), PIN);
    }

    static String swipe(String cardId, String gate, String direction) {
        byte[] nonce = new byte[32];
        RNG.nextBytes(nonce);
        return "SC1|" + UUID.randomUUID() + "|" + Base64.getUrlEncoder().withoutPadding().encodeToString(nonce)
                + "|" + cardId + "|" + gate + "|" + direction;
    }

    static String unblockCommand(UUID requestId, String cardId, String gate, String sequence) {
        return "SC1-UNBLOCK|" + requestId + "|" + cardId + "|" + gate + "|" + sequence;
    }

    static byte[] sampleProfile(String plate) {
        return TestCard.profile("CD-0001", "A1-1203", "Nguyễn Văn An", "0912345678", plate);
    }

    private static byte[] fourFields() {
        byte[] p = sampleProfile("");
        return Arrays.copyOf(p, p.length - 1);
    }

    private static byte[] withRawName(byte[] name) {
        byte[] head = TestCard.profile("CD-0001", "A1", "x", "0912", "");
        // Thay trường họ tên ("x") bằng các byte thô.
        int nameOff = 1 + 7 + 1 + 2;
        return concat(Arrays.copyOf(head, nameOff), new byte[] {(byte) name.length}, name,
                Arrays.copyOfRange(head, nameOff + 2, head.length));
    }

    private void writeProfile(TestCard card, byte[] profile) {
        expectSw(card.verifyPin(3, PIN), 0x9000);
        expectSw(card.send(0x31, 0, profile), 0x9000);
    }

    private static boolean parsesAsSpki(byte[] point) {
        try {
            return "RSA".equals(java.security.KeyFactory.getInstance("RSA")
                    .generatePublic(new java.security.spec.X509EncodedKeySpec(TestCard.spkiDer(point))).getAlgorithm());
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] pbkdf2Reference(byte[] pw, byte[] salt, int iterations) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(pw, "HmacSHA256"));
        byte[] u = mac.doFinal(concat(salt, new byte[] {0, 0, 0, 1}));
        byte[] t = u.clone();
        for (int i = 1; i < iterations; i++) {
            u = mac.doFinal(u);
            for (int j = 0; j < t.length; j++) {
                t[j] ^= u[j];
            }
        }
        return Arrays.copyOf(t, 16);
    }

    /** HMAC với khóa rỗng (SecretKeySpec không nhận khóa rỗng). */
    private static byte[] hmacEmptyKey(byte[] msg) throws Exception {
        java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-256");
        byte[] ipad = new byte[64];
        byte[] opad = new byte[64];
        Arrays.fill(ipad, (byte) 0x36);
        Arrays.fill(opad, (byte) 0x5C);
        byte[] inner = sha.digest(concat(ipad, msg));
        return sha.digest(concat(opad, inner));
    }

    private static byte[] random(int n) {
        byte[] b = new byte[n];
        RNG.nextBytes(b);
        return b;
    }

    static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) {
            n += p.length;
        }
        byte[] out = new byte[n];
        int off = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, off, p.length);
            off += p.length;
        }
        return out;
    }

    // ------------------------------------------------------------------ Khung kiểm thử

    private void begin(String name) {
        current = name;
        System.out.println("- " + name);
    }

    private void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("    LỖI: " + what + "  [" + current + "]");
        }
    }

    private void expectSw(ResponseAPDU r, int sw) {
        check(String.format("mong đợi SW %04X, nhận %04X", sw, r.getSW()), r.getSW() == sw);
    }

    private void expectData(ResponseAPDU r, byte[] expected) {
        check("dữ liệu trả về: " + TestCard.HEX.formatHex(r.getData())
                + " khác " + TestCard.HEX.formatHex(expected), Arrays.equals(r.getData(), expected));
    }
}
