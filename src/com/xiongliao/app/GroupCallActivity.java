package com.xiongliao.app;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.Camera2Enumerator;
import org.webrtc.CameraVideoCapturer;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RendererCommon;
import org.webrtc.RtpReceiver;
import org.webrtc.RtpTransceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.SurfaceViewRenderer;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;
import org.webrtc.audio.AudioDeviceModule;
import org.webrtc.audio.JavaAudioDeviceModule;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Group voice/video call + persistent voice room, WebRTC mesh.
 * Practical limit ~8 participants (each pair is a direct connection).
 * Signaling rides the same E2EE relay channel as chat:
 *   group-call-join / -offer / -answer / -ice / -leave {chatId, roomId, ...}
 * Joiner announces; existing participants send offers; joiner answers.
 */
public class GroupCallActivity extends Activity {
    private static final int BG = 0xFF0A1128;
    private static final int CARD = 0xFF152A56;
    private static final int GOLD = 0xFFF2C230;
    private static final int GOLD_LIGHT = 0xFFFFD95E;
    private static final int TEXT = 0xFFF5F8FF;
    private static final int MUTED = 0xFF9DB4D8;
    private static final int DANGER = 0xFFE5534B;
    private static final int GREEN = 0xFF3FB68B;
    private static boolean factoryInitialized;
    private static volatile GroupCallActivity active;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String chatId = "";
    private String title = "群通话";
    private boolean video;
    private boolean voiceRoom;
    private String roomId = "";
    private boolean muted;
    private boolean ended;

    private Store store;
    private JSONObject chat;
    private EglBase eglBase;
    private PeerConnectionFactory factory;
    private AudioDeviceModule audioDeviceModule;
    private AudioSource audioSource;
    private AudioTrack localAudioTrack;
    private VideoSource videoSource;
    private VideoTrack localVideoTrack;
    private CameraVideoCapturer videoCapturer;
    private SurfaceTextureHelper surfaceTextureHelper;

    private final Map<String, PeerConnection> peers = new HashMap<>();
    private final Map<String, String> peerNames = new HashMap<>();
    private final Map<String, List<IceCandidate>> pendingIce = new HashMap<>();
    private final Map<String, Boolean> remoteDescSet = new HashMap<>();

    private LinearLayout participantList;
    private GridLayout videoGrid;
    private TextView statusTv;
    private Button muteBtn;

