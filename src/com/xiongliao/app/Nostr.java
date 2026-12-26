package com.xiongliao.app;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Minimal Nostr client for persistent replaceable events (kind 30078) on
 * public relays, so account login / recovery / discovery blobs survive
 * longer than ntfy's ~12h cache.
 *
 * <p>Pure Java, no Android dependencies: secp256k1 arithmetic with
 * {@link BigInteger} (Jacobian coordinates), BIP-340 Schnorr
 * signing/verification, NIP-01 event-id serialization, a small JSON
 * parser, and a minimal RFC 6455 WebSocket client over {@link SSLSocket}
 * (masked client frames, ping/pong, fragmentation reassembly).
 *
 * <p>All network methods are blocking, run relays in parallel, enforce a
 * hard per-relay deadline, and never throw. Fetched events are only
 * returned after their id and BIP-340 signature verify and their
 * kind / d-tag / author (when specified) match the request.
 *
 * <p>Note: {@link BigInteger} arithmetic is not constant-time. That is an
 * accepted trade-off for this client; seeds should still be treated as
 * secrets and never logged.
 */
public final class Nostr {
    private Nostr() {}

    public static final String[] DEFAULT_RELAYS = {
            "wss://relay.damus.io",
            "wss://nos.lol",
            "wss://relay.nostr.band",
            "wss://purplepag.es"
    };

    /** Addressable/replaceable application-data kind used for account blobs. */
    public static final int KIND_APP_DATA = 30078;

    private static final int MAX_MESSAGE_BYTES = 2 * 1024 * 1024;
    private static final SecureRandom RANDOM = new SecureRandom();

    // ------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------

