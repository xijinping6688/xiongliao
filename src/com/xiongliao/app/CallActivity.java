package com.xiongliao.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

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
import org.webrtc.MediaStreamTrack;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RendererCommon;
import org.webrtc.ScreenCapturerAndroid;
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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 1-to-1 WebRTC voice/video call screen （液态玻璃 / liquid-glass UI).
 *
 * Signaling payloads (all end-to-end encrypted via {@link Signaling}):
 *   call-invite {callId, video, sdp}   call-answer {callId, sdp}
 *   call-ice    {callId, candidate:{sdpMid, sdpMLineIndex, candidate}}
 *   call-reject / call-hangup / call-busy {callId}
 * Media is DTLS-SRTP via WebRTC. ICE uses public STUN plus a public TURN
 * fallback (see buildIceServers — that TURN may be unavailable; without a
 * working TURN, calls between peers behind symmetric NATs may fail).
 */
public class CallActivity extends Activity {

    // Theme
    private static final int BG = 0xFF0A1128;
    private static final int BG2 = 0xFF0E1E42;
    private static final int CARD = 0xFF152A56;
    private static final int CARD2 = 0xFF1D3A73;
    private static final int GOLD = 0xFFF2C230;
    private static final int GOLD_LIGHT = 0xFFFFD95E;
    private static final int BLUE = 0xFF2E9BFF;
    private static final int TEXT = 0xFFF5F8FF;
    private static final int MUTED = 0xFF9DB4D8;
    private static final int DANGER = 0xFFE5534B;
    private static final int GREEN = 0xFF3FB68B;

    private static final int REQ_PERMISSIONS = 1001;
    private static final long NO_ANSWER_TIMEOUT_MS = 45_000;
    private static final long RINGING_TIMEOUT_MS = 60_000;
    private static final long ICE_DISCONNECTED_GRACE_MS = 15_000;
    private static final long ICE_FAILED_GRACE_MS = 8_000;

    private static boolean factoryInitialized;

    // Call identity (from intent extras)
    private String peerPub = "";
    private String peerName = "雄聊用户";
    private boolean video;
    private boolean incoming;
    private String callId = "";
    private String remoteOfferSdp;

