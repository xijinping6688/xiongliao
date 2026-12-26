package com.xiongliao.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Encrypted-at-rest JSON store. Whole state is AES-GCM encrypted with an
 * Android Keystore key. Media blobs are encrypted the same way.
 */
public final class Store {
    private static Store instance;

    /** Process-wide singleton so Activity and RelayService share one state. */
    public static synchronized Store get(Context ctx) {
        if (instance == null) instance = new Store(ctx.getApplicationContext());
        return instance;
    }

    public JSONObject root;
    private final Context ctx;
    private final File file;

    public Store(Context ctx) {
        this.ctx = ctx;
        this.file = new File(ctx.getFilesDir(), "data.enc");
        this.root = load();
        migrate();
    }

    private JSONObject load() {
        try {
            if (file.exists() && file.length() > 12) {
                byte[] blob = readAll(file);
                byte[] plain = Crypto.storeDecrypt(blob);
                return new JSONObject(new String(plain, StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {}
        return fresh();
    }

    private JSONObject fresh() {
        JSONObject r = new JSONObject();
        try {
            r.put("identity", JSONObject.NULL);
            r.put("contacts", new JSONArray());
            r.put("chats", new JSONArray());
            r.put("messages", new JSONArray());
            JSONObject settings = new JSONObject();
            settings.put("screenshotProtection", false);
            settings.put("readReceipts", false);
            settings.put("typing", false);
            settings.put("onlineStatus", false);
            settings.put("lastSeen", false);
            settings.put("relayEnabled", true);
            settings.put("lanEnabled", true);
            settings.put("pinHash", "");
            settings.put("vaultPinHash", "");
            settings.put("accent", "gold");
            settings.put("fontScale", 1.0);
            settings.put("discoverable", false);
            settings.put("loginFails", 0);
            settings.put("loginLockoutUntil", 0);
            settings.put("relays", defaultRelays());
            r.put("settings", settings);
            r.put("seenBundles", new JSONArray());
            r.put("relaySince", 0);
            r.put("version", 2);
            r.put("moments", new JSONArray());
            r.put("vault", new JSONArray());
            r.put("scheduled", new JSONArray());
            r.put("inbox", new JSONArray());
            r.put("accountBlobs", new JSONObject());
        } catch (Exception ignored) {}
        return r;
    }

    /** Migration-safe defaults: new fields are added, old data is preserved
     *  across app updates (vault, moments, scheduled, inbox, account blobs). */
    private void migrate() {
        try {
            if (!root.has("version")) root.put("version", 2);
            String[] arrays = {"contacts","chats","messages","seenBundles","moments","vault","scheduled","inbox"};
            for (String k : arrays) if (root.optJSONArray(k) == null) root.put(k, new JSONArray());
            if (root.optJSONObject("accountBlobs") == null) root.put("accountBlobs", new JSONObject());
            JSONObject st = root.optJSONObject("settings");
            if (st == null) { st = new JSONObject(); root.put("settings", st); }
            // v0.1 fix: screenshots allowed by default (bug reports). Old installs
            // had it forced on; reset once unless user re-enables after this update.
            if (!st.optBoolean("screenshotChoiceV5", false)) st.put("screenshotProtection", false);
            if (!st.has("relayEnabled")) st.put("relayEnabled", true);
            if (!st.has("lanEnabled")) st.put("lanEnabled", true);
            if (!st.has("pinHash")) st.put("pinHash", "");
            if (!st.has("vaultPinHash")) st.put("vaultPinHash", "");
            if (!st.has("accent")) st.put("accent", "gold");
            if (!st.has("fontScale")) st.put("fontScale", 1.0);
            if (!st.has("discoverable")) st.put("discoverable", false);
            if (st.optJSONArray("customWallpapers") == null) st.put("customWallpapers", new JSONArray());
            if (!st.has("loginFails")) st.put("loginFails", 0);
            if (!st.has("loginLockoutUntil")) st.put("loginLockoutUntil", 0);
            JSONArray existingRelays = st.optJSONArray("relays");
            if (existingRelays == null || existingRelays.length() == 0
                    || (existingRelays.length() == 1
                        && "https://ntfy.sh".equals(existingRelays.optString(0)))) {
                st.put("relays", defaultRelays());
            }
        } catch (Exception ignored) {}
    }

    /** Multiple public relays from different providers/countries with
     *  automatic failover, so one blocked/slow relay does not stop delivery. */
    public static JSONArray defaultRelays() {
        JSONArray relays = new JSONArray();
        relays.put("https://ntfy.sh");
        relays.put("https://ntfy.envs.net");
        relays.put("https://ntfy.adminforge.de");
        relays.put("https://ntfy.tedomum.fr");
        relays.put("https://ntfy.jae.fi");
        return relays;
    }

    public JSONArray moments() { return root.optJSONArray("moments"); }
    public JSONArray vault() { return root.optJSONArray("vault"); }
    public JSONArray scheduled() { return root.optJSONArray("scheduled"); }
    public JSONArray inbox() { return root.optJSONArray("inbox"); }
    public JSONObject accountBlobs() { return root.optJSONObject("accountBlobs"); }

    private static final java.util.concurrent.ExecutorService WRITER =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "store-writer"); t.setDaemon(true); return t;
            });
    private long saveSeq = 0;
    private long writtenSeq = 0;

    /** Async coalesced save: snapshot JSON quickly, encrypt+write (Keystore)
     *  on a background thread so UI/login never block on storage crypto. */
    public void save() {
        final String snapshot;
        final long seq;
        synchronized (this) {
            snapshot = root.toString();
            seq = ++saveSeq;
        }
        WRITER.execute(() -> {
            synchronized (Store.this) {
                if (seq <= writtenSeq) return; // newer snapshot already written
                writtenSeq = seq;
            }
            writeEncrypted(snapshot.getBytes(StandardCharsets.UTF_8));
        });
    }

    /** Synchronous save for identity creation / logout-critical moments. */
    public void saveSync() {
        final String snapshot;
        synchronized (this) {
            snapshot = root.toString();
            writtenSeq = ++saveSeq;
        }
        writeEncrypted(snapshot.getBytes(StandardCharsets.UTF_8));
    }

    private final Object writeLock = new Object();
    private void writeEncrypted(byte[] plain) {
        synchronized (writeLock) { writeEncryptedLocked(plain); }
    }
    private void writeEncryptedLocked(byte[] plain) {
        try {
            byte[] blob = Crypto.storeEncrypt(plain);
            File tmp = new File(ctx.getFilesDir(), "data.enc.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(blob);
            }
            if (!tmp.renameTo(file)) {
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(blob);
                }
            }
        } catch (Exception ignored) {}
    }