    public static void dispatch(JSONObject payload, String senderPub, String senderName) {
        GroupCallActivity a = active;
        if (a != null) {
            a.handler.post(() -> a.handleSignaling(payload, senderPub, senderName));
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = Store.get(this);
        chatId = getIntent().getStringExtra("chatId");
        title = getIntent().getStringExtra("title");
        video = getIntent().getBooleanExtra("video", false);
        voiceRoom = getIntent().getBooleanExtra("voiceRoom", false);
        roomId = "room-" + chatId;
        chat = store.findChat(chatId);
        buildUi();
        active = this;
        String[] perms = video
                ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA}
                : new String[]{Manifest.permission.RECORD_AUDIO};
        boolean need = false;
        for (String p : perms) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need = true;
        }
        if (need) {
            requestPermissions(perms, 2001);
        } else {
            start();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean ok = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (ok) start();
        else {
            Toast.makeText(this, "没有录音权限，无法加入通话", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private android.graphics.drawable.Drawable rounded(int color, float radiusDp) {
        int top = color == CARD ? 0xC24A78BC : color;
        int mid = color == CARD ? 0xDE1D3A73 : color;
        int bottom = color == CARD ? 0xF0122856 : color;
        return new LiquidGlass.GlassDrawable(dp((int) radiusDp),
                top, mid, bottom, 0x8CFFFFFF, 0.9f);
    }

    private TextView tv(String text, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button btn(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(fg);
        b.setBackground(rounded(bg, 18));
        b.setAllCaps(false);
        b.setElevation(dp(4));
        LiquidGlass.pressAnim(b);
        return b;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(new LiquidGlass.BackdropDrawable(GOLD));
        root.setPadding(dp(16), dp(28), dp(16), dp(16));

        TextView titleTv = tv((voiceRoom ? "🎙 语音房 · " : video ? "📹 群视频 · " : "📞 群语音 · ")
                + title, 20, GOLD_LIGHT, true);
        root.addView(titleTv);
        statusTv = tv("正在加入…（网状连接，最多约 8 人）", 13, MUTED, false);
        root.addView(statusTv);

        videoGrid = new GridLayout(this);
        videoGrid.setColumnCount(2);
        ScrollView videoScroll = new ScrollView(this);
        videoScroll.addView(videoGrid);
        root.addView(videoScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        participantList = new LinearLayout(this);
        participantList.setOrientation(LinearLayout.VERTICAL);
        root.addView(participantList);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        muteBtn = btn("静音", CARD, TEXT);
        muteBtn.setOnClickListener(v -> {
            muted = !muted;
            if (localAudioTrack != null) localAudioTrack.setEnabled(!muted);
            muteBtn.setText(muted ? "取消静音" : "静音");
            renderParticipants();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(dp(4), dp(10), dp(4), dp(6));
        controls.setLayoutParams(clp);
        controls.setBackground(new LiquidGlass.GlassDrawable(dp(30),
                0x7596C6FF, 0x422E62BE, 0x66122E64, 0x96FFFFFF, 1f));
        controls.setElevation(dp(16));
        controls.setPadding(dp(12), dp(10), dp(12), dp(10));
        Button leaveBtn = btn(voiceRoom ? "离开语音房" : "挂断", DANGER, Color.WHITE);
        leaveBtn.setOnClickListener(v -> leave());
        controls.addView(muteBtn);
        controls.addView(leaveBtn);
        root.addView(controls);
        setContentView(root);
        LiquidGlass.enterAnim(root);
        renderParticipants();
    }

    private void renderParticipants() {
        if (participantList == null) return;
        participantList.removeAllViews();
        String me = store.identity() == null ? "我" : store.identity().optString("name", "我");
        participantList.addView(participantRow(me + "（我）", !muted));
        for (Map.Entry<String, String> e : peerNames.entrySet()) {
            participantList.addView(participantRow(e.getValue(), true));
        }
        statusTv.setText("已连接 " + peers.size() + " 人 · 网状连接，最多约 8 人");
    }

    private View participantRow(String name, boolean speaking) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackground(rounded(CARD, 14));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        TextView dot = tv(speaking ? "🟢 " : "🔇 ", 14, GREEN, false);
        row.addView(dot);
        row.addView(tv(name, 15, TEXT, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        row.setLayoutParams(lp);
        return row;
    }

    private void start() {
        try {
            initWebRtc();
        } catch (Exception e) {
            Toast.makeText(this, "通话初始化失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        // Announce join to all members; existing participants will offer.
        broadcast("group-call-join", null);
        statusTv.setText("已加入，等待其他成员…");
    }

    private void initWebRtc() {
        synchronized (GroupCallActivity.class) {
            if (!factoryInitialized) {
                PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions
                                .builder(getApplicationContext())
                                .createInitializationOptions());
                factoryInitialized = true;
            }
        }
        eglBase = EglBase.create();
        audioDeviceModule = JavaAudioDeviceModule.builder(getApplicationContext())
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(true)
                .createAudioDeviceModule();
        factory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(audioDeviceModule)
                .setVideoEncoderFactory(new DefaultVideoEncoderFactory(
                        eglBase.getEglBaseContext(), true, true))
                .setVideoDecoderFactory(new DefaultVideoDecoderFactory(
                        eglBase.getEglBaseContext()))
                .createPeerConnectionFactory();
        MediaConstraints audioConstraints = new MediaConstraints();
        audioConstraints.optional.add(new MediaConstraints.KeyValuePair("googEchoCancellation", "true"));
        audioConstraints.optional.add(new MediaConstraints.KeyValuePair("googNoiseSuppression", "true"));
        audioSource = factory.createAudioSource(audioConstraints);
        localAudioTrack = factory.createAudioTrack("audio0", audioSource);
        if (video) startLocalVideo();
    }

    private void startLocalVideo() {
        try {
            Camera2Enumerator enumerator = new Camera2Enumerator(getApplicationContext());
            String chosen = null;
            for (String name : enumerator.getDeviceNames()) {
                if (enumerator.isFrontFacing(name)) { chosen = name; break; }
            }
            if (chosen == null && enumerator.getDeviceNames().length > 0) {
                chosen = enumerator.getDeviceNames()[0];
            }
            if (chosen == null) return;
            videoCapturer = enumerator.createCapturer(chosen,
                    new CameraVideoCapturer.CameraEventsHandler() {
                        @Override public void onCameraError(String error) {}
                        @Override public void onCameraDisconnected() {}
                        @Override public void onCameraFreezed(String cameraName) {}
                        @Override public void onCameraOpening(String cameraName) {}
                        @Override public void onFirstFrameAvailable() {}
                        @Override public void onCameraClosed() {}
                    });
            surfaceTextureHelper = SurfaceTextureHelper.create(
                    "GroupCaptureThread", eglBase.getEglBaseContext());
            videoSource = factory.createVideoSource(videoCapturer.isScreencast());
            videoCapturer.initialize(surfaceTextureHelper, getApplicationContext(),
                    videoSource.getCapturerObserver());
            videoCapturer.startCapture(960, 540, 24);
            localVideoTrack = factory.createVideoTrack("video0", videoSource);
            SurfaceViewRenderer local = newRenderer();
            localVideoTrack.addSink(local);
            addVideoCell(local, "我");
        } catch (Exception ignored) {}
    }

    private SurfaceViewRenderer newRenderer() {
        SurfaceViewRenderer r = new SurfaceViewRenderer(this);
        r.init(eglBase.getEglBaseContext(), null);
        r.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL);
        r.setEnableHardwareScaler(true);
        return r;
    }

    private void addVideoCell(SurfaceViewRenderer renderer, String label) {
        int cell = (getResources().getDisplayMetrics().widthPixels - dp(48)) / 2;
        android.widget.FrameLayout frame = new android.widget.FrameLayout(this);
        frame.addView(renderer, new android.widget.FrameLayout.LayoutParams(cell, cell));
        TextView tag = tv(label, 12, TEXT, true);
        tag.setBackgroundColor(0x88000000);
        tag.setPadding(dp(6), dp(2), dp(6), dp(2));
        android.widget.FrameLayout.LayoutParams tlp = new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.BOTTOM | Gravity.START;
        frame.addView(tag, tlp);
        GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
        glp.width = cell;
        glp.height = cell;
        glp.setMargins(dp(3), dp(3), dp(3), dp(3));
        frame.setLayoutParams(glp);
        videoGrid.addView(frame);
    }

    private List<PeerConnection.IceServer> iceServers() {
        List<PeerConnection.IceServer> servers = new ArrayList<>();
        servers.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());
        servers.add(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer());
        servers.add(PeerConnection.IceServer.builder("stun:stun.nextcloud.com:443").createIceServer());
        servers.add(PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80")
                .setUsername("openrelayproject").setPassword("openrelayprojectsecret")
                .createIceServer());
        servers.add(PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443")
                .setUsername("openrelayproject").setPassword("openrelayprojectsecret")
                .createIceServer());
        return servers;
    }

    private PeerConnection createPeer(String peerPub, String peerName) {
        PeerConnection existing = peers.get(peerPub);
        if (existing != null) return existing;
        if (peers.size() >= 7) {
            Toast.makeText(this, "群通话已达约 8 人上限", Toast.LENGTH_SHORT).show();
            return null;
        }
        peerNames.put(peerPub, peerName);
        PeerConnection.RTCConfiguration config =
                new PeerConnection.RTCConfiguration(iceServers());
        config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        config.continualGatheringPolicy =
                PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY;
        PeerConnection pc = factory.createPeerConnection(config, new PeerConnection.Observer() {
            @Override public void onSignalingChange(PeerConnection.SignalingState state) {}
            @Override public void onIceConnectionChange(PeerConnection.IceConnectionState state) {
                handler.post(() -> renderParticipants());
            }
            @Override public void onIceConnectionReceivingChange(boolean receiving) {}
            @Override public void onIceGatheringChange(PeerConnection.IceGatheringState state) {}
            @Override public void onIceCandidate(IceCandidate candidate) {
                try {
                    JSONObject p = basePayload("group-call-ice");
                    JSONObject c = new JSONObject();
                    c.put("sdpMid", candidate.sdpMid);
                    c.put("sdpMLineIndex", candidate.sdpMLineIndex);
                    c.put("candidate", candidate.sdp);
                    p.put("candidate", c);
                    send(peerPub, p);
                } catch (Exception ignored) {}
            }
            @Override public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
            @Override public void onAddStream(MediaStream stream) {}
            @Override public void onRemoveStream(MediaStream stream) {}
            @Override public void onDataChannel(org.webrtc.DataChannel dataChannel) {}
            @Override public void onRenegotiationNeeded() {}
            @Override public void onAddTrack(RtpReceiver receiver, MediaStream[] streams) {
                if (receiver.track() instanceof VideoTrack) {
                    VideoTrack track = (VideoTrack) receiver.track();
                    handler.post(() -> {
                        SurfaceViewRenderer r = newRenderer();
                        track.addSink(r);
                        addVideoCell(r, peerNames.getOrDefault(peerPub, "成员"));
                    });
                }
            }
            @Override public void onRemoveTrack(RtpReceiver receiver) {}
            @Override public void onTrack(RtpTransceiver transceiver) {}
        });
        if (pc == null) return null;
        pc.addTrack(localAudioTrack);
        if (video && localVideoTrack != null) pc.addTrack(localVideoTrack);
        peers.put(peerPub, pc);
        renderParticipants();
        return pc;
    }

    private JSONObject basePayload(String type) throws Exception {
        JSONObject p = new JSONObject();
        p.put("type", type);
        p.put("chatId", chatId);
        p.put("roomId", roomId);
        p.put("video", video);
        p.put("voiceRoom", voiceRoom);
        p.put("ts", System.currentTimeMillis());
        return p;
    }

    private void send(String peerPub, JSONObject payload) {
        new Thread(() -> Signaling.sendPayload(getApplicationContext(), peerPub, payload)).start();
    }

    private void broadcast(String type, JSONObject extra) {
        if (chat == null) return;
        JSONArray members = chat.optJSONArray("members");
        if (members == null) return;
        String myPub = store.identity() == null ? "" : store.identity().optString("pub");
        for (int i = 0; i < members.length(); i++) {
            String mp = members.optString(i);
            if (mp.isEmpty() || mp.equals(myPub)) continue;
            try {
                JSONObject p = basePayload(type);
                if (extra != null) {
                    java.util.Iterator<String> keys = extra.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        p.put(k, extra.opt(k));
                    }
                }
                send(mp, p);
            } catch (Exception ignored) {}
        }
    }

    private MediaConstraints sdpConstraints() {
        MediaConstraints c = new MediaConstraints();
        c.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"));
        c.mandatory.add(new MediaConstraints.KeyValuePair(
                "OfferToReceiveVideo", video ? "true" : "false"));
        return c;
    }

    private void handleSignaling(JSONObject p, String senderPub, String senderName) {
        if (ended || !chatId.equals(p.optString("chatId"))) return;
        String type = p.optString("type");
        try {
            switch (type) {
                case "group-call-join": {
                    // Existing participant offers to the joiner.
                    PeerConnection pc = createPeer(senderPub, senderName);
                    if (pc == null) return;
                    pc.createOffer(new SdpObserver() {
                        @Override public void onCreateSuccess(SessionDescription sdp) {
                            handler.post(() -> pc.setLocalDescription(new SdpObserver() {
                                @Override public void onCreateSuccess(SessionDescription s) {}
                                @Override public void onSetSuccess() {
                                    try {
                                        JSONObject offer = basePayload("group-call-offer");
                                        offer.put("sdp", sdp.description);
                                        send(senderPub, offer);
                                    } catch (Exception ignored) {}
                                }
                                @Override public void onCreateFailure(String e) {}
                                @Override public void onSetFailure(String e) {}
                            }, sdp));
                        }
                        @Override public void onSetSuccess() {}
                        @Override public void onCreateFailure(String e) {}
                        @Override public void onSetFailure(String e) {}
                    }, sdpConstraints());
                    break;
                }
                case "group-call-offer": {
                    PeerConnection pc = createPeer(senderPub, senderName);
                    if (pc == null) return;
                    SessionDescription offer = new SessionDescription(
                            SessionDescription.Type.OFFER, p.optString("sdp"));
                    pc.setRemoteDescription(new SdpObserver() {
                        @Override public void onCreateSuccess(SessionDescription s) {}
                        @Override public void onSetSuccess() {
                            handler.post(() -> {
                                remoteDescSet.put(senderPub, true);
                                flushIce(senderPub);
                                pc.createAnswer(new SdpObserver() {
                                    @Override public void onCreateSuccess(SessionDescription sdp) {
                                        handler.post(() -> pc.setLocalDescription(new SdpObserver() {
                                            @Override public void onCreateSuccess(SessionDescription s) {}
                                            @Override public void onSetSuccess() {
                                                try {
                                                    JSONObject answer = basePayload("group-call-answer");
                                                    answer.put("sdp", sdp.description);
                                                    send(senderPub, answer);
                                                } catch (Exception ignored) {}
                                            }
                                            @Override public void onCreateFailure(String e) {}
                                            @Override public void onSetFailure(String e) {}
                                        }, sdp));
                                    }
                                    @Override public void onSetSuccess() {}
                                    @Override public void onCreateFailure(String e) {}
                                    @Override public void onSetFailure(String e) {}
                                }, sdpConstraints());
                            });
                        }
                        @Override public void onCreateFailure(String e) {}
                        @Override public void onSetFailure(String e) {}
                    }, offer);
                    break;
                }
                case "group-call-answer": {
                    PeerConnection pc = peers.get(senderPub);
                    if (pc == null) return;
                    SessionDescription answer = new SessionDescription(
                            SessionDescription.Type.ANSWER, p.optString("sdp"));
                    pc.setRemoteDescription(new SdpObserver() {
                        @Override public void onCreateSuccess(SessionDescription s) {}
                        @Override public void onSetSuccess() {
                            handler.post(() -> {
                                remoteDescSet.put(senderPub, true);
                                flushIce(senderPub);
                                renderParticipants();
                            });
                        }
                        @Override public void onCreateFailure(String e) {}
                        @Override public void onSetFailure(String e) {}
                    }, answer);
                    break;
                }
                case "group-call-ice": {
                    JSONObject c = p.optJSONObject("candidate");
                    if (c == null) return;
                    IceCandidate candidate = new IceCandidate(
                            c.optString("sdpMid"), c.optInt("sdpMLineIndex"),
                            c.optString("candidate"));
                    PeerConnection pc = peers.get(senderPub);
                    if (pc != null && Boolean.TRUE.equals(remoteDescSet.get(senderPub))) {
                        pc.addIceCandidate(candidate);
                    } else {
                        pendingIce.computeIfAbsent(senderPub, k -> new ArrayList<>()).add(candidate);
                    }
                    break;
                }
                case "group-call-leave": {
                    PeerConnection pc = peers.remove(senderPub);
                    if (pc != null) pc.close();
                    peerNames.remove(senderPub);
                    remoteDescSet.remove(senderPub);
                    pendingIce.remove(senderPub);
                    renderParticipants();
                    break;
                }
            }
        } catch (Exception ignored) {}
    }

    private void flushIce(String peerPub) {
        PeerConnection pc = peers.get(peerPub);
        List<IceCandidate> list = pendingIce.remove(peerPub);
        if (pc != null && list != null) {
            for (IceCandidate c : list) pc.addIceCandidate(c);
        }
    }

    private void leave() {
        if (ended) { finish(); return; }
        ended = true;
        broadcast("group-call-leave", null);
        cleanup();
        finish();
    }

    private void cleanup() {
        for (PeerConnection pc : peers.values()) {
            try { pc.close(); } catch (Exception ignored) {}
        }
        peers.clear();
        if (videoCapturer != null) {
            try { videoCapturer.stopCapture(); } catch (Exception ignored) {}
            videoCapturer.dispose();
            videoCapturer = null;
        }
        if (surfaceTextureHelper != null) {
            surfaceTextureHelper.dispose();
            surfaceTextureHelper = null;
        }
        if (localAudioTrack != null) localAudioTrack.dispose();
        if (localVideoTrack != null) localVideoTrack.dispose();
        if (audioSource != null) audioSource.dispose();
        if (videoSource != null) videoSource.dispose();
        if (factory != null) factory.dispose();
        if (audioDeviceModule != null) audioDeviceModule.release();
        if (eglBase != null) eglBase.release();
        if (active == this) active = null;
    }

    @Override
    protected void onDestroy() {
        if (!ended) {
            ended = true;
            broadcast("group-call-leave", null);
            cleanup();
        }
        super.onDestroy();
    }
}
