package com.xiongliao.app;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Transports.
 *
 * 1) Public encrypted relay (ntfy-compatible HTTP relays): bundles are
 *    end-to-end encrypted before they leave the phone; the relay only stores
 *    ciphertext in a topic derived from the recipient's public key hash and
 *    delivers it when the recipient comes online (offline delivery).
 *    Relays are user-editable; default is the public https://ntfy.sh.
 *
 * 2) LAN direct: TCP socket send + UDP broadcast discovery on local Wi-Fi.
 */
public final class Net {
    private Net() {}

    // Built-in proxy for relay connections (set from settings).
    public static volatile String proxyType = ""; // "", "http", "socks5"
    public static volatile String proxyHost = "";
    public static volatile int proxyPort = 0;

    public static java.net.Proxy proxy() {
        if (proxyHost == null || proxyHost.isEmpty() || proxyPort <= 0) return null;
        java.net.Proxy.Type t = "socks5".equals(proxyType)
                ? java.net.Proxy.Type.SOCKS : java.net.Proxy.Type.HTTP;
        return new java.net.Proxy(t, new java.net.InetSocketAddress(proxyHost, proxyPort));
    }

    public static HttpURLConnection open(URL url) throws Exception {
        java.net.Proxy pr = proxy();
        return (HttpURLConnection) (pr == null ? url.openConnection() : url.openConnection(pr));
    }

    public interface BundleHandler {
        void onBundle(String bundleJson, String source);
    }

    public interface DiscoveryHandler {
        void onPeer(String name, String pub, String ip);
    }

    public static String topicFor(String pubB64) {
        return "xl-" + Crypto.sha256Hex(pubB64).substring(0, 32);
    }

    private static String trimBase(String relayBase) {
        String base = relayBase == null ? "" : relayBase.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base;
    }

    /** Publish an encrypted bundle to a relay topic. Returns true on HTTP 2xx. */
    public static boolean relayPublish(String relayBase, String topic, String bundleJson) {
        // Delegate to the long-timeout variant: bundles carrying media can be
        // attachment-sized, and a slow relay should not fail the send early.
        return relayPublishLong(relayBase, topic, bundleJson);
    }

