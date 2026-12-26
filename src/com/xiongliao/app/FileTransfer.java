package com.xiongliao.app;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.util.Arrays;

/**
 * Large-file transfer without our own server.
 *
 * Two modes:
 *  1) Offline relay mode: file is split into 1MB chunks, each chunk is
 *     end-to-end encrypted and published to the public relay; receiver
 *     reassembles from disk, sends ACK bitmaps, sender resumes from the
 *     last acknowledged chunk. Architecture supports up to 2GB, but the
 *     free public relay (ntfy.sh) limits daily messages/bandwidth and
 *     retention, so very large relay transfers are slow and may need
 *     several days or a bigger self-hosted relay. UI says this honestly.
 *  2) Direct P2P mode (both online, same LAN): streaming TCP on port
 *     47823, per-chunk AES-GCM with the ECDH shared key, limited only by
 *     device storage (multi-GB). Never loads the whole file into memory.
 *
 * Chunks at rest are encrypted with the Android Keystore store key.
 */
public final class FileTransfer {
    private FileTransfer() {}

    public static final int CHUNK_SIZE = 1024 * 1024;
    public static final long RELAY_MAX_BYTES = 2L * 1024 * 1024 * 1024;
    public static final int P2P_PORT = 47823;

    public interface Progress {
        void onProgress(int done, int total);
    }

    public interface IncomingHandler {
        void onIncomingFile(String senderPub, String senderName, JSONObject header, File assembled);
        void onProgress(String msgId, int done, int total);
    }

