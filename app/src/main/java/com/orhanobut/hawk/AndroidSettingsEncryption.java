package com.orhanobut.hawk;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.github.tvbox.osc.data.SettingsCipher;

import java.security.SecureRandom;

/** Hawk 2.0.1 的 Encryption 接口只有同包类才能实现。 */
public final class AndroidSettingsEncryption implements Encryption {
    private static final String KEY = "cipher_key";
    private final SharedPreferences keys;
    private final Context context;

    private AndroidSettingsEncryption(Context context) {
        this.context = context;
        keys = context.getSharedPreferences("crypto.KEY_256", Context.MODE_PRIVATE);
    }

    public static HawkBuilder configure(HawkBuilder builder, Context context) {
        return builder.setEncryption(new AndroidSettingsEncryption(context));
    }

    @Override public boolean init() {
        return true;
    }

    // 恢复时沿用设备密钥。每次从当前实例的 SharedPreferences 读取，不跨实例缓存。
    private synchronized SettingsCipher cipher(boolean writing) {
        String saved = keys.getString(KEY, null);
        if (saved != null) return new SettingsCipher(Base64.decode(saved, Base64.DEFAULT));
        if (!writing || !context.getSharedPreferences("Hawk2", Context.MODE_PRIVATE).getAll().isEmpty()) {
            throw new IllegalStateException("Missing key for existing settings");
        }
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        if (!keys.edit().putString(KEY, Base64.encodeToString(key, Base64.DEFAULT)).commit()) {
            throw new IllegalStateException("Cannot persist settings key");
        }
        return new SettingsCipher(key);
    }

    @Override public String encrypt(String name, String value) throws Exception {
        return Base64.encodeToString(cipher(true).encrypt(name, value), Base64.NO_WRAP);
    }

    @Override public String decrypt(String name, String value) throws Exception {
        return cipher(false).decrypt(name, Base64.decode(value, Base64.NO_WRAP));
    }
}
