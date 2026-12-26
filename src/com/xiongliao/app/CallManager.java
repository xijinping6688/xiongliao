package com.xiongliao.app;

import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

/**
 * Process-wide registry for the single active 1-to-1 call.
 *
 * MainActivity (or whoever decrypts incoming bundles) forwards every
 * call-* payload to {@link #dispatch}. Payloads belonging to the active
 * call are routed to the registered {@link CallActivity}; a call-invite
 * that arrives while a different call is active is NOT handled here —
 * dispatch returns false so the caller can reply with call-busy.
 */
public final class CallManager {
    private CallManager() {}

    /** callId of the active call, or null when idle. */
    public static volatile String activeCallId;
    /** Public key (base64) of the peer in the active call, or null. */
    public static volatile String activePeerPub;

    private static volatile CallActivity activeActivity;

    public static boolean isBusy() {
        return activeCallId != null;
    }

    /** Called by CallActivity.onCreate. */
    public static void register(CallActivity activity, String callId, String peerPub) {
        activeActivity = activity;
        activeCallId = callId;
        activePeerPub = peerPub;
    }

    /** Called by CallActivity.onDestroy; only clears if still the active one. */
    public static void unregister(CallActivity activity) {
        if (activeActivity == activity) {
            activeActivity = null;
            activeCallId = null;
            activePeerPub = null;
        }
    }

    /**
     * Route a decrypted call-signaling payload.
     *
     * @return true if the payload belonged to the active call and was handed
     *         to CallActivity. False for call-invite (including when busy —
     *         the caller decides whether to ring or reply call-busy), for
     *         payloads of other/unknown calls, and when no call is active.
     */
    public static boolean dispatch(JSONObject payload, String senderPub, String senderName) {
        if (payload == null) return false;
        String type = payload.optString("type", "");
        switch (type) {
            case "call-answer":
            case "call-ice":
            case "call-reject":
            case "call-hangup":
            case "call-busy":
                break;
            default:
                // call-invite and anything else: not ours to handle. When
                // busy with a different callId the caller sends call-busy.
                return false;
        }
        CallActivity activity = activeActivity;
        String callId = activeCallId;
        if (activity == null || callId == null) return false;
        if (!callId.equals(payload.optString("callId", ""))) return false;
        String peer = activePeerPub;
        if (peer != null && senderPub != null && !senderPub.isEmpty()
                && !peer.equals(senderPub)) {
            return false;
        }
        activity.handleSignaling(payload, senderPub, senderName);
        return true;
    }

    /** Intent for an incoming call (ringing UI). */
    public static Intent incomingIntent(Context ctx, String peerPub, String peerName,
                                        boolean video, String callId, String sdpOffer) {
        Intent intent = new Intent(ctx, CallActivity.class);
        intent.putExtra("peerPub", peerPub);
        intent.putExtra("peerName", peerName);
        intent.putExtra("video", video);
        intent.putExtra("incoming", true);
        intent.putExtra("callId", callId);
        intent.putExtra("sdp", sdpOffer);
        return intent;
    }

    /** Intent for an outgoing call; a fresh callId is generated. */
    public static Intent outgoingIntent(Context ctx, String peerPub, String peerName,
                                        boolean video) {
        Intent intent = new Intent(ctx, CallActivity.class);
        intent.putExtra("peerPub", peerPub);
        intent.putExtra("peerName", peerName);
        intent.putExtra("video", video);
        intent.putExtra("incoming", false);
        intent.putExtra("callId", Store.newId());
        return intent;
    }
}
