package com.xiongliao.app;

import android.app.KeyguardManager;
import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * 指纹 / 手机密码登录：identity JSON encrypted with an Android Keystore
 * AES key that requires user authentication (biometric or device
 * credential) before every use. The ciphertext lives in settings; the
 * key never leaves the Keystore. Account-password login always remains
 * as fallback.
 */
public final class BioUnlock {
    private BioUnlock() {}

    private static final String ALIAS = "xl-bio-unlock";

    /** What the device can do, in plain terms for UI decisions. */
    public static final int SUPPORT_OK = 0;          // biometric or device credential
    public static final int SUPPORT_NO_LOCK = 1;     // no screen lock at all
    public static final int SUPPORT_NO_BIOMETRIC = 2; // lock exists, no biometric enrolled
    public static final int SUPPORT_UNAVAILABLE = 3;

    public static int support(Context ctx) {
        try {
            KeyguardManager kg = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            boolean secure = kg != null && kg.isDeviceSecure();
            if (!secure) return SUPPORT_NO_LOCK;
            BiometricManager bm = (BiometricManager) ctx.getSystemService(Context.BIOMETRIC_SERVICE);
            if (bm == null) return SUPPORT_NO_BIOMETRIC;
            int r;
            if (Build.VERSION.SDK_INT >= 30) {
                r = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
            } else {
                r = bm.canAuthenticate();
            }
            if (r == BiometricManager.BIOMETRIC_SUCCESS) return SUPPORT_OK;
            // Device credential alone is enough on API 30+; pre-30 needs biometric.
            if (Build.VERSION.SDK_INT >= 30) return SUPPORT_OK;
            return SUPPORT_NO_BIOMETRIC;
        } catch (Throwable t) {
            return SUPPORT_UNAVAILABLE;
        }
    }

    public static String supportExplanation(int support) {
        switch (support) {
            case SUPPORT_OK:
                return "可以用指纹、面容或手机锁屏密码解锁雄聊，不用每次输账号密码。";
            case SUPPORT_NO_LOCK:
                return "这台手机还没有设置锁屏密码/指纹。先到手机系统设置里设置锁屏（指纹或密码），再回来开启。账号密码登录不受影响。";
            case SUPPORT_NO_BIOMETRIC:
                return "这台手机的系统版本需要先录入指纹/面容才能用这个功能。也可以继续用账号密码登录。";
            default:
                return "这台手机暂时用不了指纹/手机密码登录，请用账号密码登录。";
        }
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            return (SecretKey) ks.getKey(ALIAS, null);
        }
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        KeyGenParameterSpec.Builder b = new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                // Key becomes usable for 30s after a successful
                // biometric / device-credential prompt.
                .setUserAuthenticationValidityDurationSeconds(30)
                .setInvalidatedByBiometricEnrollment(true);
        if (Build.VERSION.SDK_INT >= 30) {
            b.setUserAuthenticationParameters(30,
                    KeyProperties.AUTH_BIOMETRIC_STRONG
                            | KeyProperties.AUTH_DEVICE_CREDENTIAL);
        }
        g.init(b.build());
        return g.generateKey();
    }

    /** Encrypt identity JSON. Caller must have just authenticated. */
    public static String encryptIdentity(JSONObject identity) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        byte[] iv = c.getIV();
        byte[] ct = c.doFinal(identity.toString().getBytes(StandardCharsets.UTF_8));
        JSONObject o = new JSONObject();
        o.put("iv", Base64.encodeToString(iv, Base64.NO_WRAP));
        o.put("ct", Base64.encodeToString(ct, Base64.NO_WRAP));
        return o.toString();
    }

    /** Decrypt identity JSON. Caller must have just authenticated.
     *  Throws KeyPermanentlyInvalidatedException if biometrics changed. */
    public static JSONObject decryptIdentity(String blob) throws Exception {
        JSONObject o = new JSONObject(blob);
        byte[] iv = Base64.decode(o.getString("iv"), Base64.NO_WRAP);
        byte[] ct = Base64.decode(o.getString("ct"), Base64.NO_WRAP);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));
        byte[] plain = c.doFinal(ct);
        return new JSONObject(new String(plain, StandardCharsets.UTF_8));
    }

    public static boolean isInvalidated(Throwable t) {
        return t instanceof KeyPermanentlyInvalidatedException
                || (t != null && t.getCause() instanceof KeyPermanentlyInvalidatedException);
    }

    public static void deleteKey() {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS);
        } catch (Exception ignored) {}
    }
}
