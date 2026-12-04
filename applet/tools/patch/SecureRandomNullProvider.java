/*
 * Ban va cua du an cho jCardSim (Apache License 2.0).
 *
 * Ban goc dung DigestRandomGenerator(SHA1) khong co hat giong cho ca sinh khoa lan ky ECDSA,
 * nen moi the gia lap co cung khoa rieng va moi chu ky dung k = khoa rieng (lo khoa rieng).
 * Ban va dung nguon ngau nhien that cua JVM. tools/build-jcardsim.ps1 chep tep nay de len ma nguon.
 */
package com.licel.jcardsim.crypto;

import java.security.SecureRandom;

class SecureRandomNullProvider extends SecureRandom {

    public SecureRandomNullProvider() {
        super();
    }
}
