package com.xiongliao.app;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.util.Locale;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Serverless account registration / login for 雄聊.
 *
 * <p>An account is just an identifier (phone / email / username) plus a
 * password. There is no server and no verification code: the identity JSON
 * is encrypted with a key derived from the password (PBKDF2-HMAC-SHA256 +
 * AES-256-GCM via {@link Crypto}) and the resulting blob is published to a
 * public relay topic / Nostr replaceable event whose name is a hash of the
 * account id. Anyone who knows the account id can fetch the blob, but only
 * the password (or the recovery code, or the security-question answer)
 * opens it. The plaintext account id never appears in a blob's outer
 * fields; only its SHA-256 hash does.
 *
 * <p>Deterministic per-account "author seeds" (32 bytes) let the caller
 * derive a Nostr signing key (see {@link Nostr}) for each blob type, so
 * only someone who knows the password / recovery code / answer can replace
 * the corresponding login / recovery / security event on relays. The
 * discovery seed is intentionally public (anyone can compute it from the
 * account id), so a discovery card must always be trusted only via the
 * identity-key signature inside the card ({@link #verifyDiscoveryCard}),
 * never merely because it was found under the discovery author.
 */
public final class Account {
    private Account() {}

    public static final String TYPE_PHONE = "phone";
    public static final String TYPE_EMAIL = "email";
    public static final String TYPE_USERNAME = "username";

    /** PBKDF2 iterations for the login blob and password-derived seeds. */
    public static final int LOGIN_ITERATIONS = 210000;
    /** PBKDF2 iterations for the recovery-code blob and seed. */
    public static final int RECOVERY_ITERATIONS = 150000;
    /** PBKDF2 iterations for the security-question blob and seed. */
    public static final int SECURITY_ITERATIONS = 150000;

    // Sanity bounds when opening blobs fetched from public relays: a hostile
    // blob must not be able to make the phone burn minutes in PBKDF2.
    private static final int MIN_ACCEPTED_ITERATIONS = 10000;
    private static final int MAX_ACCEPTED_ITERATIONS = 2000000;

    private static final SecureRandom RANDOM = new SecureRandom();

    // ------------------------------------------------------------------
    // Account id normalization / validation
    // ------------------------------------------------------------------

    /**
     * Canonical form of an account id.
     * phone: spaces/dashes/parentheses stripped, leading '+' and digits kept;
     * an 11-digit number starting with 1 gets a +86 prefix (a 13-digit
     * number starting with 86 gets a '+' prefix).
     * email / username: trimmed and lower-cased.
     * Returns "" for null input.
     */
    public static String normalize(String type, String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (TYPE_PHONE.equals(type)) {
            boolean plus = s.startsWith("+");
            StringBuilder digits = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c >= '0' && c <= '9') digits.append(c);
                // spaces, dashes, parentheses and anything else are dropped
            }
            String d = digits.toString();
            if (plus) return "+" + d;
            if (d.length() == 11 && d.charAt(0) == '1') return "+86" + d;
            if (d.length() == 13 && d.startsWith("86")) return "+" + d;
            return d;
        }
        // email, username (and anything unknown): trim + lowercase
        return s.toLowerCase(Locale.ROOT);
    }

    /** Returns null if the normalized id is acceptable, else a Chinese error. */
    public static String validate(String type, String normalized) {
        if (normalized == null || normalized.isEmpty()) {
            if (TYPE_PHONE.equals(type)) return "请输入手机号";
            if (TYPE_EMAIL.equals(type)) return "请输入邮箱";
            if (TYPE_USERNAME.equals(type)) return "请输入用户名";
            return "请输入账号";
        }
        if (TYPE_PHONE.equals(type)) {
            if (!normalized.matches("\\+\\d{7,15}")) {
                return "手机号格式不正确，请使用带国家区号的号码（如 +86 开头）";
            }
            if (normalized.startsWith("+86")) {
                String rest = normalized.substring(3);
                if (!rest.matches("1[3-9]\\d{9}")) return "中国大陆手机号应为 11 位且以 1 开头";
            }
            return null;
        }
        if (TYPE_EMAIL.equals(type)) {
            if (normalized.length() > 254) return "邮箱太长了";
            // Deliberately permissive: one '@', non-empty local part, dotted domain.
            if (!normalized.matches("[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+")) {
                return "邮箱格式不正确";
            }
            String local = normalized.substring(0, normalized.indexOf('@'));
            if (local.length() > 64) return "邮箱格式不正确";
            return null;
        }
        if (TYPE_USERNAME.equals(type)) {
            if (normalized.length() < 3 || normalized.length() > 32) {
                return "用户名需为 3-32 个字符";
            }
            if (!normalized.matches("[a-z][a-z0-9_.-]*")) {
                return "用户名只能包含小写字母、数字、下划线、点和短横线，且须以字母开头";
            }
            if (normalized.contains("..") || normalized.endsWith(".") || normalized.endsWith("-")) {
                return "用户名格式不正确";
            }
            return null;
        }
        return "未知的账号类型";
    }

    // ------------------------------------------------------------------
    // Hashes and relay topics
    // ------------------------------------------------------------------

    public static String accountHash(String type, String normalized) {
        return Crypto.sha256Hex("xl-account:" + type + ":" + normalized);
    }

    public static String loginTopic(String type, String normalized) {
        return "xl-acct-" + accountHash(type, normalized).substring(0, 40);
    }

    public static String recoveryTopic(String type, String normalized) {
        return "xl-rec-" + accountHash(type, normalized).substring(0, 40);
    }

    public static String discoveryTopic(String type, String normalized) {
        return "xl-disc-" + accountHash(type, normalized).substring(0, 40);
    }

    // ------------------------------------------------------------------
    // Key derivation
    // ------------------------------------------------------------------

    /**
     * PBKDF2-HMAC-SHA256, 256-bit output.
     *
     * <p>Char-encoding note: {@link PBEKeySpec} password chars are converted
     * to bytes inconsistently across providers (historically only the low
     * byte of each char), which would mangle non-ASCII (e.g. Chinese)
     * passwords differently on different platforms. To be deterministic
     * everywhere, the password is first hashed as UTF-8 and the lowercase
     * hex of SHA-256(password) is fed to PBKDF2 as an all-ASCII password.
     * Every blob and seed in this class goes through this one function, so
     * derivation is consistent; note the effective PBKDF2 input is therefore
     * hex(SHA-256(UTF-8(password))), not the raw password bytes.
     *
     * <p>Returns null only if the platform lacks PBKDF2WithHmacSHA256
     * (available on Android API 26+); callers that cannot proceed should
     * treat null as a hard failure.
     */
    public static byte[] pbkdf2(String password, byte[] salt, int iterations) {
        try {
            String preHashed = Crypto.sha256Hex(password == null ? "" : password);
            PBEKeySpec spec = new PBEKeySpec(preHashed.toCharArray(), salt, iterations, 256);
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                        .generateSecret(spec).getEncoded();
            } finally {
                spec.clearPassword();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] sha256Bytes(String s) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            // SHA-256 is guaranteed on Android; this cannot happen in practice.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    // ------------------------------------------------------------------
    // Encrypted identity blobs (login / recovery / security question)
    // ------------------------------------------------------------------

    private static JSONObject plainIdentity(JSONObject identity, String type, String normalized)
            throws Exception {
        JSONObject plain = new JSONObject();
        plain.put("identity", identity);
        plain.put("accountType", type);
        plain.put("accountId", normalized);
        plain.put("ts", System.currentTimeMillis());
        return plain;
    }

    private static JSONObject makeBlob(JSONObject identity, String type, String normalized,
                                       String secret, int iterations, String kind,
                                       String question) throws Exception {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[] key = pbkdf2(secret, salt, iterations);
        if (key == null) throw new IllegalStateException("PBKDF2WithHmacSHA256 unavailable");
        byte[] plain = plainIdentity(identity, type, normalized)
                .toString().getBytes(StandardCharsets.UTF_8);
        JSONObject blob = new JSONObject();
        blob.put("v", 2);
        blob.put("kind", kind);
        blob.put("type", type);
        blob.put("accountHash", accountHash(type, normalized));
        if (question != null) blob.put("question", question);
        blob.put("salt", Crypto.b64(salt));
        blob.put("iter", iterations);
        blob.put("ct", Crypto.b64(Crypto.aesEncrypt(key, plain)));
        return blob;
    }

    /**
     * Opens a blob; returns the plaintext JSON
     * {identity, accountType, accountId, ts} or null on wrong secret /
     * malformed / tampered blob. Never throws.
     */
    private static JSONObject openBlob(JSONObject blob, String secret, String expectedKind) {
        try {
            if (blob == null || secret == null) return null;
            if (!expectedKind.equals(blob.optString("kind", ""))) return null;
            int iter = blob.optInt("iter", 0);
            if (iter < MIN_ACCEPTED_ITERATIONS || iter > MAX_ACCEPTED_ITERATIONS) return null;
            byte[] salt = Crypto.unb64(blob.getString("salt"));
            if (salt.length < 8 || salt.length > 64) return null;
            byte[] key = pbkdf2(secret, salt, iter);
            if (key == null) return null;
            byte[] plain = Crypto.aesDecrypt(key, Crypto.unb64(blob.getString("ct")));
            JSONObject out = new JSONObject(new String(plain, StandardCharsets.UTF_8));
            if (!out.has("identity")) return null;
            // Cross-check: the account inside must match the hash outside, so a
            // blob cannot be transplanted onto another account's topic/event.
            String type = out.optString("accountType", "");
            String id = out.optString("accountId", "");
            String outerHash = blob.optString("accountHash", "");
            if (!outerHash.isEmpty() && !outerHash.equals(accountHash(type, id))) return null;
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** Login blob: {v:2,kind:"xl-account",type,accountHash,salt,iter,ct}. */
    public static JSONObject makeLoginBlob(JSONObject identity, String type, String normalized,
                                           String password) throws Exception {
        return makeBlob(identity, type, normalized, password, LOGIN_ITERATIONS,
                "xl-account", null);
    }

    public static JSONObject openLoginBlob(JSONObject blob, String password) {
        return openBlob(blob, password, "xl-account");
    }

    /** Recovery blob: kind "xl-recovery", key from the canonical recovery code. */
    public static JSONObject makeRecoveryBlob(JSONObject identity, String type, String normalized,
                                              String recoveryCode) throws Exception {
        return makeBlob(identity, type, normalized, canonicalRecoveryCode(recoveryCode),
                RECOVERY_ITERATIONS, "xl-recovery", null);
    }

    public static JSONObject openRecoveryBlob(JSONObject blob, String recoveryCode) {
        if (recoveryCode == null) return null;
        return openBlob(blob, canonicalRecoveryCode(recoveryCode), "xl-recovery");
    }

    /**
     * Security-question blob: kind "xl-security". The question is stored in
     * plaintext in the blob (so the login screen can show it); the key comes
     * from the normalized answer. Treat the answer like a second password:
     * a guessable answer ("我的生日" style facts) is only protected by the
     * PBKDF2 work factor, since anyone can fetch the blob and guess offline.
     */
    public static JSONObject makeSecurityBlob(JSONObject identity, String type, String normalized,
                                              String question, String answer) throws Exception {
        return makeBlob(identity, type, normalized, normalizeAnswer(answer),
                SECURITY_ITERATIONS, "xl-security", question == null ? "" : question.trim());
    }

    public static JSONObject openSecurityBlob(JSONObject blob, String answer) {
        if (answer == null) return null;
        return openBlob(blob, normalizeAnswer(answer), "xl-security");
    }

    /** Answer normalization: trim, lowercase, collapse internal whitespace. */
    public static String normalizeAnswer(String answer) {
        if (answer == null) return "";
        return answer.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    // ------------------------------------------------------------------
    // Recovery code (20 random bytes, Crockford base32, checksum group)
    // ------------------------------------------------------------------

    private static final char[] BASE32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();

    /**
     * Generates a human-copyable recovery code: 20 random bytes (160 bits)
     * as 32 Crockford-base32 characters in 8 groups of 4, plus a final
     * 4-character checksum group, e.g. XXXX-XXXX-...-XXXX-CCCC.
     * The checksum is for typo detection only; it is not part of the key
     * material (see {@link #canonicalRecoveryCode}), so the code also works
     * if the user omits the last group.
     */
    public static String generateRecoveryCode() {
        byte[] raw = new byte[20];
        RANDOM.nextBytes(raw);
        String body = encodeBase32(raw); // exactly 32 chars
        String full = body + checksumGroup(body);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < full.length(); i += 4) {
            if (i > 0) sb.append('-');
            sb.append(full, i, i + 4);
        }
        return sb.toString();
    }

    /** Strips spaces/dashes, uppercases, maps look-alikes (O-&gt;0, I/L-&gt;1). */
    public static String normalizeRecoveryCode(String code) {
        if (code == null) return "";
        String s = code.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == 'O') c = '0';
            else if (c == 'I' || c == 'L') c = '1';
            sb.append(c);
        }
        return sb.toString();
    }

    /** True if the code has the right shape and (when present) checksum. */
    public static boolean isValidRecoveryCode(String code) {
        String s = normalizeRecoveryCode(code);
        if (s.length() == 32) return isBase32(s);
        if (s.length() == 36) {
            return isBase32(s) && checksumGroup(s.substring(0, 32)).equals(s.substring(32));
        }
        return false;
    }

    /**
     * Key material form of a recovery code: the 32-char body. A trailing
     * checksum group that verifies is stripped; anything else is passed
     * through normalized (and will simply fail to decrypt if wrong).
     */
    private static String canonicalRecoveryCode(String code) {
        String s = normalizeRecoveryCode(code);
        if (s.length() == 36 && checksumGroup(s.substring(0, 32)).equals(s.substring(32))) {
            return s.substring(0, 32);
        }
        return s;
    }

    private static boolean isBase32(String s) {
        for (int i = 0; i < s.length(); i++) {
            if ("0123456789ABCDEFGHJKMNPQRSTVWXYZ".indexOf(s.charAt(i)) < 0) return false;
        }
        return true;
    }

    private static String encodeBase32(byte[] raw) {
        StringBuilder sb = new StringBuilder();
        int buffer = 0;
        int bits = 0;
        for (byte b : raw) {
            buffer = (buffer << 8) | (b & 0xff);
            bits += 8;
            while (bits >= 5) {
                bits -= 5;
                sb.append(BASE32[(buffer >>> bits) & 0x1f]);
            }
        }
        if (bits > 0) sb.append(BASE32[(buffer << (5 - bits)) & 0x1f]);
        return sb.toString();
    }

    private static String checksumGroup(String body32) {
        byte[] h = sha256Bytes("xl-recovery-code:" + body32);
        // First 20 bits -> 4 base32 chars.
        int v = ((h[0] & 0xff) << 12) | ((h[1] & 0xff) << 4) | ((h[2] & 0xff) >>> 4);
        char[] out = new char[4];
        for (int i = 3; i >= 0; i--) {
            out[i] = BASE32[v & 0x1f];
            v >>>= 5;
        }
        return new String(out);
    }

    // ------------------------------------------------------------------
    // Deterministic Nostr author seeds (32 bytes each)
    // ------------------------------------------------------------------

    /** Author seed for the login event; only the password holder can replace it. */
    public static byte[] loginSeed(String type, String normalized, String password) {
        return pbkdf2(password, sha256Bytes("xl-author:" + type + ":" + normalized),
                LOGIN_ITERATIONS);
    }

    /** Author seed for the recovery event. */
    public static byte[] recoverySeed(String type, String normalized, String recoveryCode) {
        return pbkdf2(canonicalRecoveryCode(recoveryCode),
                sha256Bytes("xl-recovery-author:" + type + ":" + normalized),
                RECOVERY_ITERATIONS);
    }

    /** Author seed for the security-question event. */
    public static byte[] securitySeed(String type, String normalized, String answer) {
        return pbkdf2(normalizeAnswer(answer),
                sha256Bytes("xl-security-author:" + type + ":" + normalized),
                SECURITY_ITERATIONS);
    }

    /**
     * Author seed for the discovery event. PUBLIC and deterministic: anyone
     * who knows the account id can compute it and publish under this author,
     * so discovery cards must be authenticated by their inner identity-key
     * signature ({@link #verifyDiscoveryCard}), never by authorship alone.
     */
    public static byte[] discoverySeed(String type, String normalized) {
        return sha256Bytes("xl-discovery-author:" + type + ":" + normalized);
    }

    /** Author seed for password-protected sync data (e.g. contacts backup). */
    public static byte[] syncSeed(String type, String normalized, String password) {
        return pbkdf2(password, sha256Bytes("xl-sync-author:" + type + ":" + normalized),
                LOGIN_ITERATIONS);
    }

    // ------------------------------------------------------------------
    // Discovery card (account id -> identity public key, self-signed)
    // ------------------------------------------------------------------

    private static byte[] discoveryCanonical(String name, String pubB64, String type,
                                             String hash, long ts) {
        return discoveryCanonical(name, pubB64, type, hash, ts, "");
    }

    private static byte[] discoveryCanonical(String name, String pubB64, String type,
                                             String hash, long ts, String avatarB64) {
        String base = name + "|" + pubB64 + "|" + type + "|" + hash + "|" + ts;
        if (avatarB64 != null && !avatarB64.isEmpty()) {
            base += "|" + Crypto.sha256Hex(avatarB64);
        }
        return base.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Card: {v:2,kind:"xl-discovery",name,pub,type,accountHash,ts,sig} where
     * sig is the identity key's signature over "name|pub|type|accountHash|ts".
     * The plaintext account id is not in the card; only its hash.
     */
    public static JSONObject makeDiscoveryCard(String name, String pubB64, String type,
                                               String normalized, PrivateKey priv)
            throws Exception {
        return makeDiscoveryCard(name, pubB64, type, normalized, priv, "");
    }

    public static JSONObject makeDiscoveryCard(String name, String pubB64, String type,
                                               String normalized, PrivateKey priv,
                                               String avatarB64)
            throws Exception {
        return makeDiscoveryCard(name, pubB64, type, normalized, priv, avatarB64,
                System.currentTimeMillis());
    }

    /** Same card with a caller-chosen timestamp. Handle claims reuse their
     *  original claim ts on every republish so earliest-claim-wins search
     *  never demotes the first owner. */
    public static JSONObject makeDiscoveryCard(String name, String pubB64, String type,
                                               String normalized, PrivateKey priv,
                                               String avatarB64, long ts)
            throws Exception {
        String hash = accountHash(type, normalized);
        String safeName = name == null ? "" : name;
        JSONObject card = new JSONObject();
        card.put("v", 2);
        card.put("kind", "xl-discovery");
        card.put("name", safeName);
        card.put("pub", pubB64);
        card.put("type", type);
        card.put("accountHash", hash);
        card.put("ts", ts);
        if (avatarB64 != null && !avatarB64.isEmpty()) card.put("avatarB64", avatarB64);
        card.put("sig", Crypto.sign(priv,
                discoveryCanonical(safeName, pubB64, type, hash, ts, avatarB64)));
        return card;
    }

    /**
     * Checks the card belongs to (type, normalized) and that its signature
     * verifies with the public key inside the card. Note this proves the
     * card was made by whoever holds the private key for card.pub and that
     * they claimed this account id; combined with a successful login-blob
     * open (or an out-of-band fingerprint check) it binds account to key.
     * Never throws.
     */
    public static boolean verifyDiscoveryCard(JSONObject card, String type, String normalized) {
        try {
            if (card == null) return false;
            if (!"xl-discovery".equals(card.optString("kind", ""))) return false;
            if (!type.equals(card.optString("type", ""))) return false;
            String hash = card.optString("accountHash", "");
            if (!hash.equals(accountHash(type, normalized))) return false;
            String name = card.optString("name", "");
            String pub = card.optString("pub", "");
            long ts = card.optLong("ts", 0);
            String sig = card.optString("sig", "");
            if (pub.isEmpty() || sig.isEmpty() || ts <= 0) return false;
            return Crypto.verify(Crypto.pubFromB64(pub),
                    discoveryCanonical(name, pub, type, hash, ts,
                            card.optString("avatarB64", "")), sig);
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Local rate limiting
    // ------------------------------------------------------------------

    /**
     * How long to lock the login form after {@code failedAttempts}
     * consecutive failures: no lockout below 5, then 30s doubling per
     * failure, capped at 15 minutes. This is a local UX brake only; the
     * real protection against offline guessing is the PBKDF2 work factor,
     * since anyone can fetch the blob from a public relay.
     */
    public static long lockoutMillis(int failedAttempts) {
        if (failedAttempts < 5) return 0;
        int shift = Math.min(failedAttempts - 5, 10);
        long ms = 30000L << shift;
        return Math.min(ms, 15L * 60L * 1000L);
    }
}
