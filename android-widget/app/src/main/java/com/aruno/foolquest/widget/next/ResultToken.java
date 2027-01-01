package com.aruno.foolquest.widget.next;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * RESULT_TOKEN storage, same pattern as the daily reader key:
 * AndroidKeyStore AES-GCM, ciphertext in preferences, never in backups
 * or exports (the key name is outside the BackupFormat allowlist).
 */
final class ResultToken {
    static final String PREF = "resultCanonicalCredentialV1";
    private static final String ALIAS = "resultCanonicalCredentialV1";

    private ResultToken() {}

    private static SecretKey key(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey key = (SecretKey) store.getKey(ALIAS, null);
        if (key != null || !create) return key;
        KeyGenerator generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    static boolean isSet(Context c) {
        return !RevenueStore.prefs(c).getString(PREF, "").isEmpty();
    }

    static synchronized void set(Context c, String token) throws Exception {
        SharedPreferences.Editor editor = RevenueStore.prefs(c).edit();
        if (token.isEmpty()) {
            editor.remove(PREF);
        } else {
            if (!token.matches("[A-Za-z0-9_-]{32,128}"))
                throw new IllegalArgumentException("接続キーの形式を確認してください（32文字以上）");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            String encoded = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + "."
                + Base64.encodeToString(
                    cipher.doFinal(token.getBytes(StandardCharsets.US_ASCII)), Base64.NO_WRAP);
            editor.putString(PREF, encoded);
        }
        if (!editor.commit()) throw new IllegalStateException("接続設定を保存できませんでした");
    }

    /** Decrypted token, or null when unset/unavailable. Never logged. */
    static synchronized String get(Context c) {
        try {
            String credential = RevenueStore.prefs(c).getString(PREF, "");
            if (credential.isEmpty()) return null;
            String[] parts = credential.split("\\.", -1);
            SecretKey key = key(false);
            if (key == null || parts.length != 2) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key,
                new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)),
                StandardCharsets.US_ASCII);
        } catch (Exception unavailable) {
            return null;
        }
    }
}
