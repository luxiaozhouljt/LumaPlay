package com.github.tvbox.osc.data;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Preserve the Conceal 1.1.3 KEY_256 envelope used by Hawk 2.0.1. */
public final class SettingsCipher {
    private static final byte[] HEADER = {1, 2};
    private static final int IV_BYTES = 12;
    private static final int TAG_BYTES = 16;
    private static final int PREFIX = HEADER.length + IV_BYTES;
    private final SecretKeySpec key;

    public SettingsCipher(byte[] key) {
        if (key.length != 32) throw new IllegalArgumentException("Invalid settings key");
        this.key = new SecretKeySpec(key, "AES");
    }

    private static void authenticate(Cipher cipher, String name) {
        cipher.updateAAD(HEADER);
        cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
    }

    public byte[] encrypt(String name, String value) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] iv = cipher.getIV();
        if (iv.length != IV_BYTES) throw new GeneralSecurityException("Unexpected GCM IV length");
        authenticate(cipher, name);
        byte[] sealed = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        byte[] result = Arrays.copyOf(HEADER, PREFIX + sealed.length);
        System.arraycopy(iv, 0, result, HEADER.length, IV_BYTES);
        System.arraycopy(sealed, 0, result, PREFIX, sealed.length);
        return result;
    }

    public String decrypt(String name, byte[] data) throws GeneralSecurityException {
        if (data.length < PREFIX + TAG_BYTES || data[0] != HEADER[0] || data[1] != HEADER[1]) {
            throw new GeneralSecurityException("Unsupported settings format");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key,
                new GCMParameterSpec(TAG_BYTES * 8, data, HEADER.length, IV_BYTES));
        authenticate(cipher, name);
        return new String(cipher.doFinal(data, PREFIX, data.length - PREFIX), StandardCharsets.UTF_8);
    }
}