    /**
     * X-only public key (64 lowercase hex chars) for a 32-byte seed.
     * The private key is seed mod curve order (forced non-zero).
     * Returns null for a null / wrong-length seed.
     */
    public static String pubkeyHexFromSeed(byte[] seed32) {
        try {
            BigInteger priv = privFromSeed(seed32);
            if (priv == null) return null;
            BigInteger[] pub = toAffine(scalarMult(priv, G_X, G_Y));
            if (pub == null) return null;
            return hex(bytes32(pub[0]));
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Publishes a signed replaceable event with tags
     * [["d",dTag],["t","xiongliao"]] to all relays in parallel.
     * Returns true if at least one relay replies OK true before the
     * per-relay deadline. Never throws.
     */
    public static boolean publish(String[] relays, byte[] seed32, int kind, String dTag,
                                  String content, int timeoutMsPerRelay) {
        try {
            if (dTag == null || content == null) return false;
            if (content.getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES / 2) {
                return false;
            }
            final String eventJson = buildEventJson(seed32, kind, dTag, content,
                    System.currentTimeMillis() / 1000L);
            if (eventJson == null) return false;
            final String eventId = extractId(eventJson);
            final int timeout = clampTimeout(timeoutMsPerRelay);
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (final String relay : relayList(relays)) {
                tasks.add(() -> publishToRelay(relay, eventJson, eventId, timeout));
            }
            if (tasks.isEmpty()) return false;
            ExecutorService pool = Executors.newFixedThreadPool(
                    Math.min(tasks.size(), 8), r -> {
                        Thread t = new Thread(r, "nostr-publish");
                        t.setDaemon(true);
                        return t;
                    });
            try {
                List<Future<Boolean>> futures = pool.invokeAll(tasks,
                        timeout + 3000L, TimeUnit.MILLISECONDS);
                for (Future<Boolean> f : futures) {
                    try {
                        if (f.isDone() && !f.isCancelled() && Boolean.TRUE.equals(f.get())) {
                            return true;
                        }
                    } catch (Exception ignored) {
                        // one relay failing never fails the publish
                    }
                }
                return false;
            } finally {
                pool.shutdownNow();
            }
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Fetches the newest valid event for (author, kind, dTag) across relays
     * and returns its content, or null if none verifies. Never throws.
     */
    public static String fetch(String[] relays, String authorPubHex, int kind, String dTag,
                               int timeoutMsPerRelay) {
        try {
            if (authorPubHex == null || dTag == null) return null;
            List<Event> events = fetchEvents(relays, authorPubHex.toLowerCase(), kind, dTag,
                    5, clampTimeout(timeoutMsPerRelay));
            if (events.isEmpty()) return null;
            return events.get(0).content;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Fetches valid events for (kind, dTag) from any author (used for the
     * public discovery author, where authorship proves nothing and the
     * caller must verify each card's inner signature). Contents are
     * de-duplicated, newest first. Returns an empty list on failure.
     * Never throws.
     */
    public static List<String> fetchByDTag(String[] relays, int kind, String dTag,
                                           int timeoutMsPerRelay) {
        List<String> out = new ArrayList<>();
        try {
            if (dTag == null) return out;
            List<Event> events = fetchEvents(relays, null, kind, dTag,
                    20, clampTimeout(timeoutMsPerRelay));
            LinkedHashSet<String> seen = new LinkedHashSet<>();
            for (Event e : events) {
                if (seen.add(e.content)) out.add(e.content);
            }
        } catch (Throwable t) {
            // return whatever was collected (possibly empty)
        }
        return out;
    }

    /**
     * Local self-test (no network): known generator point, BIP-340
     * sign/verify roundtrip with tamper rejection, NIP-01 serialization
     * escaping, and event build/parse/verify roundtrip.
     */
    public static boolean selfTest() {
        try {
            // Private key 1 must give the generator x-coordinate.
            byte[] one = new byte[32];
            one[31] = 1;
            if (!"79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"
                    .equals(pubkeyHexFromSeed(one))) return false;

            byte[] seed = new byte[32];
            for (int i = 0; i < 32; i++) seed[i] = (byte) (i + 1);
            BigInteger priv = privFromSeed(seed);
            BigInteger[] pub = toAffine(scalarMult(priv, G_X, G_Y));
            byte[] msg = sha256("xiongliao self test".getBytes(StandardCharsets.UTF_8));
            byte[] sig = schnorrSign(priv, msg);
            if (sig == null || sig.length != 64) return false;
            if (!schnorrVerify(bytes32(pub[0]), msg, sig)) return false;
            byte[] badMsg = msg.clone();
            badMsg[0] ^= 1;
            if (schnorrVerify(bytes32(pub[0]), badMsg, sig)) return false;
            byte[] badSig = sig.clone();
            badSig[40] ^= 1;
            if (schnorrVerify(bytes32(pub[0]), msg, badSig)) return false;
            if (schnorrVerify(bytes32(G_X), msg, sig)) return false;

            // NIP-01 serialization escaping must be exact.
            List<String[]> tags = new ArrayList<>();
            tags.add(new String[]{"d", "xl-test"});
            tags.add(new String[]{"t", "xiongliao"});
            String serialized = serializeForId(
                    "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798",
                    1700000000L, KIND_APP_DATA, tags, "a\"b\\c\nd\u0001e");
            String expected = "[0,\"79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798\""
                    + ",1700000000,30078,[[\"d\",\"xl-test\"],[\"t\",\"xiongliao\"]]"
                    + ",\"a\\\"b\\\\c\\nd\\u0001e\"]";
            if (!expected.equals(serialized)) return false;

            // Full event roundtrip through the JSON parser + verifier.
            String content = "{\"hello\":\"雄聊 \\\"world\\\"\\n\"}";
            String eventJson = buildEventJson(seed, KIND_APP_DATA, "xl-test", content,
                    System.currentTimeMillis() / 1000L);
            if (eventJson == null) return false;
            Object parsed = Json.parse(eventJson);
            Event ev = verifyEvent(parsed, pubkeyHexFromSeed(seed), KIND_APP_DATA, "xl-test");
            if (ev == null || !content.equals(ev.content)) return false;
            // Wrong author / kind / d-tag must be rejected.
            if (verifyEvent(parsed, hex(bytes32(G_X)), KIND_APP_DATA, "xl-test") != null) {
                return false;
            }
            if (verifyEvent(parsed, null, 1, "xl-test") != null) return false;
            if (verifyEvent(parsed, null, KIND_APP_DATA, "other") != null) return false;
            // Tampered content must be rejected (id no longer matches).
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) parsed;
            map.put("content", content + " ");
            if (verifyEvent(map, null, KIND_APP_DATA, "xl-test") != null) return false;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Relay operations
    // ------------------------------------------------------------------

    private static int clampTimeout(int timeoutMs) {
        if (timeoutMs <= 0) return 8000;
        return Math.max(1000, Math.min(timeoutMs, 60000));
    }

    private static List<String> relayList(String[] relays) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (relays != null) {
            for (String r : relays) {
                if (r != null && !r.trim().isEmpty()) set.add(r.trim());
            }
        }
        if (set.isEmpty()) set.addAll(Arrays.asList(DEFAULT_RELAYS));
        return new ArrayList<>(set);
    }

    private static boolean publishToRelay(String relay, String eventJson, String eventId,
                                          int timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        WsClient ws = null;
        try {
            ws = WsClient.connect(relay, deadline);
            ws.sendText("[\"EVENT\"," + eventJson + "]");
            while (System.currentTimeMillis() < deadline) {
                String msg = ws.readText(deadline);
                if (msg == null) return false;
                Object parsed = Json.parse(msg);
                if (!(parsed instanceof List)) continue;
                List<?> arr = (List<?>) parsed;
                if (arr.size() >= 3 && "OK".equals(arr.get(0))
                        && eventId.equals(arr.get(1))) {
                    return Boolean.TRUE.equals(arr.get(2));
                }
                // NOTICE / AUTH / anything else: keep waiting for our OK.
            }
            return false;
        } catch (Throwable t) {
            return false;
        } finally {
            closeQuietly(ws);
        }
    }

    private static List<Event> fetchEvents(String[] relays, final String authorPubHex,
                                           final int kind, final String dTag, final int limit,
                                           final int timeoutMs) {
        List<Callable<List<Event>>> tasks = new ArrayList<>();
        for (final String relay : relayList(relays)) {
            tasks.add(() -> fetchFromRelay(relay, authorPubHex, kind, dTag, limit, timeoutMs));
        }
        List<Event> all = new ArrayList<>();
        if (tasks.isEmpty()) return all;
        ExecutorService pool = Executors.newFixedThreadPool(
                Math.min(tasks.size(), 8), r -> {
                    Thread t = new Thread(r, "nostr-fetch");
                    t.setDaemon(true);
                    return t;
                });
        try {
            List<Future<List<Event>>> futures = pool.invokeAll(tasks,
                    timeoutMs + 3000L, TimeUnit.MILLISECONDS);
            for (Future<List<Event>> f : futures) {
                try {
                    if (f.isDone() && !f.isCancelled()) {
                        List<Event> got = f.get();
                        if (got != null) all.addAll(got);
                    }
                } catch (Exception ignored) {
                    // one relay failing never fails the fetch
                }
            }
        } catch (Throwable t) {
            // fall through with whatever was collected
        } finally {
            pool.shutdownNow();
        }
        // Newest first; NIP-01 replaceable tie-break: lowest id wins.
        Collections.sort(all, new Comparator<Event>() {
            @Override
            public int compare(Event a, Event b) {
                if (a.createdAt != b.createdAt) {
                    return a.createdAt > b.createdAt ? -1 : 1;
                }
                return a.id.compareTo(b.id);
            }
        });
        return all;
    }

    private static List<Event> fetchFromRelay(String relay, String authorPubHex, int kind,
                                              String dTag, int limit, int timeoutMs) {
        List<Event> out = new ArrayList<>();
        long deadline = System.currentTimeMillis() + timeoutMs;
        String subId = "xl" + hex(randomBytes(6));
        WsClient ws = null;
        try {
            ws = WsClient.connect(relay, deadline);
            StringBuilder filter = new StringBuilder();
            filter.append("{\"kinds\":[").append(kind).append(']');
            if (authorPubHex != null) {
                filter.append(",\"authors\":[").append(jsonString(authorPubHex)).append(']');
            }
            filter.append(",\"#d\":[").append(jsonString(dTag)).append(']');
            filter.append(",\"limit\":").append(limit).append('}');
            ws.sendText("[\"REQ\"," + jsonString(subId) + "," + filter + "]");
            while (System.currentTimeMillis() < deadline) {
                String msg = ws.readText(deadline);
                if (msg == null) break;
                Object parsed = Json.parse(msg);
                if (!(parsed instanceof List)) continue;
                List<?> arr = (List<?>) parsed;
                if (arr.size() >= 2 && "EOSE".equals(arr.get(0))
                        && subId.equals(arr.get(1))) {
                    break;
                }
                if (arr.size() >= 2 && "CLOSED".equals(arr.get(0))
                        && subId.equals(arr.get(1))) {
                    break;
                }
                if (arr.size() >= 3 && "EVENT".equals(arr.get(0))
                        && subId.equals(arr.get(1))) {
                    Event ev = verifyEvent(arr.get(2), authorPubHex, kind, dTag);
                    if (ev != null) out.add(ev);
                    if (out.size() >= 100) break; // sanity cap per relay
                }
                // NOTICE / AUTH / others are ignored.
            }
            try {
                ws.sendText("[\"CLOSE\"," + jsonString(subId) + "]");
            } catch (Throwable ignored) {
                // closing anyway
            }
        } catch (Throwable t) {
            // return whatever verified events arrived before the failure
        } finally {
            closeQuietly(ws);
        }
        return out;
    }

    private static void closeQuietly(Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Throwable ignored) {
                // nothing useful to do
            }
        }
    }

    private static byte[] randomBytes(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }

    // ------------------------------------------------------------------
    // Event construction / verification (NIP-01)
    // ------------------------------------------------------------------

    private static final class Event {
        String id;
        String pubkey;
        long createdAt;
        int kind;
        String content;
    }

    private static String buildEventJson(byte[] seed32, int kind, String dTag, String content,
                                         long createdAt) {
        try {
            BigInteger priv = privFromSeed(seed32);
            if (priv == null) return null;
            BigInteger[] pub = toAffine(scalarMult(priv, G_X, G_Y));
            if (pub == null) return null;
            String pubHex = hex(bytes32(pub[0]));
            List<String[]> tags = new ArrayList<>();
            tags.add(new String[]{"d", dTag});
            tags.add(new String[]{"t", "xiongliao"});
            String serialized = serializeForId(pubHex, createdAt, kind, tags, content);
            byte[] idBytes = sha256(serialized.getBytes(StandardCharsets.UTF_8));
            byte[] sig = schnorrSign(priv, idBytes);
            if (sig == null) return null;
            StringBuilder sb = new StringBuilder();
            sb.append("{\"id\":").append(jsonString(hex(idBytes)));
            sb.append(",\"pubkey\":").append(jsonString(pubHex));
            sb.append(",\"created_at\":").append(createdAt);
            sb.append(",\"kind\":").append(kind);
            sb.append(",\"tags\":").append(tagsJson(tags));
            sb.append(",\"content\":").append(jsonString(content));
            sb.append(",\"sig\":").append(jsonString(hex(sig)));
            sb.append('}');
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String extractId(String eventJson) {
        // buildEventJson always emits "id" first as 64 hex chars.
        int start = eventJson.indexOf("\"id\":\"") + 6;
        return eventJson.substring(start, start + 64);
    }

    /**
     * Verifies a parsed event object: field types, kind / d-tag / author
     * match (when specified), recomputed id, and BIP-340 signature.
     * Returns null for anything invalid. Never throws.
     */
    private static Event verifyEvent(Object parsed, String expectedAuthor, int expectedKind,
                                     String expectedDTag) {
        try {
            if (!(parsed instanceof Map)) return null;
            Map<?, ?> m = (Map<?, ?>) parsed;
            Object idObj = m.get("id");
            Object pubObj = m.get("pubkey");
            Object sigObj = m.get("sig");
            Object contentObj = m.get("content");
            Object createdObj = m.get("created_at");
            Object kindObj = m.get("kind");
            Object tagsObj = m.get("tags");
            if (!(idObj instanceof String) || !(pubObj instanceof String)
                    || !(sigObj instanceof String) || !(contentObj instanceof String)
                    || !(createdObj instanceof Number) || !(kindObj instanceof Number)
                    || !(tagsObj instanceof List)) {
                return null;
            }
            String id = ((String) idObj).toLowerCase();
            String pub = ((String) pubObj).toLowerCase();
            String sig = ((String) sigObj).toLowerCase();
            String content = (String) contentObj;
            long createdAt = ((Number) createdObj).longValue();
            int kind = ((Number) kindObj).intValue();
            if (!isHex(id, 64) || !isHex(pub, 64) || !isHex(sig, 128)) return null;
            if (kind != expectedKind) return null;
            if (expectedAuthor != null && !expectedAuthor.equals(pub)) return null;
            long now = System.currentTimeMillis() / 1000L;
            // Reject absurd timestamps (also stops a public-author spammer
            // pinning a fake discovery card with a far-future created_at).
            if (createdAt < 1577836800L || createdAt > now + 86400L) return null;
            if (content.getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
                return null;
            }

            List<String[]> tags = new ArrayList<>();
            String firstDTag = null;
            for (Object tagObj : (List<?>) tagsObj) {
                if (!(tagObj instanceof List)) return null;
                List<?> tagList = (List<?>) tagObj;
                String[] tag = new String[tagList.size()];
                for (int i = 0; i < tagList.size(); i++) {
                    if (!(tagList.get(i) instanceof String)) return null;
                    tag[i] = (String) tagList.get(i);
                }
                if (tag.length >= 2 && "d".equals(tag[0]) && firstDTag == null) {
                    firstDTag = tag[1];
                }
                tags.add(tag);
            }
            if (expectedDTag != null && !expectedDTag.equals(firstDTag)) return null;

            String serialized = serializeForId(pub, createdAt, kind, tags, content);
            byte[] idBytes = sha256(serialized.getBytes(StandardCharsets.UTF_8));
            if (!hex(idBytes).equals(id)) return null;
            if (!schnorrVerify(unhex(pub), idBytes, unhex(sig))) return null;

            Event ev = new Event();
            ev.id = id;
            ev.pubkey = pub;
            ev.createdAt = createdAt;
            ev.kind = kind;
            ev.content = content;
            return ev;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Canonical NIP-01 serialization used for the event id. */
    private static String serializeForId(String pubHex, long createdAt, int kind,
                                         List<String[]> tags, String content) {
        StringBuilder sb = new StringBuilder();
        sb.append("[0,").append(jsonString(pubHex));
        sb.append(',').append(createdAt);
        sb.append(',').append(kind);
        sb.append(',').append(tagsJson(tags));
        sb.append(',').append(jsonString(content));
        sb.append(']');
        return sb.toString();
    }

    private static String tagsJson(List<String[]> tags) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < tags.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('[');
            String[] tag = tags.get(i);
            for (int j = 0; j < tag.length; j++) {
                if (j > 0) sb.append(',');
                sb.append(jsonString(tag[j]));
            }
            sb.append(']');
        }
        return sb.append(']').toString();
    }

    /**
     * JSON string literal with exactly the NIP-01 escaping rules: quote,
     * backslash, \b \f \n \r \t, other control chars as &#92;u00XX;
     * everything else (including non-ASCII) is emitted raw.
     */
    private static String jsonString(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.append('"').toString();
    }

    // ------------------------------------------------------------------
    // secp256k1 + BIP-340 Schnorr
    // ------------------------------------------------------------------

    private static final BigInteger P = new BigInteger(
            "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16);
    private static final BigInteger N = new BigInteger(
            "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16);
    private static final BigInteger G_X = new BigInteger(
            "79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16);
    private static final BigInteger G_Y = new BigInteger(
            "483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16);
    private static final BigInteger TWO = BigInteger.valueOf(2);
    private static final BigInteger THREE = BigInteger.valueOf(3);
    private static final BigInteger SEVEN = BigInteger.valueOf(7);

    /** Jacobian point (x = X/Z^2, y = Y/Z^3); inf flag for infinity. */
    private static final class Pt {
        final BigInteger x;
        final BigInteger y;
        final BigInteger z;
        final boolean inf;

        Pt(BigInteger x, BigInteger y, BigInteger z) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.inf = false;
        }

        private Pt() {
            this.x = BigInteger.ZERO;
            this.y = BigInteger.ONE;
            this.z = BigInteger.ZERO;
            this.inf = true;
        }

        static final Pt INF = new Pt();
    }

    private static BigInteger mod(BigInteger v) {
        BigInteger r = v.mod(P);
        return r;
    }

    private static Pt ptDouble(Pt a) {
        if (a.inf || a.y.signum() == 0) return Pt.INF;
        BigInteger y2 = mod(a.y.multiply(a.y));
        BigInteger s = mod(BigInteger.valueOf(4).multiply(a.x).multiply(y2));
        BigInteger m = mod(THREE.multiply(a.x).multiply(a.x));
        BigInteger x3 = mod(m.multiply(m).subtract(TWO.multiply(s)));
        BigInteger y3 = mod(m.multiply(s.subtract(x3))
                .subtract(BigInteger.valueOf(8).multiply(y2).multiply(y2)));
        BigInteger z3 = mod(TWO.multiply(a.y).multiply(a.z));
        return new Pt(x3, y3, z3);
    }

    /** Jacobian + affine (mixed addition). */
    private static Pt ptAddMixed(Pt a, BigInteger bx, BigInteger by) {
        if (a.inf) return new Pt(bx, by, BigInteger.ONE);
        BigInteger z2 = mod(a.z.multiply(a.z));
        BigInteger u2 = mod(bx.multiply(z2));
        BigInteger s2 = mod(by.multiply(a.z).multiply(z2));
        BigInteger h = mod(u2.subtract(a.x));
        BigInteger r = mod(s2.subtract(a.y));
        if (h.signum() == 0) {
            return r.signum() == 0 ? ptDouble(a) : Pt.INF;
        }
        BigInteger h2 = mod(h.multiply(h));
        BigInteger h3 = mod(h.multiply(h2));
        BigInteger v = mod(a.x.multiply(h2));
        BigInteger x3 = mod(r.multiply(r).subtract(h3).subtract(TWO.multiply(v)));
        BigInteger y3 = mod(r.multiply(v.subtract(x3)).subtract(a.y.multiply(h3)));
        BigInteger z3 = mod(a.z.multiply(h));
        return new Pt(x3, y3, z3);
    }

    /** Jacobian + Jacobian. */
    private static Pt ptAdd(Pt a, Pt b) {
        if (a.inf) return b;
        if (b.inf) return a;
        BigInteger z1z1 = mod(a.z.multiply(a.z));
        BigInteger z2z2 = mod(b.z.multiply(b.z));
        BigInteger u1 = mod(a.x.multiply(z2z2));
        BigInteger u2 = mod(b.x.multiply(z1z1));
        BigInteger s1 = mod(a.y.multiply(b.z).multiply(z2z2));
        BigInteger s2 = mod(b.y.multiply(a.z).multiply(z1z1));
        BigInteger h = mod(u2.subtract(u1));
        BigInteger r = mod(s2.subtract(s1));
        if (h.signum() == 0) {
            return r.signum() == 0 ? ptDouble(a) : Pt.INF;
        }
        BigInteger h2 = mod(h.multiply(h));
        BigInteger h3 = mod(h.multiply(h2));
        BigInteger v = mod(u1.multiply(h2));
        BigInteger x3 = mod(r.multiply(r).subtract(h3).subtract(TWO.multiply(v)));
        BigInteger y3 = mod(r.multiply(v.subtract(x3)).subtract(s1.multiply(h3)));
        BigInteger z3 = mod(a.z.multiply(b.z).multiply(h));
        return new Pt(x3, y3, z3);
    }

    private static Pt ptNegate(Pt a) {
        if (a.inf || a.y.signum() == 0) return a;
        return new Pt(a.x, P.subtract(a.y), a.z);
    }

    private static Pt scalarMult(BigInteger k, BigInteger bx, BigInteger by) {
        BigInteger scalar = k.mod(N);
        Pt result = Pt.INF;
        for (int i = scalar.bitLength() - 1; i >= 0; i--) {
            result = ptDouble(result);
            if (scalar.testBit(i)) {
                result = ptAddMixed(result, bx, by);
            }
        }
        return result;
    }

    /** Returns {x, y} affine, or null for infinity. */
    private static BigInteger[] toAffine(Pt a) {
        if (a.inf) return null;
        BigInteger zInv = a.z.modInverse(P);
        BigInteger zInv2 = mod(zInv.multiply(zInv));
        BigInteger zInv3 = mod(zInv2.multiply(zInv));
        return new BigInteger[]{mod(a.x.multiply(zInv2)), mod(a.y.multiply(zInv3))};
    }

    /** Lifts an x coordinate to the point with even y, or null if none. */
    private static BigInteger[] liftX(BigInteger x) {
        if (x.signum() < 0 || x.compareTo(P) >= 0) return null;
        BigInteger ySq = mod(x.multiply(x).multiply(x).add(SEVEN));
        BigInteger y = ySq.modPow(P.add(BigInteger.ONE).divide(BigInteger.valueOf(4)), P);
        if (!mod(y.multiply(y)).equals(ySq)) return null;
        if (y.testBit(0)) y = P.subtract(y);
        return new BigInteger[]{x, y};
    }

    private static BigInteger privFromSeed(byte[] seed32) {
        if (seed32 == null || seed32.length != 32) return null;
        BigInteger priv = new BigInteger(1, seed32).mod(N);
        if (priv.signum() == 0) priv = BigInteger.ONE;
        return priv;
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static byte[] taggedHash(String tag, byte[]... parts) {
        byte[] tagHash = sha256(tag.getBytes(StandardCharsets.UTF_8));
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(tagHash);
            md.update(tagHash);
            for (byte[] part : parts) md.update(part);
            return md.digest();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** BIP-340 signing of a 32-byte message. Returns 64-byte sig or null. */
    private static byte[] schnorrSign(BigInteger priv, byte[] msg32) {
        try {
            BigInteger[] pub = toAffine(scalarMult(priv, G_X, G_Y));
            if (pub == null) return null;
            BigInteger d = pub[1].testBit(0) ? N.subtract(priv) : priv;
            byte[] pubX = bytes32(pub[0]);
            for (int attempt = 0; attempt < 4; attempt++) {
                byte[] aux = randomBytes(32);
                byte[] auxHash = taggedHash("BIP0340/aux", aux);
                byte[] dBytes = bytes32(d);
                byte[] t = new byte[32];
                for (int i = 0; i < 32; i++) t[i] = (byte) (dBytes[i] ^ auxHash[i]);
                BigInteger k0 = new BigInteger(1,
                        taggedHash("BIP0340/nonce", t, pubX, msg32)).mod(N);
                if (k0.signum() == 0) continue;
                BigInteger[] rPt = toAffine(scalarMult(k0, G_X, G_Y));
                if (rPt == null) continue;
                BigInteger k = rPt[1].testBit(0) ? N.subtract(k0) : k0;
                byte[] rX = bytes32(rPt[0]);
                BigInteger e = new BigInteger(1,
                        taggedHash("BIP0340/challenge", rX, pubX, msg32)).mod(N);
                BigInteger s = k.add(e.multiply(d)).mod(N);
                byte[] sig = new byte[64];
                System.arraycopy(rX, 0, sig, 0, 32);
                System.arraycopy(bytes32(s), 0, sig, 32, 32);
                // BIP-340 recommends verifying before releasing the signature.
                if (schnorrVerify(pubX, msg32, sig)) return sig;
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** BIP-340 verification. Never throws. */
    private static boolean schnorrVerify(byte[] pubX32, byte[] msg32, byte[] sig64) {
        try {
            if (pubX32 == null || pubX32.length != 32 || msg32 == null
                    || sig64 == null || sig64.length != 64) {
                return false;
            }
            BigInteger[] pub = liftX(new BigInteger(1, pubX32));
            if (pub == null) return false;
            BigInteger r = new BigInteger(1, Arrays.copyOfRange(sig64, 0, 32));
            BigInteger s = new BigInteger(1, Arrays.copyOfRange(sig64, 32, 64));
            if (r.compareTo(P) >= 0 || s.compareTo(N) >= 0) return false;
            BigInteger e = new BigInteger(1, taggedHash("BIP0340/challenge",
                    Arrays.copyOfRange(sig64, 0, 32), pubX32, msg32)).mod(N);
            Pt result = ptAdd(scalarMult(s, G_X, G_Y),
                    ptNegate(scalarMult(e, pub[0], pub[1])));
            BigInteger[] rPt = toAffine(result);
            if (rPt == null) return false;
            return !rPt[1].testBit(0) && rPt[0].equals(r);
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Hex helpers
    // ------------------------------------------------------------------

    private static byte[] bytes32(BigInteger v) {
        byte[] raw = v.toByteArray();
        byte[] out = new byte[32];
        int srcPos = Math.max(0, raw.length - 32);
        int len = Math.min(raw.length, 32);
        System.arraycopy(raw, srcPos, out, 32 - len, len);
        return out;
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    private static boolean isHex(String s, int expectedLen) {
        if (s == null || s.length() != expectedLen) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!ok) return false;
        }
        return true;
    }

    private static byte[] unhex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Minimal RFC 6455 WebSocket client (wss, plus ws for local testing)
    // ------------------------------------------------------------------

    private static final class WsClient implements Closeable {
        private final Socket socket;
        private final BufferedInputStream in;
        private final OutputStream out;

        private WsClient(Socket socket) throws IOException {
            this.socket = socket;
            this.in = new BufferedInputStream(socket.getInputStream(), 8192);
            this.out = socket.getOutputStream();
        }

        static WsClient connect(String url, long deadlineMs) throws Exception {
            URI uri = new URI(url);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            boolean secure = "wss".equals(scheme);
            if (!secure && !"ws".equals(scheme)) {
                throw new IOException("unsupported relay scheme: " + scheme);
            }
            String host = uri.getHost();
            if (host == null) throw new IOException("relay URL has no host");
            int port = uri.getPort() >= 0 ? uri.getPort() : (secure ? 443 : 80);
            String path = uri.getRawPath();
            if (path == null || path.isEmpty()) path = "/";
            if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();

            Socket socket;
            if (secure) {
                SSLSocket ssl = (SSLSocket) SSLSocketFactory.getDefault().createSocket();
                SSLParameters params = ssl.getSSLParameters();
                params.setEndpointIdentificationAlgorithm("HTTPS");
                if (!isIpLiteral(host)) {
                    params.setServerNames(Collections.singletonList(new SNIHostName(host)));
                }
                ssl.setSSLParameters(params);
                socket = ssl;
            } else {
                socket = new Socket();
            }
            try {
                socket.setTcpNoDelay(true);
                int remaining = remainingMs(deadlineMs);
                socket.connect(new InetSocketAddress(host, port), remaining);
                socket.setSoTimeout(remainingMs(deadlineMs));
                if (socket instanceof SSLSocket) {
                    ((SSLSocket) socket).startHandshake();
                }
                WsClient ws = new WsClient(socket);
                ws.handshake(host, port, secure, path, deadlineMs);
                return ws;
            } catch (Exception e) {
                try {
                    socket.close();
                } catch (Exception ignored) {
                    // already failing
                }
                throw e;
            }
        }

        private static boolean isIpLiteral(String host) {
            for (int i = 0; i < host.length(); i++) {
                char c = host.charAt(i);
                if (!((c >= '0' && c <= '9') || c == '.' || c == ':')) return false;
            }
            return true;
        }

        private void handshake(String host, int port, boolean secure, String path,
                               long deadlineMs) throws Exception {
            String key = java.util.Base64.getEncoder().encodeToString(randomBytes(16));
            String hostHeader = host.contains(":") ? "[" + host + "]" : host;
            if ((secure && port != 443) || (!secure && port != 80)) {
                hostHeader += ":" + port;
            }
            String request = "GET " + path + " HTTP/1.1\r\n"
                    + "Host: " + hostHeader + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + key + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "User-Agent: XiongLiao/1.0\r\n"
                    + "\r\n";
            out.write(request.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            ByteArrayOutputStream header = new ByteArrayOutputStream();
            int matched = 0;
            byte[] terminator = {'\r', '\n', '\r', '\n'};
            while (matched < 4) {
                socket.setSoTimeout(remainingMs(deadlineMs));
                int b = in.read();
                if (b < 0) throw new IOException("relay closed during handshake");
                header.write(b);
                if (header.size() > 16384) throw new IOException("handshake header too large");
                matched = (b == terminator[matched]) ? matched + 1
                        : (b == '\r' ? 1 : 0);
            }
            String head = new String(header.toByteArray(), StandardCharsets.US_ASCII);
            String[] lines = head.split("\r\n");
            if (lines.length == 0 || !lines[0].contains(" 101")) {
                throw new IOException("websocket upgrade refused: "
                        + (lines.length == 0 ? "" : lines[0]));
            }
            String expectedAccept = java.util.Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-1").digest(
                            (key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")
                                    .getBytes(StandardCharsets.US_ASCII)));
            boolean acceptOk = false;
            for (String line : lines) {
                int colon = line.indexOf(':');
                if (colon > 0 && line.substring(0, colon).trim()
                        .equalsIgnoreCase("Sec-WebSocket-Accept")) {
                    acceptOk = expectedAccept.equals(line.substring(colon + 1).trim());
                }
            }
            if (!acceptOk) throw new IOException("bad Sec-WebSocket-Accept");
        }

        synchronized void sendText(String text) throws IOException {
            sendFrame(0x1, text.getBytes(StandardCharsets.UTF_8));
        }

        private synchronized void sendFrame(int opcode, byte[] payload) throws IOException {
            ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 14);
            frame.write(0x80 | opcode);
            byte[] mask = randomBytes(4);
            if (payload.length < 126) {
                frame.write(0x80 | payload.length);
            } else if (payload.length <= 0xffff) {
                frame.write(0x80 | 126);
                frame.write((payload.length >>> 8) & 0xff);
                frame.write(payload.length & 0xff);
            } else {
                frame.write(0x80 | 127);
                long len = payload.length;
                for (int i = 7; i >= 0; i--) frame.write((int) (len >>> (8 * i)) & 0xff);
            }
            frame.write(mask);
            for (int i = 0; i < payload.length; i++) {
                frame.write(payload[i] ^ mask[i % 4]);
            }
            out.write(frame.toByteArray());
            out.flush();
        }

        /**
         * Reads one complete text message, reassembling fragments and
         * answering pings. Returns null on close frame / EOF / timeout.
         */
        String readText(long deadlineMs) {
            ByteArrayOutputStream fragments = null;
            try {
                while (true) {
                    byte[] head = readFully(2, deadlineMs);
                    boolean fin = (head[0] & 0x80) != 0;
                    int opcode = head[0] & 0x0f;
                    boolean masked = (head[1] & 0x80) != 0;
                    long len = head[1] & 0x7f;
                    if (len == 126) {
                        byte[] ext = readFully(2, deadlineMs);
                        len = ((ext[0] & 0xff) << 8) | (ext[1] & 0xff);
                    } else if (len == 127) {
                        byte[] ext = readFully(8, deadlineMs);
                        len = 0;
                        for (byte b : ext) len = (len << 8) | (b & 0xff);
                    }
                    if (len < 0 || len > MAX_MESSAGE_BYTES) return null;
                    byte[] mask = masked ? readFully(4, deadlineMs) : null;
                    byte[] payload = readFully((int) len, deadlineMs);
                    if (mask != null) {
                        for (int i = 0; i < payload.length; i++) {
                            payload[i] ^= mask[i % 4];
                        }
                    }
                    switch (opcode) {
                        case 0x8: // close
                            return null;
                        case 0x9: // ping -> pong with identical payload
                            try {
                                sendFrame(0xA, payload);
                            } catch (IOException ignored) {
                                return null;
                            }
                            break;
                        case 0xA: // pong: ignore
                            break;
                        case 0x1: // text
                        case 0x2: // binary (relays should not send; treat as text)
                            if (fragments != null) return null; // protocol error
                            if (fin) return new String(payload, StandardCharsets.UTF_8);
                            fragments = new ByteArrayOutputStream();
                            fragments.write(payload);
                            break;
                        case 0x0: // continuation
                            if (fragments == null) return null; // protocol error
                            fragments.write(payload);
                            if (fragments.size() > MAX_MESSAGE_BYTES) return null;
                            if (fin) {
                                return new String(fragments.toByteArray(),
                                        StandardCharsets.UTF_8);
                            }
                            break;
                        default:
                            return null; // unknown opcode
                    }
                }
            } catch (IOException e) {
                return null;
            }
        }

        private byte[] readFully(int n, long deadlineMs) throws IOException {
            byte[] buf = new byte[n];
            int off = 0;
            while (off < n) {
                socket.setSoTimeout(remainingMs(deadlineMs));
                int read = in.read(buf, off, n - off);
                if (read < 0) throw new IOException("relay closed connection");
                off += read;
            }
            return buf;
        }

        private static int remainingMs(long deadlineMs) throws SocketTimeoutException {
            long remaining = deadlineMs - System.currentTimeMillis();
            if (remaining <= 0) throw new SocketTimeoutException("relay deadline exceeded");
            return (int) Math.min(remaining, Integer.MAX_VALUE);
        }

        @Override
        public void close() {
            try {
                sendFrame(0x8, new byte[0]);
            } catch (Throwable ignored) {
                // peer may already be gone
            }
            try {
                socket.close();
            } catch (Throwable ignored) {
                // nothing useful to do
            }
        }
    }

    // ------------------------------------------------------------------
    // Minimal JSON parser (objects, arrays, strings, numbers, literals)
    // ------------------------------------------------------------------

    private static final class Json {
        private final String s;
        private int pos;

        private Json(String s) {
            this.s = s;
        }

        /** Parses JSON text; returns Map/List/String/Long/Double/Boolean/null. */
        static Object parse(String text) {
            if (text == null) return null;
            try {
                Json parser = new Json(text);
                Object value = parser.parseValue(0);
                parser.skipWhitespace();
                if (parser.pos != parser.s.length()) return null;
                return value;
            } catch (Throwable t) {
                return null;
            }
        }

        private void skipWhitespace() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++;
                else break;
            }
        }

        private Object parseValue(int depth) {
            if (depth > 64) throw new IllegalArgumentException("JSON too deep");
            skipWhitespace();
            if (pos >= s.length()) throw new IllegalArgumentException("unexpected end");
            char c = s.charAt(pos);
            switch (c) {
                case '{': return parseObject(depth);
                case '[': return parseArray(depth);
                case '"': return parseString();
                case 't': expect("true"); return Boolean.TRUE;
                case 'f': expect("false"); return Boolean.FALSE;
                case 'n': expect("null"); return null;
                default: return parseNumber();
            }
        }

        private void expect(String literal) {
            if (!s.startsWith(literal, pos)) {
                throw new IllegalArgumentException("bad literal");
            }
            pos += literal.length();
        }

        private Map<String, Object> parseObject(int depth) {
            Map<String, Object> map = new LinkedHashMap<>();
            pos++; // '{'
            skipWhitespace();
            if (pos < s.length() && s.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                String key = parseString();
                skipWhitespace();
                if (pos >= s.length() || s.charAt(pos) != ':') {
                    throw new IllegalArgumentException("expected ':'");
                }
                pos++;
                map.put(key, parseValue(depth + 1));
                skipWhitespace();
                if (pos >= s.length()) throw new IllegalArgumentException("unterminated object");
                char c = s.charAt(pos);
                if (c == ',') {
                    pos++;
                } else if (c == '}') {
                    pos++;
                    return map;
                } else {
                    throw new IllegalArgumentException("expected ',' or '}'");
                }
            }
        }

        private List<Object> parseArray(int depth) {
            List<Object> list = new ArrayList<>();
            pos++; // '['
            skipWhitespace();
            if (pos < s.length() && s.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (true) {
                list.add(parseValue(depth + 1));
                skipWhitespace();
                if (pos >= s.length()) throw new IllegalArgumentException("unterminated array");
                char c = s.charAt(pos);
                if (c == ',') {
                    pos++;
                } else if (c == ']') {
                    pos++;
                    return list;
                } else {
                    throw new IllegalArgumentException("expected ',' or ']'");
                }
            }
        }

        private String parseString() {
            if (pos >= s.length() || s.charAt(pos) != '"') {
                throw new IllegalArgumentException("expected string");
            }
            pos++;
            StringBuilder sb = new StringBuilder();
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= s.length()) break;
                    char esc = s.charAt(pos++);
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > s.length()) {
                                throw new IllegalArgumentException("bad unicode escape");
                            }
                            sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                            pos += 4;
                            break;
                        default:
                            throw new IllegalArgumentException("bad escape");
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("unterminated string");
        }

        private Number parseNumber() {
            int start = pos;
            if (pos < s.length() && s.charAt(pos) == '-') pos++;
            boolean floating = false;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c >= '0' && c <= '9') {
                    pos++;
                } else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') {
                    if (c == '.' || c == 'e' || c == 'E') floating = true;
                    pos++;
                } else {
                    break;
                }
            }
            if (start == pos) throw new IllegalArgumentException("bad value");
            String num = s.substring(start, pos);
            try {
                return floating ? (Number) Double.valueOf(num) : (Number) Long.valueOf(num);
            } catch (NumberFormatException e) {
                return Double.valueOf(num);
            }
        }
    }
}
