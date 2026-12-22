package vn.chungcu.smartcard.applet;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import javacard.framework.AID;
import javacard.security.RSAPrivateCrtKey;
import javacard.security.RSAPublicKey;
import javacard.security.ECPublicKey;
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

    private SimCardBridge(TestCard card, boolean backendAdminKey) {
        this.card = card;
        this.backendAdminKey = backendAdminKey;
    }

    /** Các trường bền (EEPROM) của applet. Đổi trường trong applet thì phải cập nhật danh sách này. */
    private static final String[] PERSISTENT = {
        "provisioned", "cardId", "cardIdLength", "deviceSecret", "ivPrefix", "ivCounter", "triesRemaining",
        "activeSlot", "slotPinHash", "slotSalt", "slotRecord", "slotRecordLength", "lastUnblockSequence",
        "lastUnblockHash", "lastReceipt", "lastReceiptLength"
    };

    /** Đánh dấu định dạng ảnh thẻ: khóa thẻ RSA, PIN dạng băm. Ảnh kiểu cũ (khóa ECC) không đọc được. */
    private static final String FORMAT = "SC-SIM-RSA1";
    private static final String[] RSA_PRIVATE = {"P", "Q", "DP1", "DQ1", "PQ"};

    /** Ảnh bộ nhớ bền của thẻ giả lập, gồm cả khóa riêng: chỉ dùng cho thẻ giả lập, không có ở thẻ thật. */
    public byte[] snapshot(String cardId) {
        try {
            Object applet = applet(card);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF(FORMAT);
            out.writeUTF(cardId);
            out.writeBoolean(backendAdminKey);
            for (String name : PERSISTENT) {
                Object value = field(applet, name).get(applet);
                if (value instanceof byte[] array) {
                    out.writeShort(array.length);
                    out.write(array);
                } else if (value instanceof short[] array) {
                    for (short item : array) {
                        out.writeShort(item);
                    }
                } else if (value instanceof Boolean flag) {
                    out.writeBoolean(flag);
                } else {
                    out.writeShort(((Number) value).intValue());
                }
            }
            byte[] buffer = new byte[256];
            RSAPrivateCrtKey priv = (RSAPrivateCrtKey) field(applet, "cardPrivateKey").get(applet);
            for (String part : RSA_PRIVATE) {
                short length = (short) RSAPrivateCrtKey.class.getMethod("get" + part, byte[].class, short.class)
                        .invoke(priv, buffer, (short) 0);
                out.writeShort(length);
                out.write(buffer, 0, length);
            }
            RSAPublicKey pub = (RSAPublicKey) field(applet, "cardPublicKey").get(applet);
            short length = pub.getModulus(buffer, (short) 0);
            out.writeShort(length);
            out.write(buffer, 0, length);
            length = pub.getExponent(buffer, (short) 0);
            out.writeShort(length);
            out.write(buffer, 0, length);
            length = ((ECPublicKey) field(applet, "adminPublicKey").get(applet)).getW(buffer, (short) 0);
            out.writeShort(length);
            out.write(buffer, 0, length);
            return bytes.toByteArray();
        } catch (ReflectiveOperationException | IOException e) {
            throw new IllegalStateException("Không lưu được thẻ giả lập", e);
        }
    }

    /** Dựng lại đúng thẻ đã lưu bằng {@link #snapshot}. */
    public static SimCardBridge restore(byte[] snapshot) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(snapshot));
            String format = in.readUTF();
            if (!FORMAT.equals(format)) {
                throw new IOException("Thẻ giả lập " + format + " lưu theo kiểu cũ (khóa ECC, PIN rõ). Hãy cấp thẻ mới.");
            }
            String cardId = in.readUTF();
            boolean backendAdminKey = in.readBoolean();
            TestCard card = new TestCard(cardId, TestCard.sec1Point(TestCard.newP256KeyPair().getPublic()), "000000");
            Object applet = applet(card);
            for (String name : PERSISTENT) {
                Field field = field(applet, name);
                Object value = field.get(applet);
                if (value instanceof byte[] array) {
                    if (in.readShort() != array.length) {
                        throw new IOException("Sai kích thước trường " + name);
                    }
                    in.readFully(array);
                } else if (value instanceof short[] array) {
                    for (int i = 0; i < array.length; i++) {
                        array[i] = in.readShort();
                    }
                } else if (value instanceof Boolean) {
                    field.set(applet, in.readBoolean());
                } else if (value instanceof Byte) {
                    field.set(applet, (byte) in.readShort());
                } else {
                    field.set(applet, in.readShort());
                }
            }
            RSAPrivateCrtKey priv = (RSAPrivateCrtKey) field(applet, "cardPrivateKey").get(applet);
            for (String part : RSA_PRIVATE) {
                byte[] value = in.readNBytes(in.readShort());
                RSAPrivateCrtKey.class.getMethod("set" + part, byte[].class, short.class, short.class)
                        .invoke(priv, value, (short) 0, (short) value.length);
            }
            RSAPublicKey pub = (RSAPublicKey) field(applet, "cardPublicKey").get(applet);
            byte[] key = in.readNBytes(in.readShort());
            pub.setModulus(key, (short) 0, (short) key.length);
            key = in.readNBytes(in.readShort());
            pub.setExponent(key, (short) 0, (short) key.length);
            key = in.readNBytes(in.readShort());
            ((ECPublicKey) field(applet, "adminPublicKey").get(applet)).setW(key, (short) 0, (short) key.length);
            card.reinsert();
            return new SimCardBridge(card, backendAdminKey);
        } catch (ReflectiveOperationException | IOException e) {
            throw new IllegalStateException("Không đọc được thẻ giả lập đã lưu", e);
        }
    }

    private static Field field(Object applet, String name) throws ReflectiveOperationException {
        Field field = applet.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    /** jCardSim không công khai đối tượng applet đã cài. */
    private static Object applet(TestCard card) throws ReflectiveOperationException {
        Class<?> type = card.sim.getClass();
        Field runtime = null;
        while (runtime == null) {
            try {
                runtime = type.getDeclaredField("runtime");
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
                if (type == null) {
                    throw e;
                }
            }
        }
        runtime.setAccessible(true);
        Object instance = runtime.get(card.sim);
        for (Class<?> owner = instance.getClass(); owner != null; owner = owner.getSuperclass()) {
            try {
                Method method = owner.getDeclaredMethod("getApplet", AID.class);
                method.setAccessible(true);
                return method.invoke(instance, card.aid);
            } catch (NoSuchMethodException e) {
                // Tìm tiếp ở lớp cha.
            }
        }
        throw new NoSuchMethodException("getApplet");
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