package com.xiongliao.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.PrivateKey;

/**
 * Call signaling transport.
 *
 * Signaling payloads (call-invite / call-answer / call-ice / call-reject /
 * call-hangup / call-busy) travel through exactly the same end-to-end
 * encrypted bundle channel as chat messages: the payload JSON is encrypted
 * to the peer with Crypto.encryptTo (ECDH + AES-256-GCM + ECDSA signature),
 * then delivered over LAN direct TCP when the contact has a known LAN IP,
 * otherwise published to the configured public relays (ntfy-compatible)
 * under the topic derived from the recipient's public key. Relays only ever
 * see ciphertext.
 *
 * All methods do blocking network IO and must be called from a background
 * thread. They never throw.
 */
public final class Signaling {
    private Signaling() {}

    /**
     * Encrypt {@code payload} to {@code peerPub} and deliver it.
     * Returns true if at least one transport accepted the bundle.
     * Blocking; never throws.
     */
    public static boolean sendPayload(Context ctx, String peerPub, JSONObject payload) {
        try {
            if (ctx == null || peerPub == null || peerPub.isEmpty() || payload == null) {
                return false;
            }
            Store store = Store.get(ctx);
            if (store == null || !store.hasIdentity()) return false;
            JSONObject identity = store.identity();
            String myPub = identity.optString("pub", "");
            String myName = identity.optString("name", "雄聊用户");
            String myPrivB64 = identity.optString("priv", "");
            if (myPub.isEmpty() || myPrivB64.isEmpty()) return false;
            PrivateKey myPriv = Crypto.privFromB64(myPrivB64);
            String bundle = Crypto.encryptTo(myPriv, myPub, myName, peerPub, payload);
            return deliverBundle(ctx, bundle, peerPub);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Deliver a pre-made encrypted bundle to {@code recipientPub}.
     *
     * LAN first: if LAN is enabled and the contact has a known LAN IP and
     * the direct TCP send succeeds, we are done — for call signaling this
     * keeps latency low and avoids a duplicate copy arriving later via the
     * relay (which could otherwise look like a second invite). If LAN is
     * unavailable or fails, publish to each configured relay in order until
     * one accepts it.
     *
     * Blocking; never throws.
     */
    public static boolean deliverBundle(Context ctx, String bundle, String recipientPub) {
        try {
            if (ctx == null || bundle == null || recipientPub == null || recipientPub.isEmpty()) {
                return false;
            }
            Store store = Store.get(ctx);
            if (store == null) return false;
            JSONObject settings = store.settings();
            boolean lanEnabled = settings == null || settings.optBoolean("lanEnabled", true);
            boolean relayEnabled = settings == null || settings.optBoolean("relayEnabled", true);

            if (lanEnabled) {
                JSONObject contact = store.findContact(recipientPub);
                if (contact != null) {
                    String ip = contact.optString("lanIp", "").trim();
                    if (!ip.isEmpty() && Net.lanSend(ip, bundle)) {
                        return true;
                    }
                }
            }

            if (relayEnabled && settings != null) {
                JSONArray relays = settings.optJSONArray("relays");
                if (relays != null) {
                    String topic = Net.topicFor(recipientPub);
                    for (int i = 0; i < relays.length(); i++) {
                        String relay = relays.optString(i, "").trim();
                        if (relay.isEmpty()) continue;
                        if (Net.relayPublish(relay, topic, bundle)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
