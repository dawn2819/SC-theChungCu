package vn.chungcu.smartcard.applet;

import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.MessageDigest;
import javacardx.crypto.Cipher;

/**
 * Mật mã cho hồ sơ cư dân, chỉ dựa trên SHA-256 và AES-ECB có sẵn trên hầu hết thẻ Java Card.
 *
 * <ul>
 *   <li>HMAC-SHA-256 (RFC 2104), khóa tối đa 64 byte.</li>
 *   <li>PBKDF2-HMAC-SHA-256 (RFC 8018), một khối đầu ra (tối đa 32 byte).</li>
 *   <li>AES-128-GCM (NIST SP 800-38D), IV 12 byte, tag 16 byte. GHASH tính bằng phần mềm
 *       nên không phụ thuộc thẻ có hỗ trợ {@code AEADCipher} hay không.</li>
 * </ul>
 *
 * Mọi bộ đệm trung gian nằm trong RAM (transient) và được xóa sau khi dùng.
 */
final class ProfileCrypto {

    static final short BLOCK = 16;
    static final short HASH_LENGTH = 32;
    static final short IV_LENGTH = 12;
    static final short TAG_LENGTH = 16;
    static final short KEY_LENGTH = 16;

    private static final short HMAC_BLOCK = 64;
    private static final short MAX_SALT = 32;

    private final MessageDigest sha;
    private final Cipher aes;

    private final byte[] pad;    // khối ipad/opad 64 byte
    private final byte[] inner;  // kết quả băm trong của HMAC
    private final byte[] u;      // U_i của PBKDF2
    private final byte[] t;      // T của PBKDF2
    private final byte[] work;   // salt || INT(1)
    private final byte[] km;     // [0..32) mật liệu đầu vào, [32..48) khóa dẫn xuất

    private final byte[] h;      // H = E_K(0^128)
    private final byte[] y;      // trạng thái GHASH
    private final byte[] ctr;    // khối đếm
    private final byte[] ks;     // khối dòng khóa
    private final byte[] ej0;    // E_K(J0)
    private final byte[] z;      // tích GF(2^128)
    private final byte[] v;      // bội của H

    ProfileCrypto() {
        sha = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        aes = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_ECB_NOPAD, false);

        pad = JCSystem.makeTransientByteArray(HMAC_BLOCK, JCSystem.CLEAR_ON_DESELECT);
        inner = JCSystem.makeTransientByteArray(HASH_LENGTH, JCSystem.CLEAR_ON_DESELECT);
        u = JCSystem.makeTransientByteArray(HASH_LENGTH, JCSystem.CLEAR_ON_DESELECT);
        t = JCSystem.makeTransientByteArray(HASH_LENGTH, JCSystem.CLEAR_ON_DESELECT);
        work = JCSystem.makeTransientByteArray((short) (MAX_SALT + 4), JCSystem.CLEAR_ON_DESELECT);
        km = JCSystem.makeTransientByteArray((short) (HASH_LENGTH + KEY_LENGTH), JCSystem.CLEAR_ON_DESELECT);