    // State
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService signalingExecutor =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "call-signaling");
                t.setDaemon(true);
                return t;
            });
    private volatile boolean ended;
    private boolean cleanedUp;
    private boolean logWritten;
    private boolean permissionsGranted;
    private boolean mediaStarted;      // WebRTC init attempted
    private boolean accepted;          // incoming call accepted by me
    private boolean answerReceived;    // outgoing call answered by peer
    private boolean inviteQueued;      // invite/answer queued on executor
    private boolean remoteDescSet;
    private boolean connectedOnce;
    private long connectedAtMs;
    private boolean muted;
    private boolean speakerOn;
    private boolean cameraOn = true;
    private boolean frontCamera = true;
    private boolean remoteVideoShowing;

    private final List<IceCandidate> pendingRemoteIce = new ArrayList<>();
    private final List<JSONObject> pendingLocalIce = new ArrayList<>();

    // WebRTC objects
    private EglBase eglBase;
    private PeerConnectionFactory factory;
    private AudioDeviceModule audioDeviceModule;
    private PeerConnection peerConnection;
    private AudioSource audioSource;
    private AudioTrack localAudioTrack;
    private VideoSource videoSource;
    private VideoTrack localVideoTrack;
    private VideoTrack remoteVideoTrack;
    private CameraVideoCapturer videoCapturer;
    private ScreenCapturerAndroid screenCapturer;
    private VideoSource screenSource;
    private VideoTrack screenTrack;
    private boolean sharingScreen;
    private static final int REQ_SCREEN_CAPTURE = 2002;
    private SurfaceTextureHelper surfaceTextureHelper;

    // Audio / ringing
    private AudioManager audioManager;
    private int previousAudioMode = AudioManager.MODE_NORMAL;
    private boolean previousSpeakerOn;
    private boolean audioConfigured;
    private AudioFocusRequest audioFocusRequest;
    private Ringtone ringtone;
    private Vibrator vibrator;

    // Views
    private SurfaceViewRenderer remoteRenderer;
    private SurfaceViewRenderer localRenderer;
    private FrameLayout localPipFrame;
    private LinearLayout centerOverlay;
    private LinearLayout incomingCard;
    private LinearLayout controlsPanel;
    private TextView statusText;
    private TextView statusPillText;
    private TextView muteLabel;
    private TextView speakerLabel;
    private TextView cameraLabel;
    private Button muteButton;
    private Button speakerButton;
    private Button cameraButton;
    private Button switchButton;

    private final Runnable noAnswerTimeout = () -> {
        if (ended || connectedOnce || answerReceived) return;
        toast("对方未接听");
        endCall("call-hangup", logBodyUnansweredOutgoing());
    };
    private final Runnable ringingTimeout = () -> {
        if (ended || accepted) return;
        toast("未接来电");
        endCall("call-reject", logBodyMissedIncoming());
    };
    private final Runnable iceGraceTimeout = () -> {
        if (ended) return;
        toast("连接失败");
        endCall("call-hangup", connectedOnce ? logBodyConnected() : logBodyFailed());
    };
    private final Runnable timerTick = new Runnable() {
        @Override public void run() {
            if (ended || !connectedOnce) return;
            setStatus(formatDuration(System.currentTimeMillis() - connectedAtMs));
            handler.postDelayed(this, 500);
        }
    };

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        IntentExtras();
        if (peerPub.isEmpty() || callId.isEmpty()) {
            toast("通话参数错误");
            finish();
            return;
        }
        CallManager.register(this, callId, peerPub);
        buildUi();
        setupAudioManager();

        if (incoming) {
            setStatus(video ? "邀请你进行视频通话" : "邀请你进行语音通话");
            startRinging();
            handler.postDelayed(ringingTimeout, RINGING_TIMEOUT_MS);
        } else {
            setStatus("正在呼叫…");
        }

        if (hasRequiredPermissions()) {
            permissionsGranted = true;
            maybeStartMedia();
        } else {
            requestPermissions(requiredPermissions(), REQ_PERMISSIONS);
        }
    }

    private void IntentExtras() {
        if (getIntent() == null) return;
        peerPub = str(getIntent().getStringExtra("peerPub"));
        String name = getIntent().getStringExtra("peerName");
        if (name != null && !name.trim().isEmpty()) peerName = name.trim();
        video = getIntent().getBooleanExtra("video", false);
        incoming = getIntent().getBooleanExtra("incoming", false);
        callId = str(getIntent().getStringExtra("callId"));
        remoteOfferSdp = getIntent().getStringExtra("sdp");
    }

    private static String str(String s) { return s == null ? "" : s; }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (!ended) {
            // Destroyed without an explicit end (e.g. system reclaim):
            // still try to tell the peer and write the call log once.
            ended = true;
            queueSignaling(simplePayload(incoming && !accepted ? "call-reject" : "call-hangup"));
            writeCallLog(defaultLogBody());
        }
        cleanup();
        CallManager.unregister(this);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (incoming && !accepted) {
            onRejectClicked();
        } else {
            onHangupClicked();
        }
    }

    // ------------------------------------------------------------------
    // Permissions
    // ------------------------------------------------------------------

    private String[] requiredPermissions() {
        return video
                ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA}
                : new String[]{Manifest.permission.RECORD_AUDIO};
    }

    private boolean hasRequiredPermissions() {
        for (String p : requiredPermissions()) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERMISSIONS || ended) return;
        if (hasRequiredPermissions()) {
            permissionsGranted = true;
            maybeStartMedia();
        } else {
            toast(video ? "需要麦克风和摄像头权限才能通话" : "需要麦克风权限才能通话");
            if (incoming) {
                // Peer already signaled us: tell them we cannot take it.
                endCall("call-reject", logBodyMissedIncoming());
            } else {
                // Invite was never sent, so nothing to signal.
                endCall(null, logBodyFailed());
            }
        }
    }

    /** Start media when permissions are ready and (for incoming) accepted. */
    private void maybeStartMedia() {
        if (ended || mediaStarted || !permissionsGranted) return;
        if (incoming && !accepted) return; // wait for 接听
        mediaStarted = true;
        startMedia();
    }

    // ------------------------------------------------------------------
    // WebRTC setup
    // ------------------------------------------------------------------

    private void startMedia() {
        try {
            initWebRtc();
        } catch (Throwable t) {
            toast("通话初始化失败");
            endCall(incoming ? "call-reject" : null,
                    incoming ? logBodyMissedIncoming() : logBodyFailed());
            return;
        }
        configureCallAudio();
        if (incoming) {
            acceptIncoming();
        } else {
            startOutgoing();
        }
    }

    private void initWebRtc() {
        synchronized (CallActivity.class) {
            if (!factoryInitialized) {
                PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions
                                .builder(getApplicationContext())
                                .createInitializationOptions());
                factoryInitialized = true;
            }
        }
        eglBase = EglBase.create();
        if (video) {
            remoteRenderer.init(eglBase.getEglBaseContext(), null);
            remoteRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL);
            remoteRenderer.setEnableHardwareScaler(true);
            localRenderer.init(eglBase.getEglBaseContext(), null);
            localRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL);
            localRenderer.setEnableHardwareScaler(true);
            localRenderer.setMirror(true);
            localRenderer.setZOrderMediaOverlay(true);
        }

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
        if (factory == null) throw new IllegalStateException("factory null");

        PeerConnection.RTCConfiguration config =
                new PeerConnection.RTCConfiguration(buildIceServers());
        config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        config.continualGatheringPolicy =
                PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY;
        config.iceCandidatePoolSize = 2;

        peerConnection = factory.createPeerConnection(config, pcObserver);
        if (peerConnection == null) throw new IllegalStateException("pc null");

        // Audio track (always)
        MediaConstraints audioConstraints = new MediaConstraints();
        audioConstraints.optional.add(
                new MediaConstraints.KeyValuePair("googEchoCancellation", "true"));
        audioConstraints.optional.add(
                new MediaConstraints.KeyValuePair("googNoiseSuppression", "true"));
        audioConstraints.optional.add(
                new MediaConstraints.KeyValuePair("googAutoGainControl", "true"));
        audioConstraints.optional.add(
                new MediaConstraints.KeyValuePair("googHighpassFilter", "true"));
        audioSource = factory.createAudioSource(audioConstraints);
        localAudioTrack = factory.createAudioTrack("audio0", audioSource);
        localAudioTrack.setEnabled(!muted);
        peerConnection.addTrack(localAudioTrack);

        // Video track + camera (video calls only)
        if (video) {
            startLocalVideo();
        }
    }

    private List<PeerConnection.IceServer> buildIceServers() {
        List<PeerConnection.IceServer> servers = new ArrayList<>();
        servers.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302")
                .createIceServer());
        servers.add(PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302")
                .createIceServer());
        servers.add(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478")
                .createIceServer());
        // STUN from several providers (not only Google) for networks where
        // one provider is slow or unreachable; ICE tries them all.
        servers.add(PeerConnection.IceServer.builder("stun:stun.nextcloud.com:443")
                .createIceServer());
        servers.add(PeerConnection.IceServer.builder("stun:stun.sipgate.net:3478")
                .createIceServer());
        servers.add(PeerConnection.IceServer.builder("stun:stun.stunprotocol.org:3478")
                .createIceServer());
        servers.add(PeerConnection.IceServer.builder("stun:stun.voipbuster.com:3478")
                .createIceServer());
        servers.add(PeerConnection.IceServer.builder("stun:stun.ekiga.net:3478")
                .createIceServer());
        // Public TURN fallback (OpenRelay). This free public TURN service
        // may be rate-limited or unavailable at any time; it is only a
        // fallback for peers behind symmetric NATs where STUN cannot help.
        // For production reliability, replace with a self-hosted TURN.
        servers.add(PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80")
                .setUsername("openrelayproject")
                .setPassword("openrelayprojectsecret")
                .createIceServer());
        servers.add(PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443")
                .setUsername("openrelayproject")
                .setPassword("openrelayprojectsecret")
                .createIceServer());
        return servers;
    }

    private void startLocalVideo() {
        videoCapturer = createCameraCapturer();
        if (videoCapturer == null) {
            // No usable camera: degrade honestly to audio-only.
            toast("摄像头不可用，已切换为语音");
            cameraOn = false;
            updateControlStates();
            return;
        }
        surfaceTextureHelper = SurfaceTextureHelper.create(
                "CaptureThread", eglBase.getEglBaseContext());
        videoSource = factory.createVideoSource(videoCapturer.isScreencast());
        videoCapturer.initialize(surfaceTextureHelper, getApplicationContext(),
                videoSource.getCapturerObserver());
        videoCapturer.startCapture(1280, 720, 30);
        localVideoTrack = factory.createVideoTrack("video0", videoSource);
        localVideoTrack.setEnabled(cameraOn);
        localVideoTrack.addSink(localRenderer);
        peerConnection.addTrack(localVideoTrack);
        localPipFrame.setVisibility(View.VISIBLE);
    }

    private CameraVideoCapturer createCameraCapturer() {
        try {
            Camera2Enumerator enumerator = new Camera2Enumerator(getApplicationContext());
            String[] names = enumerator.getDeviceNames();
            String chosen = null;
            for (String name : names) {
                if (enumerator.isFrontFacing(name)) { chosen = name; break; }
            }
            if (chosen == null && names.length > 0) {
                chosen = names[0];
                frontCamera = false;
            }
            if (chosen == null) return null;
            return enumerator.createCapturer(chosen, new CameraVideoCapturer.CameraEventsHandler() {
                @Override public void onCameraError(String error) {
                    handler.post(() -> { if (!ended) toast("摄像头出错"); });
                }
                @Override public void onCameraDisconnected() {}
                @Override public void onCameraFreezed(String cameraName) {}
                @Override public void onCameraOpening(String cameraName) {}
                @Override public void onFirstFrameAvailable() {}
                @Override public void onCameraClosed() {}
            });
        } catch (Throwable t) {
            return null;
        }
    }

    private MediaConstraints sdpConstraints() {
        MediaConstraints c = new MediaConstraints();
        c.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"));
        c.mandatory.add(new MediaConstraints.KeyValuePair(
                "OfferToReceiveVideo", video ? "true" : "false"));
        return c;
    }

    private void startOutgoing() {
        setStatus("正在呼叫…");
        handler.postDelayed(noAnswerTimeout, NO_ANSWER_TIMEOUT_MS);
        peerConnection.createOffer(new SdpObserver() {
            @Override public void onCreateSuccess(SessionDescription sdp) {
                handler.post(() -> {
                    if (ended || peerConnection == null) return;
                    peerConnection.setLocalDescription(new SdpObserver() {
                        @Override public void onCreateSuccess(SessionDescription s) {}
                        @Override public void onSetSuccess() {
                            handler.post(() -> {
                                if (ended) return;
                                JSONObject payload = simplePayload("call-invite");
                                try {
                                    payload.put("video", video);
                                    payload.put("sdp", sdp.description);
                                } catch (Exception ignored) {}
                                queueInviteOrAnswer(payload);
                            });
                        }
                        @Override public void onCreateFailure(String error) {}
                        @Override public void onSetFailure(String error) {
                            handler.post(() -> onSdpFailure());
                        }
                    }, sdp);
                });
            }
            @Override public void onSetSuccess() {}
            @Override public void onCreateFailure(String error) {
                handler.post(() -> onSdpFailure());
            }
            @Override public void onSetFailure(String error) {
                handler.post(() -> onSdpFailure());
            }
        }, sdpConstraints());
    }

    private void acceptIncoming() {
        if (remoteOfferSdp == null || remoteOfferSdp.isEmpty()) {
            toast("来电信息不完整");
            endCall("call-reject", logBodyMissedIncoming());
            return;
        }
        setStatus("连接中…");
        SessionDescription offer =
                new SessionDescription(SessionDescription.Type.OFFER, remoteOfferSdp);
        peerConnection.setRemoteDescription(new SdpObserver() {
            @Override public void onCreateSuccess(SessionDescription s) {}
            @Override public void onSetSuccess() {
                handler.post(() -> {
                    if (ended || peerConnection == null) return;
                    onRemoteDescriptionSet();
                    peerConnection.createAnswer(new SdpObserver() {
                        @Override public void onCreateSuccess(SessionDescription answer) {
                            handler.post(() -> {
                                if (ended || peerConnection == null) return;
                                peerConnection.setLocalDescription(new SdpObserver() {
                                    @Override public void onCreateSuccess(SessionDescription s) {}
                                    @Override public void onSetSuccess() {
                                        handler.post(() -> {
                                            if (ended) return;
                                            JSONObject payload = simplePayload("call-answer");
                                            try {
                                                payload.put("sdp", answer.description);
                                            } catch (Exception ignored) {}
                                            queueInviteOrAnswer(payload);
                                        });
                                    }
                                    @Override public void onCreateFailure(String error) {}
                                    @Override public void onSetFailure(String error) {
                                        handler.post(() -> onSdpFailure());
                                    }
                                }, answer);
                            });
                        }
                        @Override public void onSetSuccess() {}
                        @Override public void onCreateFailure(String error) {
                            handler.post(() -> onSdpFailure());
                        }
                        @Override public void onSetFailure(String error) {
                            handler.post(() -> onSdpFailure());
                        }
                    }, sdpConstraints());
                });
            }
            @Override public void onCreateFailure(String error) {}
            @Override public void onSetFailure(String error) {
                handler.post(() -> onSdpFailure());
            }
        }, offer);
    }

    private void onSdpFailure() {
        if (ended) return;
        toast("通话连接失败");
        endCall("call-hangup", connectedOnce ? logBodyConnected() : logBodyFailed());
    }

    private void onRemoteDescriptionSet() {
        remoteDescSet = true;
        List<IceCandidate> queued;
        synchronized (pendingRemoteIce) {
            queued = new ArrayList<>(pendingRemoteIce);
            pendingRemoteIce.clear();
        }
        if (peerConnection != null) {
            for (IceCandidate candidate : queued) {
                peerConnection.addIceCandidate(candidate);
            }
        }
    }

    // ------------------------------------------------------------------
    // PeerConnection observer
    // ------------------------------------------------------------------

    private final PeerConnection.Observer pcObserver = new PeerConnection.Observer() {
        @Override public void onSignalingChange(PeerConnection.SignalingState state) {}
        @Override public void onIceConnectionReceivingChange(boolean receiving) {}
        @Override public void onIceGatheringChange(PeerConnection.IceGatheringState state) {}
        @Override public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
        @Override public void onRemoveStream(MediaStream stream) {}
        @Override public void onDataChannel(org.webrtc.DataChannel channel) {}
        @Override public void onRenegotiationNeeded() {}

        @Override
        public void onIceCandidate(IceCandidate candidate) {
            if (ended || candidate == null) return;
            try {
                JSONObject cand = new JSONObject();
                cand.put("sdpMid", candidate.sdpMid == null ? "" : candidate.sdpMid);
                cand.put("sdpMLineIndex", candidate.sdpMLineIndex);
                cand.put("candidate", candidate.sdp == null ? "" : candidate.sdp);
                JSONObject payload = simplePayload("call-ice");
                payload.put("candidate", cand);
                synchronized (pendingLocalIce) {
                    if (!inviteQueued) {
                        // Peer must receive invite/answer before ICE.
                        pendingLocalIce.add(payload);
                        return;
                    }
                }
                queueSignaling(payload);
            } catch (Exception ignored) {}
        }

        @Override
        public void onIceConnectionChange(PeerConnection.IceConnectionState state) {
            handler.post(() -> {
                if (ended) return;
                switch (state) {
                    case CONNECTED:
                    case COMPLETED:
                        handler.removeCallbacks(iceGraceTimeout);
                        onConnected();
                        break;
                    case DISCONNECTED:
                        setStatus("重连中…");
                        handler.removeCallbacks(iceGraceTimeout);
                        handler.postDelayed(iceGraceTimeout, ICE_DISCONNECTED_GRACE_MS);
                        break;
                    case FAILED:
                        setStatus("连接失败");
                        handler.removeCallbacks(iceGraceTimeout);
                        handler.postDelayed(iceGraceTimeout, ICE_FAILED_GRACE_MS);
                        break;
                    case CHECKING:
                        if (!connectedOnce) setStatus("连接中…");
                        break;
                    default:
                        break;
                }
            });
        }

        @Override
        public void onAddStream(MediaStream stream) {
            if (stream != null && !stream.videoTracks.isEmpty()) {
                onRemoteVideoTrack(stream.videoTracks.get(0));
            }
        }

        @Override
        public void onAddTrack(RtpReceiver receiver, MediaStream[] streams) {
            if (receiver != null) onRemoteTrack(receiver.track());
        }

        @Override
        public void onTrack(RtpTransceiver transceiver) {
            if (transceiver != null && transceiver.getReceiver() != null) {
                onRemoteTrack(transceiver.getReceiver().track());
            }
        }
    };

    private void onRemoteTrack(MediaStreamTrack track) {
        if (track == null) return;
        if (MediaStreamTrack.VIDEO_TRACK_KIND.equals(track.kind())
                && track instanceof VideoTrack) {
            onRemoteVideoTrack((VideoTrack) track);
        } else if (MediaStreamTrack.AUDIO_TRACK_KIND.equals(track.kind())) {
            handler.post(() -> { if (!ended) onConnected(); });
        }
    }

    private void onRemoteVideoTrack(VideoTrack track) {
        handler.post(() -> {
            if (ended || track == null) return;
            if (remoteVideoTrack != track) {
                if (remoteVideoTrack != null && video) {
                    remoteVideoTrack.removeSink(remoteRenderer);
                }
                remoteVideoTrack = track;
                if (video) remoteVideoTrack.addSink(remoteRenderer);
            }
            if (video) {
                remoteVideoShowing = true;
                remoteRenderer.setVisibility(View.VISIBLE);
                centerOverlay.setVisibility(View.GONE);
            }
            onConnected();
        });
    }

    private void onConnected() {
        if (ended) return;
        handler.removeCallbacks(noAnswerTimeout);
        if (!connectedOnce) {
            connectedOnce = true;
            connectedAtMs = System.currentTimeMillis();
            handler.removeCallbacks(timerTick);
            handler.post(timerTick);
        }
    }

    // ------------------------------------------------------------------
    // Signaling in / out
    // ------------------------------------------------------------------

    /** Called by CallManager.dispatch on an arbitrary thread. */
    public void handleSignaling(JSONObject payload, String senderPub, String senderName) {
        if (payload == null) return;
        handler.post(() -> {
            if (ended) return;
            String type = payload.optString("type", "");
            switch (type) {
                case "call-answer":
                    onRemoteAnswer(payload.optString("sdp", ""));
                    break;
                case "call-ice":
                    onRemoteIce(payload.optJSONObject("candidate"));
                    break;
                case "call-reject":
                    toast("对方已拒绝");
                    endCall(null, logBodyRejectedByPeer());
                    break;
                case "call-busy":
                    toast("对方忙线中");
                    endCall(null, logBodyBusy());
                    break;
                case "call-hangup":
                    if (incoming && !accepted) {
                        toast("对方已取消");
                        endCall(null, logBodyMissedIncoming());
                    } else {
                        toast("对方已挂断");
                        endCall(null, connectedOnce
                                ? logBodyConnected() : logBodyFailed());
                    }
                    break;
                default:
                    break;
            }
        });
    }

    private void onRemoteAnswer(String sdp) {
        if (incoming || remoteDescSet || sdp == null || sdp.isEmpty()) return;
        answerReceived = true;
        handler.removeCallbacks(noAnswerTimeout);
        setStatus("连接中…");
        if (peerConnection == null) return; // media not started yet; answer lost
        SessionDescription answer =
                new SessionDescription(SessionDescription.Type.ANSWER, sdp);
        peerConnection.setRemoteDescription(new SdpObserver() {
            @Override public void onCreateSuccess(SessionDescription s) {}
            @Override public void onSetSuccess() {
                handler.post(() -> { if (!ended) onRemoteDescriptionSet(); });
            }
            @Override public void onCreateFailure(String error) {}
            @Override public void onSetFailure(String error) {
                handler.post(() -> onSdpFailure());
            }
        }, answer);
    }

    private void onRemoteIce(JSONObject cand) {
        if (cand == null) return;
        String sdp = cand.optString("candidate", "");
        if (sdp.isEmpty()) return;
        IceCandidate candidate = new IceCandidate(
                cand.optString("sdpMid", ""),
                cand.optInt("sdpMLineIndex", 0),
                sdp);
        if (!remoteDescSet || peerConnection == null) {
            synchronized (pendingRemoteIce) {
                pendingRemoteIce.add(candidate);
            }
        } else {
            peerConnection.addIceCandidate(candidate);
        }
    }

    private JSONObject simplePayload(String type) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("type", type);
            payload.put("callId", callId);
        } catch (Exception ignored) {}
        return payload;
    }

    /** Queue invite/answer, then flush any ICE candidates gathered early. */
    private void queueInviteOrAnswer(JSONObject payload) {
        queueSignaling(payload);
        List<JSONObject> queued;
        synchronized (pendingLocalIce) {
            inviteQueued = true;
            queued = new ArrayList<>(pendingLocalIce);
            pendingLocalIce.clear();
        }
        for (JSONObject ice : queued) queueSignaling(ice);
    }

    private void queueSignaling(JSONObject payload) {
        if (payload == null) return;
        final Context appCtx = getApplicationContext();
        final String peer = peerPub;
        try {
            signalingExecutor.execute(() -> Signaling.sendPayload(appCtx, peer, payload));
        } catch (Exception ignored) {
            // Executor shut down during teardown; nothing more we can do.
        }
    }

    // ------------------------------------------------------------------
    // User actions
    // ------------------------------------------------------------------

    private void onAcceptClicked() {
        if (ended || accepted) return;
        accepted = true;
        stopRinging();
        handler.removeCallbacks(ringingTimeout);
        incomingCard.setVisibility(View.GONE);
        centerOverlay.setVisibility(View.VISIBLE);
        controlsPanel.setVisibility(View.VISIBLE);
        setStatus("连接中…");
        if (!permissionsGranted) {
            if (hasRequiredPermissions()) {
                permissionsGranted = true;
            } else {
                requestPermissions(requiredPermissions(), REQ_PERMISSIONS);
                return;
            }
        }
        maybeStartMedia();
    }

    private void onRejectClicked() {
        if (ended) return;
        endCall("call-reject", logBodyRejectedByMe());
    }

    private void onHangupClicked() {
        if (ended) return;
        String body;
        if (connectedOnce) body = logBodyConnected();
        else if (incoming && !accepted) body = logBodyRejectedByMe();
        else if (!incoming && !answerReceived) body = logBodyCancelledOutgoing();
        else body = logBodyFailed();
        endCall(incoming && !accepted ? "call-reject" : "call-hangup", body);
    }

    private void onMuteClicked() {
        muted = !muted;
        if (localAudioTrack != null) localAudioTrack.setEnabled(!muted);
        updateControlStates();
    }

    private void onSpeakerClicked() {
        speakerOn = !speakerOn;
        applySpeakerRoute();
        updateControlStates();
    }

    private void onCameraClicked() {
        cameraOn = !cameraOn;
        if (localVideoTrack != null) localVideoTrack.setEnabled(cameraOn);
        localPipFrame.setVisibility(cameraOn && localVideoTrack != null
                ? View.VISIBLE : View.GONE);
        updateControlStates();
    }

    private void onSwitchCameraClicked() {
        if (videoCapturer == null) return;
        videoCapturer.switchCamera(new CameraVideoCapturer.CameraSwitchHandler() {
            @Override public void onCameraSwitchDone(boolean isFrontCamera) {
                handler.post(() -> {
                    frontCamera = isFrontCamera;
                    if (localRenderer != null) localRenderer.setMirror(isFrontCamera);
                });
            }
            @Override public void onCameraSwitchError(String error) {
                handler.post(() -> { if (!ended) toast("切换摄像头失败"); });
            }
        });
    }

    // ------------------------------------------------------------------
    // Audio routing & ringing
    // ------------------------------------------------------------------

    private void setupAudioManager() {
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (audioManager != null) {
            previousAudioMode = audioManager.getMode();
            previousSpeakerOn = audioManager.isSpeakerphoneOn();
        }
        speakerOn = video; // video calls default to speaker, voice to earpiece
    }

    private void configureCallAudio() {
        if (audioManager == null || audioConfigured) return;
        audioConfigured = true;
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            audioFocusRequest = new AudioFocusRequest.Builder(
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .build();
            audioManager.requestAudioFocus(audioFocusRequest);
        } catch (Exception ignored) {}
        try {
            audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
        } catch (Exception ignored) {}
        applySpeakerRoute();
        updateControlStates();
    }

    private void applySpeakerRoute() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                int wanted = speakerOn
                        ? android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                        : android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE;
                for (android.media.AudioDeviceInfo device
                        : audioManager.getAvailableCommunicationDevices()) {
                    if (device.getType() == wanted) {
                        if (audioManager.setCommunicationDevice(device)) return;
                        break;
                    }
                }
                if (!speakerOn) {
                    // No earpiece (e.g. tablet): fall back to default route.
                    audioManager.clearCommunicationDevice();
                    return;
                }
            }
            audioManager.setSpeakerphoneOn(speakerOn);
        } catch (Exception ignored) {}
    }

    private void restoreAudio() {
        if (audioManager == null || !audioConfigured) return;
        audioConfigured = false;
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                audioManager.clearCommunicationDevice();
            }
            audioManager.setSpeakerphoneOn(previousSpeakerOn);
            audioManager.setMode(previousAudioMode);
            if (audioFocusRequest != null) {
                audioManager.abandonAudioFocusRequest(audioFocusRequest);
            }
        } catch (Exception ignored) {}
    }

    private void startRinging() {
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            if (uri != null) {
                ringtone = RingtoneManager.getRingtone(getApplicationContext(), uri);
                if (ringtone != null) ringtone.play();
            }
        } catch (Exception ignored) {}
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                android.os.VibratorManager vm = (android.os.VibratorManager)
                        getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                vibrator = vm != null ? vm.getDefaultVibrator() : null;
            } else {
                vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                vibrator.vibrate(VibrationEffect.createWaveform(
                        new long[]{0, 600, 400, 600, 1000}, 0));
            }
        } catch (Exception ignored) {}
    }

    private void stopRinging() {
        try {
            if (ringtone != null && ringtone.isPlaying()) ringtone.stop();
        } catch (Exception ignored) {}
        ringtone = null;
        try {
            if (vibrator != null) vibrator.cancel();
        } catch (Exception ignored) {}
        vibrator = null;
    }

    // ------------------------------------------------------------------
    // End of call, call log, cleanup
    // ------------------------------------------------------------------

    /**
     * End the call exactly once: optionally signal the peer, write the
     * call-log message, clean up media and finish.
     *
     * @param signalType payload type to send ("call-hangup"/"call-reject"),
     *                   or null when the peer already ended the call or was
     *                   never signaled.
     */
    private void endCall(String signalType, String logBody) {
        if (ended) return;
        ended = true;
        handler.removeCallbacks(noAnswerTimeout);
        handler.removeCallbacks(ringingTimeout);
        handler.removeCallbacks(iceGraceTimeout);
        handler.removeCallbacks(timerTick);
        stopRinging();
        if (signalType != null) queueSignaling(simplePayload(signalType));
        writeCallLog(logBody);
        cleanup();
        finish();
    }

    private String callKindLabel() { return video ? "📹 视频通话" : "📞 语音通话"; }
    private String logBodyConnected() {
        long dur = connectedAtMs > 0 ? System.currentTimeMillis() - connectedAtMs : 0;
        return callKindLabel() + " " + formatDuration(dur);
    }
    private String logBodyMissedIncoming() { return video ? "📹 未接来电" : "📞 未接来电"; }
    private String logBodyRejectedByMe() { return video ? "📹 已拒绝来电" : "📞 已拒绝来电"; }
    private String logBodyRejectedByPeer() { return video ? "📹 对方已拒绝" : "📞 对方已拒绝"; }
    private String logBodyBusy() { return video ? "📹 对方忙线中" : "📞 对方忙线中"; }
    private String logBodyUnansweredOutgoing() { return video ? "📹 对方未接听" : "📞 对方未接听"; }
    private String logBodyCancelledOutgoing() { return video ? "📹 已取消呼叫" : "📞 已取消呼叫"; }
    private String logBodyFailed() { return video ? "📹 通话未接通" : "📞 通话未接通"; }
    private String defaultLogBody() {
        if (connectedOnce) return logBodyConnected();
        if (incoming && !accepted) return logBodyMissedIncoming();
        if (!incoming && !answerReceived) return logBodyCancelledOutgoing();
        return logBodyFailed();
    }

    private void writeCallLog(String body) {
        if (logWritten) return;
        logWritten = true;
        try {
            Store store = Store.get(getApplicationContext());
            if (store == null || peerPub.isEmpty()) return;
            JSONObject chat = store.dmChatFor(peerPub);
            if (chat == null) {
                chat = new JSONObject();
                chat.put("id", Store.newId());
                chat.put("type", "dm");
                chat.put("title", peerName);
                chat.put("peerPub", peerPub);
                chat.put("lastTs", System.currentTimeMillis());
                store.chats().put(chat);
            }
            boolean mine = !incoming;
            String senderName = peerName;
            if (mine && store.hasIdentity()) {
                senderName = store.identity().optString("name", "雄聊用户");
            }
            long now = System.currentTimeMillis();
            JSONObject m = new JSONObject();
            m.put("id", Store.newId());
            m.put("chatId", chat.optString("id"));
            m.put("kind", "text");
            m.put("body", body);
            m.put("mine", mine);
            m.put("senderName", senderName);
            m.put("ts", now);
            m.put("read", true);
            m.put("status", "sent");
            store.messages().put(m);
            chat.put("lastTs", now);
            store.save();
        } catch (Exception ignored) {}
    }

    private void cleanup() {
        stopScreenShare();
        if (cleanedUp) return;
        cleanedUp = true;
        stopRinging();
        restoreAudio();
        try {
            if (videoCapturer != null) {
                try { videoCapturer.stopCapture(); } catch (Exception ignored) {}
                videoCapturer.dispose();
            }
        } catch (Exception ignored) {}
        videoCapturer = null;
        try {
            if (localVideoTrack != null) {
                if (video) localVideoTrack.removeSink(localRenderer);
                localVideoTrack.dispose();
            }
        } catch (Exception ignored) {}
        localVideoTrack = null;
        try {
            if (remoteVideoTrack != null && video) {
                remoteVideoTrack.removeSink(remoteRenderer);
            }
        } catch (Exception ignored) {}
        remoteVideoTrack = null;
        try { if (localAudioTrack != null) localAudioTrack.dispose(); }
        catch (Exception ignored) {}
        localAudioTrack = null;
        try { if (videoSource != null) videoSource.dispose(); } catch (Exception ignored) {}
        videoSource = null;
        try { if (audioSource != null) audioSource.dispose(); } catch (Exception ignored) {}
        audioSource = null;
        try {
            if (surfaceTextureHelper != null) surfaceTextureHelper.dispose();
        } catch (Exception ignored) {}
        surfaceTextureHelper = null;
        try {
            if (peerConnection != null) {
                peerConnection.close();
                peerConnection.dispose();
            }
        } catch (Exception ignored) {}
        peerConnection = null;
        try { if (factory != null) factory.dispose(); } catch (Exception ignored) {}
        factory = null;
        try { if (audioDeviceModule != null) audioDeviceModule.release(); }
        catch (Exception ignored) {}
        audioDeviceModule = null;
        if (video) {
            try { if (remoteRenderer != null) remoteRenderer.release(); }
            catch (Exception ignored) {}
            try { if (localRenderer != null) localRenderer.release(); }
            catch (Exception ignored) {}
        }
        try { if (eglBase != null) eglBase.release(); } catch (Exception ignored) {}
        eglBase = null;
        // Queued signaling (e.g. hangup) still runs; new tasks are rejected.
        signalingExecutor.shutdown();
    }

    private void toast(String msg) {
        handler.post(() -> {
            try {
                Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
            } catch (Exception ignored) {}
        });
    }

    private static String formatDuration(long ms) {
        long totalSec = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60);
    }

    private void onShareScreenClicked() {
        if (sharingScreen) {
            stopScreenShare();
            return;
        }
        try {
            android.media.projection.MediaProjectionManager mpm =
                    (android.media.projection.MediaProjectionManager)
                            getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null) { toast("这台手机不支持屏幕共享"); return; }
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_SCREEN_CAPTURE);
        } catch (Exception e) {
            toast("无法启动屏幕共享");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_SCREEN_CAPTURE) return;
        if (resultCode != RESULT_OK || data == null) {
            toast("已取消屏幕共享");
            return;
        }
        try {
            Intent svc = new Intent(this, ScreenShareService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);
            screenCapturer = new ScreenCapturerAndroid(data,
                    new android.media.projection.MediaProjection.Callback() {
                        @Override public void onStop() {
                            handler.post(() -> stopScreenShare());
                        }
                    });
            SurfaceTextureHelper helper = SurfaceTextureHelper.create(
                    "ScreenCaptureThread", eglBase.getEglBaseContext());
            screenSource = factory.createVideoSource(true);
            screenCapturer.initialize(helper, getApplicationContext(),
                    screenSource.getCapturerObserver());
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            screenCapturer.startCapture(dm.widthPixels, dm.heightPixels, 15);
            screenTrack = factory.createVideoTrack("screen0", screenSource);
            // Replace camera track with screen track on the sender.
            for (org.webrtc.RtpSender sender : peerConnection.getSenders()) {
                if (sender.track() != null
                        && "video".equals(sender.track().kind())) {
                    sender.setTrack(screenTrack, false);
                    break;
                }
            }
            sharingScreen = true;
            toast("正在共享屏幕，再点一次停止");
        } catch (Exception e) {
            toast("屏幕共享失败：" + e.getMessage());
        }
    }

    private void stopScreenShare() {
        if (!sharingScreen && screenCapturer == null) return;
        sharingScreen = false;
        try {
            if (peerConnection != null && localVideoTrack != null) {
                for (org.webrtc.RtpSender sender : peerConnection.getSenders()) {
                    if (sender.track() != null && "video".equals(sender.track().kind())) {
                        sender.setTrack(localVideoTrack, false);
                        break;
                    }
                }
            }
        } catch (Exception ignored) {}
        try { if (screenCapturer != null) screenCapturer.stopCapture(); } catch (Exception ignored) {}
        try { if (screenCapturer != null) screenCapturer.dispose(); } catch (Exception ignored) {}
        screenCapturer = null;
        try { if (screenTrack != null) screenTrack.dispose(); } catch (Exception ignored) {}
        screenTrack = null;
        try { if (screenSource != null) screenSource.dispose(); } catch (Exception ignored) {}
        screenSource = null;
        try { stopService(new Intent(this, ScreenShareService.class)); } catch (Exception ignored) {}
        toast("屏幕共享已停止");
    }

    // ------------------------------------------------------------------
    // Liquid-glass （液态玻璃） programmatic UI
    // ------------------------------------------------------------------

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /**
     * Frosted-glass background: translucent tinted base, layered white
     * gradient, specular highlight band along the top edge and a bright
     * hairline stroke. True backdrop blur is not available for arbitrary
     * views pre-API 31 (and RenderEffect blurs a view's own content, not
     * what is behind it), so the frosted look is faked with layered
     * translucency over the colorful gradient backdrop; on API 31+ the
     * backdrop itself additionally gets a RenderEffect blur.
     */
    private static class GlassDrawable extends Drawable {
        private final float radius;
        private final int baseColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        GlassDrawable(float radiusPx, int baseColor) {
            this.radius = radiusPx;
            this.baseColor = baseColor;
        }

        @Override
        public void draw(Canvas canvas) {
            RectF rect = new RectF(getBounds());
            rect.inset(0.75f, 0.75f);
            float r = Math.min(radius, Math.min(rect.width(), rect.height()) / 2f);

            // Tinted translucent base
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setColor(baseColor);
            canvas.drawRoundRect(rect, r, r, paint);

            // Layered white gradient (brighter at top)
            paint.setShader(new LinearGradient(rect.left, rect.top, rect.left, rect.bottom,
                    new int[]{0x59FFFFFF, 0x26FFFFFF, 0x14FFFFFF},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rect, r, r, paint);

            // Specular top-edge highlight band
            canvas.save();
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(rect, r, r, android.graphics.Path.Direction.CW);
            canvas.clipPath(clip);
            float bandH = rect.height() * 0.42f;
            paint.setShader(new LinearGradient(rect.left, rect.top, rect.left, rect.top + bandH,
                    0x73FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            canvas.drawRect(rect.left, rect.top, rect.right, rect.top + bandH, paint);
            // Diagonal liquid sheen.
            paint.setShader(new LinearGradient(rect.left, rect.top,
                    rect.left + rect.width() * 0.9f, rect.bottom,
                    new int[]{0x40FFFFFF, 0x14FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.35f, 0.7f}, Shader.TileMode.CLAMP));
            canvas.drawRect(rect, paint);
            // Bottom inner glow.
            float glowH = Math.max(4f, rect.height() * 0.3f);
            paint.setShader(new LinearGradient(rect.left, rect.bottom - glowH,
                    rect.left, rect.bottom, 0x00FFFFFF, 0x26BEE1FF,
                    Shader.TileMode.CLAMP));
            canvas.drawRect(rect.left, rect.bottom - glowH, rect.right, rect.bottom, paint);
            canvas.restore();

            // Bright hairline stroke + inner top rim light
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            paint.setColor(0x8CFFFFFF);
            canvas.drawRoundRect(rect, r, r, paint);
            paint.setStrokeWidth(2.5f);
            paint.setColor(0xB3FFFFFF);
            float inset = Math.min(r * 0.9f, rect.width() * 0.18f);
            canvas.drawLine(rect.left + inset, rect.top + 1.5f,
                    rect.right - inset, rect.top + 1.5f, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
        }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** Colorful gradient backdrop: deep navy -> bright blue, warm glows. */
    private static class BackdropView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        BackdropView(Context ctx) { super(ctx); }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            paint.setShader(new LinearGradient(0, 0, w * 0.35f, h,
                    new int[]{BG, BG2, 0xFF123A7A, 0xFF0B2A5E},
                    new float[]{0f, 0.4f, 0.75f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            glow(canvas, w * 0.88f, h * 0.08f, w * 0.75f, 0x66F2C230); // warm gold
            glow(canvas, w * 0.08f, h * 0.30f, w * 0.85f, 0x552E9BFF); // bright blue
            glow(canvas, w * 0.72f, h * 0.92f, w * 0.80f, 0x40FFD95E); // warm yellow
            glow(canvas, w * 0.20f, h * 0.98f, w * 0.70f, 0x333FB68B); // soft green
            paint.setShader(null);
        }

        private void glow(Canvas canvas, float cx, float cy, float radius, int color) {
            paint.setShader(new RadialGradient(cx, cy, radius,
                    color, 0x00000000, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, radius, paint);
        }
    }

    private void applyGlass(View view, float radiusDp, int baseColor, float elevationDp) {
        view.setBackground(new GlassDrawable(dp(radiusDp), baseColor));
        view.setElevation(dp(elevationDp));
        final float r = dp(radiusDp);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r);
            }
        });
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return tv;
    }

    private FrameLayout buildAvatar(int sizeDp, float letterSp) {
        FrameLayout frame = new FrameLayout(this);
        frame.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        applyGlass(frame, sizeDp / 2f, 0x331D3A73, 14);
        View inner = new View(this);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(
                dp(sizeDp - 14), dp(sizeDp - 14), Gravity.CENTER);
        inner.setLayoutParams(ip);
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{BLUE, CARD2, 0xFF8A6D1F});
        grad.setShape(GradientDrawable.OVAL);
        grad.setStroke(dp(1), 0x66FFFFFF);
        inner.setBackground(grad);
        frame.addView(inner);
        String initial = peerName.isEmpty() ? "雄"
                : peerName.substring(0, peerName.offsetByCodePoints(0, 1));
        TextView letter = text(initial, letterSp, TEXT, true);
        letter.setGravity(Gravity.CENTER);
        letter.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        frame.addView(letter);
        return frame;
    }

    private static class Control {
        LinearLayout root;
        Button button;
        TextView label;
    }

    private Control buildControl(String emoji, String label, int baseColor,
                                 View.OnClickListener listener) {
        Control c = new Control();
        c.root = new LinearLayout(this);
        c.root.setOrientation(LinearLayout.VERTICAL);
        c.root.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams rootLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rootLp.setMargins(dp(7), 0, dp(7), 0);
        c.root.setLayoutParams(rootLp);

        c.button = new Button(this);
        c.button.setText(emoji);
        c.button.setTextSize(22);
        c.button.setTextColor(TEXT);
        c.button.setAllCaps(false);
        c.button.setPadding(0, 0, 0, 0);
        c.button.setLayoutParams(new LinearLayout.LayoutParams(dp(62), dp(62)));
        applyGlass(c.button, 31, baseColor, 10);
        LiquidGlass.pressAnim(c.button);
        c.button.setOnClickListener(listener);
        c.root.addView(c.button);

        c.label = text(label, 12, TEXT, false);
        c.label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.setMargins(0, dp(6), 0, 0);
        c.label.setLayoutParams(labelLp);
        c.root.addView(c.label);
        return c;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);

        BackdropView backdrop = new BackdropView(this);
        backdrop.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (Build.VERSION.SDK_INT >= 31) {
            // Decorative only; pre-31 the radial-gradient glows are already soft.
            backdrop.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                    dp(18), dp(18), Shader.TileMode.CLAMP));
        }
        root.addView(backdrop);

        remoteRenderer = new SurfaceViewRenderer(this);
        remoteRenderer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        remoteRenderer.setVisibility(View.GONE);
        root.addView(remoteRenderer);

        // Center overlay: avatar + name + status (voice / connecting)
        centerOverlay = new LinearLayout(this);
        centerOverlay.setOrientation(LinearLayout.VERTICAL);
        centerOverlay.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams centerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        centerLp.setMargins(dp(24), 0, dp(24), dp(90));
        centerOverlay.setLayoutParams(centerLp);
        FrameLayout avatar = buildAvatar(136, 54);
        LinearLayout.LayoutParams avatarLp = new LinearLayout.LayoutParams(dp(136), dp(136));
        avatarLp.gravity = Gravity.CENTER_HORIZONTAL;
        avatar.setLayoutParams(avatarLp);
        centerOverlay.addView(avatar);
        TextView nameView = text(peerName, 30, TEXT, true);
        nameView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.setMargins(0, dp(22), 0, 0);
        nameView.setLayoutParams(nameLp);
        centerOverlay.addView(nameView);
        statusText = text("", 16, GOLD_LIGHT, false);
        statusText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.setMargins(0, dp(10), 0, 0);
        statusText.setLayoutParams(statusLp);
        centerOverlay.addView(statusText);
        root.addView(centerOverlay);

        // Top glass pill: encryption note + status/timer (visible over video)
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(16), dp(9), dp(16), dp(9));
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        pillLp.setMargins(dp(16), dp(20), dp(16), 0);
        pill.setLayoutParams(pillLp);
        applyGlass(pill, 999, 0x40152A56, 8);
        pill.addView(text("🔒 雄聊加密通话", 13, TEXT, true));
        statusPillText = text("", 13, GOLD_LIGHT, false);
        LinearLayout.LayoutParams pillStatusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillStatusLp.setMargins(dp(10), 0, 0, 0);
        statusPillText.setLayoutParams(pillStatusLp);
        pill.addView(statusPillText);
        root.addView(pill);

        // Local PiP (video only)
        localPipFrame = new FrameLayout(this);
        FrameLayout.LayoutParams pipLp = new FrameLayout.LayoutParams(
                dp(108), dp(144), Gravity.BOTTOM | Gravity.END);
        pipLp.setMargins(0, 0, dp(16), dp(158));
        localPipFrame.setLayoutParams(pipLp);
        applyGlass(localPipFrame, 22, 0x33152A56, 14);
        localPipFrame.setClipToOutline(true);
        localRenderer = new SurfaceViewRenderer(this);
        localRenderer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        localRenderer.setClipToOutline(true);
        localRenderer.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(22));
            }
        });
        localPipFrame.addView(localRenderer);
        localPipFrame.setVisibility(View.GONE);
        root.addView(localPipFrame);

        // Incoming-call glass card
        incomingCard = buildIncomingCard();
        root.addView(incomingCard);

        // Bottom controls glass panel
        controlsPanel = buildControlsPanel();
        root.addView(controlsPanel);

        if (incoming) {
            centerOverlay.setVisibility(View.GONE);
            controlsPanel.setVisibility(View.GONE);
            incomingCard.setVisibility(View.VISIBLE);
        } else {
            incomingCard.setVisibility(View.GONE);
        }
        updateControlStates();
        setContentView(root);
        LiquidGlass.enterAnim(root);
    }

    private LinearLayout buildIncomingCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(28), dp(32), dp(28), dp(28));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        lp.setMargins(dp(24), 0, dp(24), dp(40));
        card.setLayoutParams(lp);
        applyGlass(card, 38, 0x59152A56, 20);

        FrameLayout avatar = buildAvatar(104, 42);
        LinearLayout.LayoutParams avatarLp = new LinearLayout.LayoutParams(dp(104), dp(104));
        avatarLp.gravity = Gravity.CENTER_HORIZONTAL;
        avatar.setLayoutParams(avatarLp);
        card.addView(avatar);

        TextView name = text(peerName, 27, TEXT, true);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.setMargins(0, dp(18), 0, 0);
        name.setLayoutParams(nameLp);
        card.addView(name);

        TextView sub = text(video ? "邀请你进行视频通话" : "邀请你进行语音通话",
                15, MUTED, false);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.setMargins(0, dp(8), 0, dp(26));
        sub.setLayoutParams(subLp);
        card.addView(sub);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button reject = pillButton("拒绝", 0xB3E5534B);
        LinearLayout.LayoutParams rejectLp = new LinearLayout.LayoutParams(
                0, dp(60), 1f);
        rejectLp.setMargins(0, 0, dp(8), 0);
        reject.setLayoutParams(rejectLp);
        reject.setOnClickListener(v -> onRejectClicked());
        row.addView(reject);

        Button accept = pillButton("接听", 0xB33FB68B);
        LinearLayout.LayoutParams acceptLp = new LinearLayout.LayoutParams(
                0, dp(60), 1f);
        acceptLp.setMargins(dp(8), 0, 0, 0);
        accept.setLayoutParams(acceptLp);
        accept.setOnClickListener(v -> onAcceptClicked());
        row.addView(accept);

        card.addView(row);
        return card;
    }

    private Button pillButton(String label, int baseColor) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(18);
        b.setTextColor(TEXT);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        applyGlass(b, 30, baseColor, 12);
        return b;
    }

    private LinearLayout buildControlsPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(dp(14), dp(16), dp(14), dp(14));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.setMargins(dp(16), 0, dp(16), dp(26));
        panel.setLayoutParams(lp);
        applyGlass(panel, 36, 0x47152A56, 18);

        Control mute = buildControl("🎤", "静音", 0x2EFFFFFF, v -> onMuteClicked());
        muteButton = mute.button;
        muteLabel = mute.label;
        panel.addView(mute.root);

        Control speaker = buildControl("🔊", "扬声器", 0x2EFFFFFF,
                v -> onSpeakerClicked());
        speakerButton = speaker.button;
        speakerLabel = speaker.label;
        panel.addView(speaker.root);

        if (video) {
            Control camera = buildControl("📷", "摄像头", 0x2EFFFFFF,
                    v -> onCameraClicked());
            cameraButton = camera.button;
            cameraLabel = camera.label;
            panel.addView(camera.root);

            Control switchCam = buildControl("🔄", "切换", 0x2EFFFFFF,
                    v -> onSwitchCameraClicked());
            switchButton = switchCam.button;
            panel.addView(switchCam.root);

            Control share = buildControl("🖥", "共享屏幕", 0x2EFFFFFF,
                    v -> onShareScreenClicked());
            panel.addView(share.root);
        }

        Control hangup = buildControl("📞", "挂断", 0xB3E5534B,
                v -> onHangupClicked());
        hangup.button.setLayoutParams(new LinearLayout.LayoutParams(dp(68), dp(68)));
        applyGlass(hangup.button, 34, 0xB3E5534B, 14);
        hangup.button.setRotation(135f); // classic hang-up handset angle
        panel.addView(hangup.root);
        return panel;
    }

    private void setStatus(String s) {
        if (statusText != null) statusText.setText(s);
        if (statusPillText != null) statusPillText.setText(s);
    }

    private void updateControlStates() {
        if (muteButton != null) {
            muteButton.setText(muted ? "🔇" : "🎤");
            applyGlass(muteButton, 31, muted ? 0x99E5534B : 0x2EFFFFFF, 10);
            muteLabel.setText(muted ? "已静音" : "静音");
            muteLabel.setTextColor(muted ? GOLD_LIGHT : TEXT);
        }
        if (speakerButton != null) {
            speakerButton.setText(speakerOn ? "🔊" : "🔈");
            applyGlass(speakerButton, 31, speakerOn ? 0x99F2C230 : 0x2EFFFFFF, 10);
            speakerLabel.setText(speakerOn ? "扬声器开" : "扬声器");
            speakerLabel.setTextColor(speakerOn ? GOLD_LIGHT : TEXT);
        }
        if (cameraButton != null) {
            boolean cameraUsable = !mediaStarted || localVideoTrack != null;
            cameraButton.setText(cameraOn ? "📷" : "🚫");
            applyGlass(cameraButton, 31, cameraOn ? 0x2EFFFFFF : 0x99E5534B, 10);
            cameraLabel.setText(cameraOn ? "摄像头" : "摄像头关");
            cameraLabel.setTextColor(cameraOn ? TEXT : GOLD_LIGHT);
            cameraButton.setEnabled(cameraUsable);
            cameraButton.setAlpha(cameraUsable ? 1f : 0.4f);
            if (switchButton != null) {
                switchButton.setEnabled(cameraUsable);
                switchButton.setAlpha(cameraUsable ? 1f : 0.4f);
            }
        }
    }
}
