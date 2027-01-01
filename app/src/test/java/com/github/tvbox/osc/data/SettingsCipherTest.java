package com.github.tvbox.osc.data;

import static org.junit.Assert.*;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import org.junit.Test;

public final class SettingsCipherTest {
    private final byte[] key = new byte[32];

    public SettingsCipherTest() {
        new SecureRandom().nextBytes(key);
    }

    @Test public void reopensValuesWithOriginalKeyAndFreshIv() throws Exception {
        SettingsCipher first = new SettingsCipher(key);
        SettingsCipher reopened = new SettingsCipher(key);
        for (String value : new String[]{"", "中文 📺", "[{\"checked\":true}]"}) {
            byte[] data = first.encrypt("列表", value);
            assertArrayEquals(new byte[]{1, 2}, Arrays.copyOf(data, 2));
            assertFalse(Arrays.equals(data, first.encrypt("列表", value)));
            assertEquals(value, reopened.decrypt("列表", data));
        }
    }

    @Test public void rejectsMismatchedNamesAndInvalidBackups() throws Exception {
        SettingsCipher cipher = new SettingsCipher(key);
        byte[] data = cipher.encrypt("A", "value");
        reject(cipher, "B", data);
        reject(cipher, "A", Arrays.copyOf(data, 16));
        data[data.length - 1] ^= 1;
        reject(cipher, "A", data);
    }

    private void reject(SettingsCipher cipher, String name, byte[] data) {
        try {
            cipher.decrypt(name, data);
            fail("Expected invalid settings to be rejected");
        } catch (GeneralSecurityException expected) {
            // The caller must not receive unauthenticated data.
        }
    }
}