        h = JCSystem.makeTransientByteArray(BLOCK, JCSystem.CLEAR_ON_DESELECT);
        y = JCSystem.makeTransientByteArray(BLOCK, JCSystem.CLEAR_ON_DESELECT);
        ctr = JCSystem.makeTransientByteArray(BLOCK, JCSystem.CLEAR_ON_DESELECT);
        ks = JCSystem.makeTransientByteArray(BLOCK, JCSystem.CLEAR_ON_DESELECT);
        ej0 = JCSystem.makeTransientByteArray(BLOCK, JCSystem.CLEAR_ON_DESELECT);
        z = JCSystem.makeTransientByteArray(BLOCK, JCSystem.CLEAR_ON_DESELECT);
        v = JCSystem.makeTransientByteArray(BLOCK, JCSystem.CLEAR_ON_DESELECT);
    }

    /** Xóa mọi bộ đệm trung gian. */
    void wipe() {
        Util.arrayFillNonAtomic(pad, (short) 0, HMAC_BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(inner, (short) 0, HASH_LENGTH, (byte) 0);
        Util.arrayFillNonAtomic(u, (short) 0, HASH_LENGTH, (byte) 0);
        Util.arrayFillNonAtomic(t, (short) 0, HASH_LENGTH, (byte) 0);
        Util.arrayFillNonAtomic(work, (short) 0, (short) work.length, (byte) 0);
        Util.arrayFillNonAtomic(km, (short) 0, (short) km.length, (byte) 0);
        Util.arrayFillNonAtomic(h, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(y, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(ctr, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(ks, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(ej0, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(z, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(v, (short) 0, BLOCK, (byte) 0);
    }

    // ------------------------------------------------------------------ SHA-256 / HMAC / PBKDF2

    void sha256(byte[] in, short inOff, short len, byte[] out, short outOff) {
        sha.reset();
        sha.doFinal(in, inOff, len, out, outOff);
    }

    /** HMAC-SHA-256. {@code out} được phép trùng với {@code msg}. */
    void hmac(byte[] key, short keyOff, short keyLen,
              byte[] msg, short msgOff, short msgLen,
              byte[] out, short outOff) {
        fillPad(key, keyOff, keyLen, (byte) 0x36);
        sha.reset();
        sha.update(pad, (short) 0, HMAC_BLOCK);
        sha.doFinal(msg, msgOff, msgLen, inner, (short) 0);

        fillPad(key, keyOff, keyLen, (byte) 0x5C);
        sha.update(pad, (short) 0, HMAC_BLOCK);
        sha.doFinal(inner, (short) 0, HASH_LENGTH, out, outOff);
    }

    private void fillPad(byte[] key, short keyOff, short keyLen, byte value) {
        Util.arrayFillNonAtomic(pad, (short) 0, HMAC_BLOCK, value);
        for (short i = 0; i < keyLen; i++) {
            pad[i] = (byte) (pad[i] ^ key[(short) (keyOff + i)]);
        }
    }

    /** PBKDF2-HMAC-SHA-256 cho một khối đầu ra, {@code outLen <= 32}. */
    void pbkdf2(byte[] password, short pwOff, short pwLen,
                byte[] salt, short saltOff, short saltLen,
                short iterations,
                byte[] out, short outOff, short outLen) {
        Util.arrayCopyNonAtomic(salt, saltOff, work, (short) 0, saltLen);
        work[saltLen] = 0;
        work[(short) (saltLen + 1)] = 0;
        work[(short) (saltLen + 2)] = 0;
        work[(short) (saltLen + 3)] = 1;

        hmac(password, pwOff, pwLen, work, (short) 0, (short) (saltLen + 4), u, (short) 0);
        Util.arrayCopyNonAtomic(u, (short) 0, t, (short) 0, HASH_LENGTH);
        for (short i = 1; i < iterations; i++) {
            hmac(password, pwOff, pwLen, u, (short) 0, HASH_LENGTH, u, (short) 0);
            for (short j = 0; j < HASH_LENGTH; j++) {
                t[j] = (byte) (t[j] ^ u[j]);
            }
        }
        Util.arrayCopyNonAtomic(t, (short) 0, out, outOff, outLen);
        Util.arrayFillNonAtomic(u, (short) 0, HASH_LENGTH, (byte) 0);
        Util.arrayFillNonAtomic(t, (short) 0, HASH_LENGTH, (byte) 0);
        Util.arrayFillNonAtomic(work, (short) 0, (short) work.length, (byte) 0);
    }

    /**
     * Khóa hồ sơ = PBKDF2-HMAC-SHA-256(P = HMAC-SHA-256(bí mật thiết bị, PIN), salt, vòng lặp)[0..16).
     */
    void deriveProfileKey(byte[] secret, short secretOff, short secretLen,
                          byte[] pin, short pinOff, short pinLen,
                          byte[] salt, short saltOff, short saltLen,
                          short iterations, AESKey key) {
        hmac(secret, secretOff, secretLen, pin, pinOff, pinLen, km, (short) 0);
        pbkdf2(km, (short) 0, HASH_LENGTH, salt, saltOff, saltLen, iterations, km, HASH_LENGTH, KEY_LENGTH);
        key.setKey(km, HASH_LENGTH);
        Util.arrayFillNonAtomic(km, (short) 0, (short) km.length, (byte) 0);
    }

    // ------------------------------------------------------------------ AES-GCM

    /**
     * Mã hóa {@code len} byte. Ghi bản mã vào {@code out[outOff..]} rồi tag 16 byte ngay sau.
     * {@code out} không được chồng lấn với {@code in}.
     */
    void gcmEncrypt(AESKey key, byte[] iv, short ivOff,
                    byte[] aad, short aadOff, short aadLen,
                    byte[] in, short inOff, short len,
                    byte[] out, short outOff) {
        gcmInit(key, iv, ivOff);
        ctrTransform(in, inOff, len, out, outOff);
        ghash(aad, aadOff, aadLen, out, outOff, len);
        short tagOff = (short) (outOff + len);
        for (short i = 0; i < BLOCK; i++) {
            out[(short) (tagOff + i)] = (byte) (y[i] ^ ej0[i]);
        }
        clearGcmState();
    }

    /**
     * Kiểm tra tag rồi mới giải mã. Tag nằm ngay sau bản mã trong {@code in}.
     *
     * @return {@code false} nếu tag sai; khi đó {@code out} không bị ghi.
     */
    boolean gcmDecrypt(AESKey key, byte[] iv, short ivOff,
                       byte[] aad, short aadOff, short aadLen,
                       byte[] in, short inOff, short len,
                       byte[] out, short outOff) {
        gcmInit(key, iv, ivOff);
        ghash(aad, aadOff, aadLen, in, inOff, len);
        short tagOff = (short) (inOff + len);
        byte diff = 0;
        for (short i = 0; i < BLOCK; i++) {
            diff |= (byte) ((y[i] ^ ej0[i]) ^ in[(short) (tagOff + i)]);
        }
        if (diff != 0) {
            clearGcmState();
            return false;
        }
        ctrTransform(in, inOff, len, out, outOff);
        clearGcmState();
        return true;
    }

    private void gcmInit(AESKey key, byte[] iv, short ivOff) {
        aes.init(key, Cipher.MODE_ENCRYPT);
        Util.arrayFillNonAtomic(z, (short) 0, BLOCK, (byte) 0);
        aes.doFinal(z, (short) 0, BLOCK, h, (short) 0);

        Util.arrayCopyNonAtomic(iv, ivOff, ctr, (short) 0, IV_LENGTH);
        ctr[12] = 0;
        ctr[13] = 0;
        ctr[14] = 0;
        ctr[15] = 1;
        aes.doFinal(ctr, (short) 0, BLOCK, ej0, (short) 0);
    }

    private void clearGcmState() {
        Util.arrayFillNonAtomic(h, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(y, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(ctr, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(ks, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(ej0, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(z, (short) 0, BLOCK, (byte) 0);
        Util.arrayFillNonAtomic(v, (short) 0, BLOCK, (byte) 0);
    }

    /** Mã hóa/giải mã CTR bắt đầu từ inc32(J0). */
    private void ctrTransform(byte[] in, short inOff, short len, byte[] out, short outOff) {
        short done = 0;
        while (done < len) {
            inc32();
            aes.doFinal(ctr, (short) 0, BLOCK, ks, (short) 0);
            short n = (short) (len - done);
            if (n > BLOCK) {
                n = BLOCK;
            }
            for (short i = 0; i < n; i++) {
                out[(short) (outOff + done + i)] = (byte) (in[(short) (inOff + done + i)] ^ ks[i]);
            }
            done += n;
        }
    }

    private void inc32() {
        for (short i = 15; i >= 12; i--) {
            ctr[i]++;
            if (ctr[i] != 0) {
                return;
            }
        }
    }

    private void ghash(byte[] aad, short aadOff, short aadLen, byte[] c, short cOff, short cLen) {
        Util.arrayFillNonAtomic(y, (short) 0, BLOCK, (byte) 0);
        absorb(aad, aadOff, aadLen);
        absorb(c, cOff, cLen);
        // Khối độ dài: len(A) || len(C), tính bằng bit, mỗi giá trị 64 bit big-endian.
        Util.arrayFillNonAtomic(ks, (short) 0, BLOCK, (byte) 0);
        Util.setShort(ks, (short) 6, (short) (aadLen << 3));
        Util.setShort(ks, (short) 14, (short) (cLen << 3));
        for (short i = 0; i < BLOCK; i++) {
            y[i] = (byte) (y[i] ^ ks[i]);
        }
        multiplyH();
    }

    private void absorb(byte[] data, short off, short len) {
        short done = 0;
        while (done < len) {
            short n = (short) (len - done);
            if (n > BLOCK) {
                n = BLOCK;
            }
            for (short i = 0; i < n; i++) {
                y[i] = (byte) (y[i] ^ data[(short) (off + done + i)]);
            }
            multiplyH();
            done += n;
        }
    }

    /** y = y · H trong GF(2^128), theo thuật toán 1 của SP 800-38D. */
    private void multiplyH() {
        Util.arrayFillNonAtomic(z, (short) 0, BLOCK, (byte) 0);
        Util.arrayCopyNonAtomic(h, (short) 0, v, (short) 0, BLOCK);
        for (short i = 0; i < 128; i++) {
            short bit = (short) ((y[(short) (i >> 3)] >> (short) (7 - (i & 7))) & 1);
            if (bit != 0) {
                for (short j = 0; j < BLOCK; j++) {
                    z[j] = (byte) (z[j] ^ v[j]);
                }
            }
            boolean lsb = (v[15] & 1) != 0;
            for (short j = 15; j > 0; j--) {
                v[j] = (byte) (((v[j] & 0xFF) >> 1) | ((v[(short) (j - 1)] & 1) << 7));
            }
            v[0] = (byte) ((v[0] & 0xFF) >> 1);
            if (lsb) {
                v[0] = (byte) (v[0] ^ 0xE1);
            }
        }
        Util.arrayCopyNonAtomic(z, (short) 0, y, (short) 0, BLOCK);
    }
}