    public static File fileDir(Context ctx, String msgId) {
        File d = new File(new File(ctx.getFilesDir(), "files"), msgId);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File chunkFile(Context ctx, String msgId, int index) {
        return new File(fileDir(ctx, msgId), "chunk-" + index + ".enc");
    }

    public static String sha256Hex(byte[] data) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Stream-copy an input stream into encrypted chunk files.
     *  Returns manifest {total,size,sha256} or null. Never loads whole file. */
    public static JSONObject ingest(Context ctx, String msgId, InputStream in, Progress progress) {
        try {
            MessageDigest whole = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[CHUNK_SIZE];
            long size = 0;
            int index = 0;
            int filled;
            while ((filled = readFully(in, buf)) > 0) {
                byte[] chunk = filled == buf.length ? buf : Arrays.copyOf(buf, filled);
                whole.update(chunk);
                size += filled;
                byte[] enc = Crypto.storeEncrypt(chunk);
                try (FileOutputStream out = new FileOutputStream(chunkFile(ctx, msgId, index))) {
                    out.write(enc);
                }
                index++;
                if (progress != null) progress.onProgress(index, -1);
                if (filled < buf.length) break;
            }
            JSONObject manifest = new JSONObject();
            manifest.put("total", index);
            manifest.put("size", size);
            StringBuilder sb = new StringBuilder();
            for (byte b : whole.digest()) sb.append(String.format("%02x", b));
            manifest.put("sha256", sb.toString());
            return manifest;
        } catch (Exception e) {
            return null;
        }
    }

    private static int readFully(InputStream in, byte[] buf) throws Exception {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) break;
            off += n;
        }
        return off;
    }

    public static byte[] readChunk(Context ctx, String msgId, int index) {
        try {
            File f = chunkFile(ctx, msgId, index);
            if (!f.exists()) return null;
            return Crypto.storeDecrypt(Store.readAll(f));
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean writeChunk(Context ctx, String msgId, int index, byte[] plain,
                                     String expectedSha256) {
        try {
            if (expectedSha256 != null && !expectedSha256.isEmpty()
                    && !expectedSha256.equals(sha256Hex(plain))) {
                return false; // corrupted chunk, sender will resend
            }
            byte[] enc = Crypto.storeEncrypt(plain);
            File tmp = new File(fileDir(ctx, msgId), "chunk-" + index + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(enc);
            }
            return tmp.renameTo(chunkFile(ctx, msgId, index));
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean hasChunk(Context ctx, String msgId, int index) {
        File f = chunkFile(ctx, msgId, index);
        return f.exists() && f.length() > 12;
    }

    public static int countChunks(Context ctx, String msgId, int total) {
        int n = 0;
        for (int i = 0; i < total; i++) if (hasChunk(ctx, msgId, i)) n++;
        return n;
    }

    /** ACK bitmap as base64 of bytes (bit i = chunk i received). */
    public static String ackBitmap(Context ctx, String msgId, int total) {
        byte[] bits = new byte[(total + 7) / 8];
        for (int i = 0; i < total; i++) {
            if (hasChunk(ctx, msgId, i)) bits[i / 8] |= (byte) (1 << (i % 8));
        }
        return Crypto.b64(bits);
    }

    public static boolean ackHas(String bitmapB64, int index) {
        try {
            if (bitmapB64 == null || bitmapB64.isEmpty()) return false;
            byte[] bits = Crypto.unb64(bitmapB64);
            return index / 8 < bits.length && (bits[index / 8] & (1 << (index % 8))) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** Assemble plain file by streaming decrypted chunks. Verifies whole hash
     *  if provided. Returns assembled file or null. */
    public static File assemble(Context ctx, String msgId, int total, String fileName,
                                String expectedSha256) {
        try {
            String safe = fileName == null || fileName.isEmpty()
                    ? "file" : fileName.replaceAll("[^A-Za-z0-9._-]", "_");
            File outFile = new File(fileDir(ctx, msgId), "plain-" + safe);
            MessageDigest whole = MessageDigest.getInstance("SHA-256");
            try (BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(outFile))) {
                for (int i = 0; i < total; i++) {
                    byte[] chunk = readChunk(ctx, msgId, i);
                    if (chunk == null) return null;
                    whole.update(chunk);
                    out.write(chunk);
                }
            }
            if (expectedSha256 != null && !expectedSha256.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (byte b : whole.digest()) sb.append(String.format("%02x", b));
                if (!expectedSha256.equals(sb.toString())) {
                    outFile.delete();
                    return null;
                }
            }
            return outFile;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- direct P2P streaming (LAN TCP) ----------

    private static byte[] ecdhKey(PrivateKey priv, String peerPub) throws Exception {
        // Reuse bundle crypto key derivation via a probe: encrypt/decrypt is
        // not exposed, so derive here identically to Crypto.sharedKey.
        javax.crypto.KeyAgreement ka = javax.crypto.KeyAgreement.getInstance("ECDH");
        ka.init(priv);
        ka.doPhase(Crypto.pubFromB64(peerPub), true);
        byte[] secret = ka.generateSecret();
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(secret);
        md.update("xiongliao-v1".getBytes(StandardCharsets.UTF_8));
        return md.digest();
    }

    /** Send a chunked file directly to a peer on the LAN. Blocking. */
    public static boolean lanSendFile(Context ctx, String ip, String myPub, String myName,
                                      PrivateKey myPriv, String peerPub, String msgId,
                                      String fileName, long fileSize, int total,
                                      String sha256, String msgKind, Progress progress) {
        try (Socket socket = new Socket()) {
            socket.connect(new java.net.InetSocketAddress(ip, P2P_PORT), 8000);
            socket.setSoTimeout(120000);
            byte[] key = ecdhKey(myPriv, peerPub);
            DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(socket.getOutputStream()));
            JSONObject header = new JSONObject();
            header.put("kind", "xl-file-stream");
            header.put("from", myPub);
            header.put("name", myName);
            header.put("msgId", msgId);
            header.put("msgKind", msgKind == null ? "file" : msgKind);
            header.put("fileName", fileName);
            header.put("fileSize", fileSize);
            header.put("total", total);
            header.put("sha256", sha256);
            header.put("ts", System.currentTimeMillis());
            // Header is signed so receiver can verify sender identity.
            header.put("sig", Crypto.sign(myPriv,
                    (msgId + "|" + fileName + "|" + fileSize + "|" + sha256)
                            .getBytes(StandardCharsets.UTF_8)));
            byte[] headerBytes = header.toString().getBytes(StandardCharsets.UTF_8);
            out.writeInt(headerBytes.length);
            out.write(headerBytes);
            for (int i = 0; i < total; i++) {
                byte[] chunk = readChunk(ctx, msgId, i);
                if (chunk == null) return false;
                byte[] enc = Crypto.aesEncrypt(key, chunk);
                out.writeInt(enc.length);
                out.write(enc);
                out.flush();
                if (progress != null) progress.onProgress(i + 1, total);
            }
            out.flush();
            // Wait for receiver ACK byte
            int ack = socket.getInputStream().read();
            return ack == 1;
        } catch (Exception e) {
            return false;
        }
    }

    private static Thread serverThread;

    public static synchronized void startP2pServer(Context ctx, IncomingHandler handler) {
        if (serverThread != null && serverThread.isAlive()) return;
        final Context appCtx = ctx.getApplicationContext();
        serverThread = new Thread(() -> {
            try (ServerSocket server = new ServerSocket(P2P_PORT)) {
                server.setReuseAddress(true);
                while (!Thread.currentThread().isInterrupted()) {
                    Socket socket = server.accept();
                    new Thread(() -> handleP2pSocket(appCtx, socket, handler)).start();
                }
            } catch (Exception ignored) {}
        });
        serverThread.setDaemon(true);
        serverThread.start();
    }

    private static void handleP2pSocket(Context ctx, Socket socket, IncomingHandler handler) {
        try {
            socket.setSoTimeout(120000);
            Store store = Store.get(ctx);
            if (!store.hasIdentity()) { socket.close(); return; }
            String myPrivB64 = store.identity().optString("priv");
            PrivateKey myPriv = Crypto.privFromB64(myPrivB64);
            DataInputStream in = new DataInputStream(
                    new BufferedInputStream(socket.getInputStream()));
            int headerLen = in.readInt();
            if (headerLen <= 0 || headerLen > 65536) { socket.close(); return; }
            byte[] headerBytes = new byte[headerLen];
            in.readFully(headerBytes);
            JSONObject header = new JSONObject(new String(headerBytes, StandardCharsets.UTF_8));
            if (!"xl-file-stream".equals(header.optString("kind"))) { socket.close(); return; }
            String senderPub = header.optString("from");
            String msgId = header.optString("msgId");
            int total = header.optInt("total");
            // Verify signature over header fields
            String signed = msgId + "|" + header.optString("fileName") + "|"
                    + header.optLong("fileSize") + "|" + header.optString("sha256");
            if (!Crypto.verify(Crypto.pubFromB64(senderPub),
                    signed.getBytes(StandardCharsets.UTF_8), header.optString("sig"))) {
                socket.close();
                return;
            }
            byte[] key = ecdhKey(myPriv, senderPub);
            for (int i = 0; i < total; i++) {
                int len = in.readInt();
                if (len <= 0 || len > CHUNK_SIZE + 1024) { socket.close(); return; }
                byte[] enc = new byte[len];
                in.readFully(enc);
                byte[] plain = Crypto.aesDecrypt(key, enc);
                writeChunk(ctx, msgId, i, plain, null);
                if (handler != null) handler.onProgress(msgId, i + 1, total);
            }
            File assembled = assemble(ctx, msgId, total,
                    header.optString("fileName"), header.optString("sha256"));
            OutputStream out = socket.getOutputStream();
            out.write(assembled != null ? 1 : 0);
            out.flush();
            socket.close();
            if (handler != null && assembled != null) {
                handler.onIncomingFile(senderPub, header.optString("name", "雄聊用户"),
                        header, assembled);
            }
        } catch (Exception ignored) {
            try { socket.close(); } catch (Exception ignored2) {}
        }
    }
}
