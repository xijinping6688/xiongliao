package com.xiongliao.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Foreground service that keeps the encrypted-relay subscription alive while
 * the app UI is gone, so offline delivery and incoming calls still arrive.
 *
 * Behaviour:
 *  - One worker thread per configured relay: relayPoll catch-up (advances
 *    relaySince), then a blocking relayStream subscription. When the stream
 *    drops (or after a 6h session cap) the worker loops back to poll first,
 *    so there are no gaps; overlaps are removed by seenBundles dedupe.
 *  - If MainActivity registered {@link #listener}, bundles go straight to it
 *    and the service does NOT queue or notify (MainActivity dedupes via
 *    seenBundles and posts its own notifications). This avoids doubles.
 *  - If no listener is registered (UI process gone / not started yet), the
 *    bundle is queued as a JSON string into store.root "inbox" (JSONArray of
 *    bundle strings), deduped by sha256 against "seenBundles" (the same
 *    check MainActivity.processBundle does) and against bundles already in
 *    the inbox. The hash is deliberately NOT added to seenBundles for a
 *    queued bundle: MainActivity.processInbox drains the inbox through
 *    processBundle, which adds the hash itself — pre-adding it here would
 *    make processBundle skip the queued bundle as a duplicate. A generic
 *    notification is posted, or a full-screen call notification for a fresh
 *    call-invite.
 *  - Every 6 hours the stored account blobs are republished to their ntfy
 *    topics so they do not expire from the relay cache.
 *
 * The service only ever handles end-to-end encrypted bundles; the single
 * exception is decrypting a dm bundle locally to detect a call-invite.
 */
public class RelayService extends Service {
    private static final String TAG = "RelayService";

    public interface Listener {
        void onBundle(String bundleJson, String source);
    }

    /** Registered by MainActivity while it is alive; may be null. */
    public static volatile Listener listener;

    /** Set by MainActivity on resume/pause. Informational for now: when a
     *  listener is registered the service never notifies, foreground or not,
     *  because MainActivity owns message/call notifications in that case. */
    public static volatile boolean appInForeground;
    /** For UI status pill: last relay success / failure epoch ms. */
    public static volatile long lastRelayOkAt = 0;
    public static volatile long lastRelayFailAt = 0;

    private static final String CHANNEL_RELAY = "relay";
    private static final String CHANNEL_MESSAGES = "messages";
    private static final String CHANNEL_CALLS = "calls";

    private static final int NOTIF_FOREGROUND = 1;
    private static final int NOTIF_MESSAGE = 1002;

    private static final long SUPERVISOR_TICK_MS = 15000;
    private static final long STREAM_SESSION_MS = 6L * 60 * 60 * 1000;
    private static final long REPUBLISH_INTERVAL_MS = 6L * 60 * 60 * 1000;
    private static final long REPUBLISH_RETRY_MS = 30L * 60 * 1000;
    private static final long CALL_FRESH_MS = 60000;
    private static final int SEEN_CAP = 500;   // mirrors MainActivity
    private static final int INBOX_CAP = 500;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread supervisor;
    private final Map<String, RelayWorker> workers = new HashMap<>();

    public static void start(Context ctx) {
        try {
            Intent i = new Intent(ctx, RelayService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
        } catch (Exception e) {
            // e.g. ForegroundServiceStartNotAllowedException when started
            // from the background on Android 12+; caller retries from a
            // foreground context / boot receiver exemption.
            Log.w(TAG, "start failed: " + e);
        }
    }

    public static void stop(Context ctx) {
        try {
            ctx.stopService(new Intent(ctx, RelayService.class));
        } catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createChannels();
        try {
            startForeground(NOTIF_FOREGROUND, foregroundNotification());
        } catch (Exception e) {
            // Missing FGS type/permission in the manifest lands here on
            // Android 14. Keep the worker running; integration must fix the
            // manifest (FOREGROUND_SERVICE + a foregroundServiceType).
            Log.w(TAG, "startForeground failed: " + e);
        }
        ensureSupervisor();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running.set(false);
        synchronized (workers) {
            for (RelayWorker w : workers.values()) w.stop.set(true);
            workers.clear();
        }
        if (supervisor != null) supervisor.interrupt();
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---- notification channels ----

    private void createChannels() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;

            NotificationChannel relay = new NotificationChannel(
                    CHANNEL_RELAY, "前台服务", NotificationManager.IMPORTANCE_LOW);
            relay.setDescription("保持加密中继连接，接收离线消息");
            relay.setShowBadge(false);
            relay.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
            nm.createNotificationChannel(relay);

            NotificationChannel messages = new NotificationChannel(
                    CHANNEL_MESSAGES, "新消息", NotificationManager.IMPORTANCE_HIGH);
            messages.setDescription("收到新的加密消息时提醒");
            messages.enableVibration(true);
            messages.setVibrationPattern(new long[]{0, 200, 100, 200});
            Uri msgSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (msgSound != null) {
                messages.setSound(msgSound, new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            }
            messages.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
            nm.createNotificationChannel(messages);

            NotificationChannel calls = new NotificationChannel(
                    CHANNEL_CALLS, "来电", NotificationManager.IMPORTANCE_HIGH);
            calls.setDescription("语音/视频来电提醒");
            calls.enableVibration(true);
            calls.setVibrationPattern(new long[]{0, 1000, 500, 1000, 500, 1000});
            Uri ring = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            if (ring != null) {
                calls.setSound(ring, new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            }
            calls.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(calls);
        } catch (Exception ignored) {}
    }

    private PendingIntent mainPendingIntent(int requestCode) {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, requestCode, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification foregroundNotification() {
        Notification.Builder b = new Notification.Builder(this, CHANNEL_RELAY)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("雄聊")
                .setContentText("正在接收加密消息 · 中继已连接")
                .setContentIntent(mainPendingIntent(0))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PRIVATE);
        if (Build.VERSION.SDK_INT >= 31) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return b.build();
    }

    private void notifyGenericMessage() {
        try {
            Notification n = new Notification.Builder(this, CHANNEL_MESSAGES)
                    .setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setContentTitle("新消息")
                    .setContentText("雄聊收到一条加密消息")
                    .setContentIntent(mainPendingIntent(1))
                    .setAutoCancel(true)
                    .setCategory(Notification.CATEGORY_MESSAGE)
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .build();
            NotificationManager nm = getSystemService(NotificationManager.class);
            // Without POST_NOTIFICATIONS (Android 13+) this silently no-ops;
            // the bundle is safely queued in the inbox either way.
            if (nm != null) nm.notify(NOTIF_MESSAGE, n);
        } catch (Exception ignored) {}
    }

    private void notifyIncomingCall(JSONObject bundle, JSONObject payload) {
        try {
            String peerPub = bundle.optString("from", "");
            String peerName = bundle.optString("name", "雄聊用户");
            if (peerName.isEmpty()) peerName = "雄聊用户";
            boolean video = payload.optBoolean("video", false);
            String callId = payload.optString("callId", "");
            String sdp = payload.optString("sdp", "");
            Intent i = CallManager.incomingIntent(this, peerPub, peerName, video, callId, sdp);
            if (i == null) {
                notifyGenericMessage();
                return;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int notifId = 2000 + (callId.hashCode() & 0x3fff);
            PendingIntent pi = PendingIntent.getActivity(this, notifId, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(this, CHANNEL_CALLS)
                    .setSmallIcon(android.R.drawable.sym_call_incoming)
                    .setContentTitle(peerName)
                    .setContentText(video ? "邀请你视频通话" : "邀请你语音通话")
                    .setContentIntent(pi)
                    .setFullScreenIntent(pi, true)
                    .setAutoCancel(true)
                    .setCategory(Notification.CATEGORY_CALL)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setTimeoutAfter(CALL_FRESH_MS)
                    .build();
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(notifId, n);
        } catch (Exception e) {
            notifyGenericMessage();
        }
    }

    // ---- bundle handling ----

    private void handleBundle(String bundleJson, String source) {
        Listener l = listener;
        if (l != null) {
            // MainActivity dedupes (seenBundles) and notifies itself; do not
            // also queue here or the bundle would be delivered twice.
            try {
                l.onBundle(bundleJson, source);
            } catch (Exception ignored) {}
            return;
        }
        Store store;
        try {
            store = Store.get(this);
        } catch (Exception e) {
            return;
        }
        if (store == null) return;

        JSONObject bundle = null;
        boolean queued = false;
        synchronized (store) {
            try {
                if (!store.hasIdentity()) return;
                String hash = Crypto.sha256Hex(bundleJson);
                JSONArray seen = store.root.optJSONArray("seenBundles");
                if (seen == null) {
                    seen = new JSONArray();
                    store.root.put("seenBundles", seen);
                }
                for (int i = 0; i < seen.length(); i++) {
                    if (hash.equals(seen.optString(i))) return;
                }
                JSONArray inbox = store.root.optJSONArray("inbox");
                if (inbox == null) {
                    inbox = new JSONArray();
                    store.root.put("inbox", inbox);
                }
                // Already queued (poll overlap / second relay / restart
                // before MainActivity drained): do not queue or notify twice.
                for (int i = 0; i < inbox.length(); i++) {
                    if (hash.equals(Crypto.sha256Hex(inbox.optString(i, "")))) return;
                }

                try {
                    bundle = new JSONObject(bundleJson);
                } catch (Exception e) {
                    markSeen(seen, hash);
                    store.save();
                    return;
                }
                String myPub = store.identity().optString("pub", "");
                if (!myPub.isEmpty() && myPub.equals(bundle.optString("from"))) {
                    markSeen(seen, hash);
                    store.save();
                    return; // own bundle echoed back by the relay
                }
                // Queued bundle: hash goes into seenBundles when
                // MainActivity drains the inbox via processBundle.
                inbox.put(bundleJson);
                while (inbox.length() > INBOX_CAP) inbox.remove(0);
                store.save();
                queued = true;
            } catch (Exception ignored) {}
        }
        if (queued && bundle != null) notifyForBundle(store, bundle);
    }

    /** Mirror MainActivity: record hash, cap the list at 500. */
    private void markSeen(JSONArray seen, String hash) {
        seen.put(hash);
        while (seen.length() > SEEN_CAP) seen.remove(0);
    }

    /** No-listener notification: full-screen for a fresh call, else generic. */
    private void notifyForBundle(Store store, JSONObject bundle) {
        try {
            if ("dm".equals(bundle.optString("kind"))) {
                JSONObject identity = store.identity();
                String priv = identity == null ? "" : identity.optString("priv", "");
                if (!priv.isEmpty()) {
                    JSONObject payload = Crypto.decryptDm(Crypto.privFromB64(priv), bundle);
                    if (payload != null && "call-invite".equals(payload.optString("type"))) {
                        long ts = payload.optLong("ts", 0);
                        if (ts <= 0) ts = bundle.optLong("ts", 0);
                        long age = ts > 0 ? System.currentTimeMillis() - ts : 0;
                        if (age <= CALL_FRESH_MS) {
                            notifyIncomingCall(bundle, payload);
                            return;
                        }
                        // Stale invite: falls through to a generic
                        // notification; the queued bundle's staleness is
                        // re-checked when MainActivity drains the inbox.
                    }
                }
            }
        } catch (Exception ignored) {}
        notifyGenericMessage();
    }

    // ---- supervisor: reconcile relay workers, periodic republish ----

    private synchronized void ensureSupervisor() {
        if (supervisor != null && supervisor.isAlive()) return;
        running.set(true);
        supervisor = new Thread(this::supervisorLoop, "relay-supervisor");
        supervisor.setDaemon(true);
        supervisor.start();
    }

    private void supervisorLoop() {
        while (running.get()) {
            try {
                Store store = Store.get(this);
                boolean enabled = store != null && store.hasIdentity()
                        && store.settings() != null
                        && store.settings().optBoolean("relayEnabled", true);
                List<String> relays = enabled ? configuredRelays(store) : new ArrayList<>();
                String topic = enabled
                        ? Net.topicFor(store.identity().optString("pub", "")) : "";
                reconcileWorkers(store, relays, topic);
                if (enabled && !relays.isEmpty()) maybeRepublish(store, relays);
            } catch (Exception ignored) {}
            sleepQuietly(SUPERVISOR_TICK_MS);
        }
        reconcileWorkers(null, new ArrayList<>(), "");
    }

    private List<String> configuredRelays(Store store) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = store.settings().optJSONArray("relays");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    String r = arr.optString(i, "").trim();
                    while (r.endsWith("/")) r = r.substring(0, r.length() - 1);
                    if (!r.isEmpty() && !out.contains(r)) out.add(r);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private void reconcileWorkers(Store store, List<String> relays, String topic) {
        synchronized (workers) {
            List<String> desired = new ArrayList<>();
            for (String relay : relays) desired.add(relay + "|" + topic);

            Iterator<Map.Entry<String, RelayWorker>> it = workers.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, RelayWorker> e = it.next();
                if (!desired.contains(e.getKey())) {
                    e.getValue().stop.set(true);
                    it.remove();
                }
            }
            for (String relay : relays) {
                String key = relay + "|" + topic;
                if (!workers.containsKey(key)) {
                    RelayWorker w = new RelayWorker(relay, topic,
                            store == null ? 0 : initialSince(store, relay));
                    workers.put(key, w);
                    w.thread.start();
                }
            }
        }
    }

    /**
     * Per-relay resume point. relaySince in the root is the shared/global
     * value MainActivity uses; relaySinceByRelay keeps each relay's own
     * newest-seen time so one relay advancing the shared value cannot make
     * another relay skip messages only it holds. Both are updated.
     */
    private long initialSince(Store store, String relay) {
        synchronized (store) {
            long global = store.root.optLong("relaySince", 0);
            JSONObject byRelay = store.root.optJSONObject("relaySinceByRelay");
            if (byRelay != null) {
                long v = byRelay.optLong(sinceKey(relay), 0);
                if (v > 0) return v;
            }
            return global;
        }
    }

    private String sinceKey(String relay) {
        return Crypto.sha256Hex(relay).substring(0, 16);
    }

    private void persistSince(String relay, long sinceSec) {
        if (sinceSec <= 0) return;
        try {
            Store store = Store.get(this);
            if (store == null) return;
            synchronized (store) {
                boolean changed = false;
                JSONObject byRelay = store.root.optJSONObject("relaySinceByRelay");
                if (byRelay == null) {
                    byRelay = new JSONObject();
                    store.root.put("relaySinceByRelay", byRelay);
                }
                if (sinceSec > byRelay.optLong(sinceKey(relay), 0)) {
                    byRelay.put(sinceKey(relay), sinceSec);
                    changed = true;
                }
                if (sinceSec > store.root.optLong("relaySince", 0)) {
                    store.root.put("relaySince", sinceSec);
                    changed = true;
                }
                if (changed) store.save();
            }
        } catch (Exception ignored) {}
    }

    // ---- periodic account-blob republish ----

    /**
     * Republishes the stored account blobs to their ntfy topics every 6h so
     * they survive relay cache expiry. ntfy topics need no credentials, so
     * the service can do this alone.
     *
     * Nostr republishing is deliberately NOT done here: publishing a Nostr
     * event requires the author seed, which is derived from the account
     * password and is password-equivalent. Storing seeds in accountBlobs so
     * a background service could sign would put password-equivalent material
     * at rest; instead MainActivity republishes to Nostr while the user is
     * present and the password-derived seed is available in memory.
     */
    private void maybeRepublish(Store store, List<String> relays) {
        try {
            JSONObject identity = store.identity();
            if (identity == null) return;
            String type = identity.optString("accountType", "");
            String id = identity.optString("accountId", "");
            if (type.isEmpty() || id.isEmpty()) return;
            JSONObject blobs = store.root.optJSONObject("accountBlobs");
            if (blobs == null) return;

            List<String[]> jobs = new ArrayList<>(); // {topic, blob}
            addJob(jobs, safeTopic(() -> Account.loginTopic(type, id)), blobs.optString("login", ""));
            addJob(jobs, safeTopic(() -> Account.recoveryTopic(type, id)), blobs.optString("recovery", ""));
            addJob(jobs, safeTopic(() -> Account.discoveryTopic(type, id)), blobs.optString("discovery", ""));
            String hash = "";
            try {
                hash = Account.accountHash(type, id);
            } catch (Exception ignored) {}
            if (hash != null && !hash.isEmpty()) {
                String suffix = hash.length() > 40 ? hash.substring(0, 40) : hash;
                addJob(jobs, "xl-sec-" + suffix, blobs.optString("security", ""));
            }
            if (jobs.isEmpty()) return;

            long now = System.currentTimeMillis();
            synchronized (store) {
                long last = store.root.optLong("lastRepublish", 0);
                if (now - last < REPUBLISH_INTERVAL_MS) return;
                long lastAttempt = store.root.optLong("lastRepublishAttempt", 0);
                if (now - lastAttempt < REPUBLISH_RETRY_MS) return;
                store.root.put("lastRepublishAttempt", now);
                store.save();
            }

            boolean allOk = true;
            for (String[] job : jobs) {
                boolean ok = false;
                for (String relay : relays) {
                    if (!running.get()) return;
                    if (Net.relayPublishLong(relay, job[0], job[1])) ok = true;
                }
                if (!ok) allOk = false;
            }
            if (allOk) {
                synchronized (store) {
                    store.root.put("lastRepublish", System.currentTimeMillis());
                    store.save();
                }
            }
        } catch (Exception ignored) {}
    }

    private interface TopicSupplier {
        String get() throws Exception;
    }

    private String safeTopic(TopicSupplier s) {
        try {
            String t = s.get();
            return t == null ? "" : t.trim();
        } catch (Exception e) {
            return "";
        }
    }

    private void addJob(List<String[]> jobs, String topic, String blob) {
        if (topic != null && !topic.isEmpty() && blob != null && !blob.isEmpty()) {
            jobs.add(new String[]{topic, blob});
        }
    }

    private void sleepQuietly(long ms) {
        long deadline = System.currentTimeMillis() + ms;
        while (running.get()) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) return;
            try {
                Thread.sleep(Math.min(left, 1000));
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    // ---- per-relay worker ----

    private final class RelayWorker implements Runnable {
        final String relay;
        final String topic;
        final AtomicBoolean stop = new AtomicBoolean(false);
        final Thread thread;
        long localSince;

        RelayWorker(String relay, String topic, long initialSince) {
            this.relay = relay;
            this.topic = topic;
            this.localSince = initialSince;
            this.thread = new Thread(this, "relay-worker");
            this.thread.setDaemon(true);
        }

        @Override
        public void run() {
            long backoffMs = 5000;
            while (running.get() && !stop.get()) {
                long sessionStart = System.currentTimeMillis();
                try {
                    // Catch up first so the stream below starts from the
                    // newest event we have actually seen: no gaps, and
                    // seenBundles dedupe absorbs any overlap.
                    long newest = Net.relayPoll(relay, topic, localSince,
                            (bundle, source) -> handleBundle(bundle, source));
                    lastRelayOkAt = System.currentTimeMillis();
                    if (newest > localSince) localSince = newest;
                    persistSince(relay, localSince);
                    if (stop.get() || !running.get()) break;

                    AtomicBoolean sessionStop = new AtomicBoolean(false);
                    Thread sessionTimer = new Thread(() -> {
                        long deadline = System.currentTimeMillis() + STREAM_SESSION_MS;
                        while (!sessionStop.get()) {
                            if (stop.get() || !running.get()
                                    || System.currentTimeMillis() >= deadline) {
                                sessionStop.set(true);
                                return;
                            }
                            try {
                                Thread.sleep(1000);
                            } catch (InterruptedException e) {
                                return;
                            }
                        }
                    }, "relay-session-timer");
                    sessionTimer.setDaemon(true);
                    sessionTimer.start();
                    try {
                        Net.relayStream(relay, topic, localSince,
                                (bundle, source) -> handleBundle(bundle, source),
                                sessionStop);
                    } finally {
                        sessionStop.set(true);
                        sessionTimer.interrupt();
                    }
                } catch (Exception ignored) {
                    lastRelayFailAt = System.currentTimeMillis();
                }
                if (System.currentTimeMillis() - sessionStart > 30000) {
                    lastRelayOkAt = System.currentTimeMillis();
                } else if (System.currentTimeMillis() - sessionStart < 3000) {
                    lastRelayFailAt = System.currentTimeMillis();
                }
                if (stop.get() || !running.get()) break;
                // Healthy long session: reset backoff. Rapid failures
                // (relay down): back off up to 60s between reconnects.
                if (System.currentTimeMillis() - sessionStart > 120000) {
                    backoffMs = 5000;
                }
                sleepWorker(backoffMs);
                backoffMs = Math.min(backoffMs * 2, 60000);
            }
        }

        private void sleepWorker(long ms) {
            long deadline = System.currentTimeMillis() + ms;
            while (running.get() && !stop.get()) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) return;
                try {
                    Thread.sleep(Math.min(left, 500));
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }
}