    public static byte[] readAll(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) break;
                off += n;
            }
            return buf;
        }
    }

    // ---- accessors ----

    public JSONObject identity() {
        JSONObject id = root.optJSONObject("identity");
        return id;
    }

    public boolean hasIdentity() {
        JSONObject id = identity();
        return id != null && id.optString("pub", "").length() > 10;
    }

    public JSONArray contacts() { return root.optJSONArray("contacts"); }
    public JSONArray chats() { return root.optJSONArray("chats"); }
    public JSONArray messages() { return root.optJSONArray("messages"); }
    public JSONObject settings() { return root.optJSONObject("settings"); }

    public JSONObject findContact(String pub) {
        JSONArray a = contacts();
        for (int i = 0; i < a.length(); i++) {
            JSONObject c = a.optJSONObject(i);
            if (c != null && pub.equals(c.optString("pub"))) return c;
        }
        return null;
    }

    public JSONObject findChat(String id) {
        JSONArray a = chats();
        for (int i = 0; i < a.length(); i++) {
            JSONObject c = a.optJSONObject(i);
            if (c != null && id.equals(c.optString("id"))) return c;
        }
        return null;
    }

    public JSONObject findMessage(String id) {
        JSONArray a = messages();
        for (int i = 0; i < a.length(); i++) {
            JSONObject m = a.optJSONObject(i);
            if (m != null && id.equals(m.optString("id"))) return m;
        }
        return null;
    }

    public JSONObject dmChatFor(String pub) {
        JSONArray a = chats();
        for (int i = 0; i < a.length(); i++) {
            JSONObject c = a.optJSONObject(i);
            if (c != null && "dm".equals(c.optString("type")) && pub.equals(c.optString("peerPub"))) return c;
        }
        return null;
    }

    public static String newId() {
        return UUID.randomUUID().toString();
    }

    // ---- media blobs (encrypted) ----

    public File mediaDir() {
        File d = new File(ctx.getFilesDir(), "media");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Store media bytes encrypted; returns blob id. */
    public String putMedia(byte[] bytes) {
        String id = newId();
        try {
            byte[] blob = Crypto.storeEncrypt(bytes);
            try (FileOutputStream out = new FileOutputStream(new File(mediaDir(), id + ".enc"))) {
                out.write(blob);
            }
        } catch (Exception ignored) {}
        return id;
    }

    /** Delete an encrypted media blob (e.g. removed custom wallpaper). */
    public void deleteMedia(String id) {
        try {
            if (id == null || id.isEmpty()) return;
            File f = new File(mediaDir(), id + ".enc");
            if (f.exists()) f.delete();
        } catch (Exception ignored) {}
    }

    public byte[] getMedia(String id) {
        try {
            File f = new File(mediaDir(), id + ".enc");
            if (!f.exists()) return null;
            return Crypto.storeDecrypt(readAll(f));
        } catch (Exception e) {
            return null;
        }
    }

    /** Decrypt media into cache for external viewing/sharing. */
    public File mediaToCache(String id, String name) {
        try {
            byte[] bytes = getMedia(id);
            if (bytes == null) return null;
            File dir = new File(ctx.getCacheDir(), "share");
            if (!dir.exists()) dir.mkdirs();
            String safe = name == null || name.isEmpty() ? id : name.replaceAll("[^A-Za-z0-9._-]", "_");
            File f = new File(dir, safe);
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(bytes);
            }
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    public void wipeAll() {
        try {
            deleteRec(new File(ctx.getFilesDir(), "media"));
            deleteRec(new File(ctx.getCacheDir(), "share"));
            if (file.exists()) file.delete();
            Crypto.wipeStoreKey();
            root = fresh();
        } catch (Exception ignored) {}
    }

    private void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRec(k);
        }
        f.delete();
    }
}
