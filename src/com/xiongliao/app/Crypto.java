package com.xiongliao.app;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** All cryptography for 雄聊. EC P-256 identity, ECDH + AES-256-GCM bundles. */
public final class Crypto {
    private Crypto() {}

    public static String b64(byte[] b) {
        return Base64.encodeToString(b, Base64.NO_WRAP);
    }

    public static byte[] unb64(String s) {
        return Base64.decode(s, Base64.NO_WRAP);
    }

    public static String b64url(byte[] b) {
        return Base64.encodeToString(b, Base64.NO_WRAP | Base64.URL_SAFE);
    }

    public static byte[] unb64url(String s) {
        return Base64.decode(s, Base64.NO_WRAP | Base64.URL_SAFE);
    }

    public static KeyPair newIdentity() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
        return g.generateKeyPair();
    }

    public static PublicKey pubFromB64(String s) throws Exception {
        return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(unb64(s)));
    }

    public static PrivateKey privFromB64(String s) throws Exception {
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(unb64(s)));
    }

    public static String fingerprint(String pubB64) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(unb64(pubB64));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) {
                if (i > 0 && i % 2 == 0) sb.append(' ');
                sb.append(String.format("%02X", h[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "????";
        }
    }

    public static String shortId(String pubB64) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(unb64(pubB64));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString();
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static byte[] sharedKey(PrivateKey priv, PublicKey pub) throws Exception {
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(priv);
        ka.doPhase(pub, true);
        byte[] secret = ka.generateSecret();
        // Simple KDF: SHA-256(secret || "xiongliao-v1")
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(secret);
        md.update("xiongliao-v1".getBytes(StandardCharsets.UTF_8));
        return md.digest();
    }

    public static byte[] aesEncrypt(byte[] key, byte[] plain) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        byte[] ct = c.doFinal(plain);
        byte[] out = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ct, 0, out, iv.length, ct.length);
        return out;
    }

    public static byte[] aesDecrypt(byte[] key, byte[] blob) throws Exception {
        byte[] iv = Arrays.copyOfRange(blob, 0, 12);
        byte[] ct = Arrays.copyOfRange(blob, 12, blob.length);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        return c.doFinal(ct);
    }

    public static String sign(PrivateKey priv, byte[] data) throws Exception {
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(priv);
        s.update(data);
        return b64(s.sign());
    }

    public static boolean verify(PublicKey pub, byte[] data, String sigB64) {
        try {
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(pub);
            s.update(data);
            return s.verify(unb64(sigB64));
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Sealed-sender DM encryption. A fresh ephemeral keypair per bundle
     * derives the AES key with the recipient; the sender identity, name
     * and signature live INSIDE the ciphertext. The relay envelope only
     * exposes {v, kind, eph, ts, ct} — no sender pubkey/name in plaintext.
     * The relay can still see: recipient topic (hash of recipient pub),
     * timing and bundle size, and the connecting IP (use VPN/Tor for that).
     */
    public static String encryptTo(PrivateKey myPriv, String myPubB64, String myName,
                                   String theirPubB64, JSONObject payload) throws Exception {
        KeyPair eph = newIdentity();
        byte[] key = sharedKey(eph.getPrivate(), pubFromB64(theirPubB64));
        JSONObject inner = new JSONObject();
        inner.put("senderPub", myPubB64);
        inner.put("senderName", myName);
        inner.put("payload", payload);
        byte[] plain = inner.toString().getBytes(StandardCharsets.UTF_8);
        JSONObject bundle = new JSONObject();
        bundle.put("v", 2);
        bundle.put("kind", "dm");
        bundle.put("eph", b64(eph.getPublic().getEncoded()));
        bundle.put("ts", System.currentTimeMillis());
        bundle.put("ct", b64(aesEncrypt(key, plain)));
        bundle.put("sig", sign(myPriv, plain));
        return bundle.toString();
    }

    /** Decrypt a dm bundle (v2 sealed-sender, v1 legacy). The returned
     *  payload carries _senderPub/_senderName from inside the ciphertext. */
    public static JSONObject decryptDm(PrivateKey myPriv, JSONObject bundle) {
        try {
            if (bundle.has("eph")) {
                byte[] key = sharedKey(myPriv, pubFromB64(bundle.getString("eph")));
                byte[] plain = aesDecrypt(key, unb64(bundle.getString("ct")));
                JSONObject inner = new JSONObject(new String(plain, StandardCharsets.UTF_8));
                String senderPub = inner.optString("senderPub");
                String sig = bundle.optString("sig", "");
                if (senderPub.isEmpty() || sig.isEmpty()
                        || !verify(pubFromB64(senderPub), plain, sig)) return null;
                JSONObject payload = inner.getJSONObject("payload");
                payload.put("_senderPub", senderPub);
                payload.put("_senderName", inner.optString("senderName", "雄聊用户"));
                return payload;
            }
            String from = bundle.getString("from");
            byte[] key = sharedKey(myPriv, pubFromB64(from));
            byte[] plain = aesDecrypt(key, unb64(bundle.getString("ct")));
            String sig = bundle.optString("sig", "");
            if (!sig.isEmpty() && !verify(pubFromB64(from), plain, sig)) return null;
            JSONObject payload = new JSONObject(new String(plain, StandardCharsets.UTF_8));
            payload.put("_senderPub", from);
            payload.put("_senderName", bundle.optString("name", "雄聊用户"));
            return payload;
        } catch (Exception e) {
            return null;
        }
    }

    /** Group encryption with sender identity inside the ciphertext. */
    public static String encryptGroup(byte[] groupKey, String myPubB64, String myName,
                                      String groupId, JSONObject payload, PrivateKey myPriv) throws Exception {
        JSONObject inner = new JSONObject();
        inner.put("senderPub", myPubB64);
        inner.put("senderName", myName);
        inner.put("payload", payload);
        byte[] plain = inner.toString().getBytes(StandardCharsets.UTF_8);
        JSONObject bundle = new JSONObject();
        bundle.put("v", 2);
        bundle.put("kind", "group");
        bundle.put("gid", groupId);
        bundle.put("ts", System.currentTimeMillis());
        bundle.put("ct", b64(aesEncrypt(groupKey, plain)));
        bundle.put("sig", sign(myPriv, plain));
        return bundle.toString();
    }

    public static JSONObject decryptGroup(byte[] groupKey, JSONObject bundle) {
        try {
            byte[] plain = aesDecrypt(groupKey, unb64(bundle.getString("ct")));
            JSONObject parsed = new JSONObject(new String(plain, StandardCharsets.UTF_8));
            if (parsed.has("senderPub") && parsed.has("payload")) {
                String senderPub = parsed.optString("senderPub");
                String sig = bundle.optString("sig", "");
                if (senderPub.isEmpty() || sig.isEmpty()
                        || !verify(pubFromB64(senderPub), plain, sig)) return null;
                JSONObject payload = parsed.getJSONObject("payload");
                payload.put("_senderPub", senderPub);
                payload.put("_senderName", parsed.optString("senderName", "雄聊用户"));
                return payload;
            }
            String from = bundle.optString("from", "");
            String sig = bundle.optString("sig", "");
            if (!from.isEmpty() && !sig.isEmpty() && !verify(pubFromB64(from), plain, sig)) return null;
            parsed.put("_senderPub", from);
            parsed.put("_senderName", bundle.optString("name", "雄聊用户"));
            return parsed;
        } catch (Exception e) {
            return null;
        }
    }

    public static byte[] newGroupKey() {
        byte[] k = new byte[32];
        new SecureRandom().nextBytes(k);
        return k;
    }

    // ---- Android Keystore wrapped local storage key ----

    private static final String KS_ALIAS = "xiongliao_store_key";

    public static SecretKey storeKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KS_ALIAS)) {
            return (SecretKey) ks.getKey(KS_ALIAS, null);
        }
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KS_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return g.generateKey();
    }

    public static byte[] storeEncrypt(byte[] plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, storeKey());
        byte[] iv = c.getIV();
        byte[] ct = c.doFinal(plain);
        byte[] out = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ct, 0, out, iv.length, ct.length);
        return out;
    }

    public static byte[] storeDecrypt(byte[] blob) throws Exception {
        byte[] iv = Arrays.copyOfRange(blob, 0, 12);
        byte[] ct = Arrays.copyOfRange(blob, 12, blob.length);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, storeKey(), new GCMParameterSpec(128, iv));
        return c.doFinal(ct);
    }

    public static void wipeStoreKey() {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(KS_ALIAS)) ks.deleteEntry(KS_ALIAS);
        } catch (Exception ignored) {}
    }

    public static String sha256Hex(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "0";
        }
    }
}