    /**
     * Like {@link #relayPublish}, but with longer timeouts (connect 15s,
     * read 60s) for attachment-sized bodies. ntfy converts messages over
     * ~4096 bytes into attachments server-side; uploading one over a slow
     * link can take a while. Returns true on HTTP 2xx.
     */
    public static boolean relayPublishLong(String relayBase, String topic, String bundleJson) {
        HttpURLConnection c = null;
        try {
            URL url = new URL(trimBase(relayBase) + "/" + topic);
            c = open(url);
            c.setRequestMethod("POST");
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            c.setRequestProperty("Title", "xiongliao");
            c.setRequestProperty("Priority", "default");
            byte[] body = bundleJson.getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = c.getOutputStream()) {
                out.write(body);
            }
            int code = c.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Hard cap for {@link #downloadText}: bundles with media stay well under this. */
    private static final int DOWNLOAD_CAP_BYTES = 8 * 1024 * 1024;

    /**
     * GET a URL and return the body decoded as UTF-8, or null on any failure
     * (non-2xx, network error, body over the 8MB cap). Used to fetch ntfy
     * attachment files, which hold the full bundle when it was too large to
     * inline in the event JSON.
     */
    public static String downloadText(String url, int timeoutMs) {
        HttpURLConnection c = null;
        try {
            URL u = new URL(url);
            String proto = u.getProtocol();
            if (!"http".equals(proto) && !"https".equals(proto)) return null;
            int timeout = timeoutMs > 0 ? timeoutMs : 30000;
            c = open(u);
            c.setRequestMethod("GET");
            c.setConnectTimeout(timeout);
            c.setReadTimeout(timeout);
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return null;
            long declared = c.getContentLengthLong();
            if (declared > DOWNLOAD_CAP_BYTES) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(
                        declared > 0 ? (int) Math.min(declared, DOWNLOAD_CAP_BYTES) : 8192);
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (out.size() + n > DOWNLOAD_CAP_BYTES) return null;
                    out.write(buf, 0, n);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /**
     * Dispatch one ntfy event to the handler if it carries a bundle.
     * Messages over ~4096 bytes are turned into attachments by ntfy: the
     * event then has attachment.url pointing at the full body and the
     * message field is truncated/empty, so the attachment is downloaded and
     * passed instead. If the download fails the event is skipped (the
     * truncated message is not a usable bundle).
     */
    private static void dispatchEvent(String relayBase, JSONObject ev, BundleHandler handler) {
        try {
            if (!"message".equals(ev.optString("event"))) return; // open/keepalive/...
            JSONObject att = ev.optJSONObject("attachment");
            String attUrl = att == null ? "" : att.optString("url", "");
            if (!attUrl.isEmpty()) {
                String full = attUrl;
                if (full.startsWith("/")) full = trimBase(relayBase) + full;
                String body = downloadText(full, 60000);
                if (body == null) return;
                String trimmed = body.trim();
                if (trimmed.startsWith("{")) handler.onBundle(trimmed, "relay");
                return;
            }
            String msg = ev.optString("message", "");
            if (msg.startsWith("{")) handler.onBundle(msg, "relay");
        } catch (Exception ignored) {}
    }

    /**
     * Poll a relay topic for messages since a unix timestamp (seconds).
     * Calls handler for each message body (downloading attachments when the
     * bundle was too large to inline). Returns newest timestamp seen.
     */
    public static long relayPoll(String relayBase, String topic, long sinceSec, BundleHandler handler) {
        long newest = sinceSec;
        HttpURLConnection c = null;
        try {
            String since = sinceSec > 0 ? String.valueOf(sinceSec) : "12h";
            URL url = new URL(trimBase(relayBase) + "/" + topic + "/json?poll=1&since=" + since);
            c = open(url);
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Accept", "application/x-ndjson");
            if (c.getResponseCode() != 200) return newest;
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.trim().isEmpty()) continue;
                    try {
                        JSONObject ev = new JSONObject(line);
                        long t = ev.optLong("time", 0);
                        if (t > newest) newest = t;
                        dispatchEvent(relayBase, ev, handler);
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
        return newest;
    }

    /**
     * Blocking long-lived subscription to a relay topic (no poll=1): reads
     * NDJSON events as they arrive and dispatches message/attachment bundles
     * exactly like {@link #relayPoll}. Keepalive/open events are ignored.
     * Returns when {@code stop} becomes true or the connection drops/errors;
     * the caller is expected to reconnect (polling first to catch up, so no
     * messages are missed across the gap).
     *
     * Read timeout is 90s: ntfy sends a keepalive roughly every 45s, so 90s
     * of silence means the connection is dead. A watchdog thread disconnects
     * the socket when stop is set so this returns promptly instead of
     * waiting out the read timeout.
     */
    public static void relayStream(String relayBase, String topic, long sinceSec,
                                   BundleHandler handler, AtomicBoolean stop) {
        if (stop != null && stop.get()) return;
        HttpURLConnection c = null;
        AtomicBoolean done = new AtomicBoolean(false);
        Thread watchdog = null;
        try {
            String since = sinceSec > 0 ? String.valueOf(sinceSec) : "12h";
            URL url = new URL(trimBase(relayBase) + "/" + topic + "/json?since=" + since);
            final HttpURLConnection conn = open(url);
            c = conn;
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(90000);
            conn.setRequestProperty("Accept", "application/x-ndjson");
            if (stop != null) {
                watchdog = new Thread(() -> {
                    while (!done.get()) {
                        if (stop.get()) {
                            try { conn.disconnect(); } catch (Exception ignored) {}
                            return;
                        }
                        try {
                            Thread.sleep(500);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                }, "relay-stream-watchdog");
                watchdog.setDaemon(true);
                watchdog.start();
            }
            if (conn.getResponseCode() != 200) return;
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (stop != null && stop.get()) return;
                    if (line.trim().isEmpty()) continue;
                    try {
                        dispatchEvent(relayBase, new JSONObject(line), handler);
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {
            // Connection dropped, timed out (no keepalive), or stop watchdog
            // disconnected us: all mean "return, caller reconnects".
        } finally {
            done.set(true);
            if (watchdog != null) watchdog.interrupt();
            if (c != null) c.disconnect();
        }
    }

    /** Relay connectivity test: GET /v1/health, returns latency ms or -1. */
    public static long relayHealthMs(String relayBase) {
        long start = System.currentTimeMillis();
        try {
            String base = relayBase.endsWith("/") ? relayBase.substring(0, relayBase.length() - 1) : relayBase;
            URL url = new URL(base + "/v1/health");
            HttpURLConnection c = open(url);
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            int code = c.getResponseCode();
            c.disconnect();
            if (code >= 200 && code < 300) return System.currentTimeMillis() - start;
            // Some compatible relays may not expose /v1/health; any HTTP
            // response still proves reachability.
            if (code > 0) return System.currentTimeMillis() - start;
            return -1;
        } catch (Exception e) {
            return -1;
        }
    }

    // ---- LAN direct ----

    public static final int LAN_PORT = 47821;
    public static final int DISCOVERY_PORT = 47822;

    public static boolean lanSend(String ip, String bundleJson) {
        try (Socket s = new Socket()) {
            s.connect(new java.net.InetSocketAddress(ip, LAN_PORT), 5000);
            OutputStream out = s.getOutputStream();
            out.write((bundleJson + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static Thread startLanServer(BundleHandler handler) {
        Thread t = new Thread(() -> {
            try (ServerSocket server = new ServerSocket(LAN_PORT)) {
                server.setReuseAddress(true);
                while (!Thread.currentThread().isInterrupted()) {
                    Socket s = server.accept();
                    new Thread(() -> {
                        try {
                            InputStream in = s.getInputStream();
                            byte[] buf = new byte[1024 * 1024];
                            int total = 0;
                            int n;
                            while ((n = in.read(buf, total, buf.length - total)) > 0) {
                                total += n;
                                if (total >= buf.length) break;
                            }
                            String text = new String(buf, 0, total, StandardCharsets.UTF_8).trim();
                            if (text.startsWith("{")) handler.onBundle(text, "lan");
                        } catch (Exception ignored) {
                        } finally {
                            try { s.close(); } catch (Exception ignored) {}
                        }
                    }).start();
                }
            } catch (Exception ignored) {}
        });
        t.setDaemon(true);
        t.start();
        return t;
    }

    public static void discoveryBroadcast(String name, String pub) {
        new Thread(() -> {
            try (DatagramSocket sock = new DatagramSocket()) {
                sock.setBroadcast(true);
                JSONObject o = new JSONObject();
                o.put("app", "xiongliao");
                o.put("name", name);
                o.put("pub", pub);
                byte[] data = o.toString().getBytes(StandardCharsets.UTF_8);
                DatagramPacket p = new DatagramPacket(data, data.length,
                        InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT);
                sock.send(p);
            } catch (Exception ignored) {}
        }).start();
    }

    public static Thread startDiscoveryListener(String myPub, DiscoveryHandler handler) {
        Thread t = new Thread(() -> {
            try (DatagramSocket sock = new DatagramSocket(DISCOVERY_PORT)) {
                sock.setReuseAddress(true);
                byte[] buf = new byte[8192];
                while (!Thread.currentThread().isInterrupted()) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    sock.receive(p);
                    try {
                        String text = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                        JSONObject o = new JSONObject(text);
                        if (!"xiongliao".equals(o.optString("app"))) continue;
                        String pub = o.optString("pub", "");
                        if (pub.isEmpty() || pub.equals(myPub)) continue;
                        handler.onPeer(o.optString("name", "雄聊用户"), pub, p.getAddress().getHostAddress());
                    } catch (Exception ignored) {}
                }
            } catch (Exception ignored) {}
        });
        t.setDaemon(true);
        t.start();
        return t;
    }

    public static String localIp() {
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            for (NetworkInterface ni : Collections.list(ifs)) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                for (InetAddress a : Collections.list(addrs)) {
                    String ip = a.getHostAddress();
                    if (ip != null && ip.contains(".") && !ip.startsWith("127.")) return ip;
                }
            }
        } catch (Exception ignored) {}
        return "";
    }
}
