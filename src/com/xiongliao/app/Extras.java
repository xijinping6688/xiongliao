package com.xiongliao.app;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;
import android.widget.MediaController;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Extended feature set for 雄聊 v0.1: view-once media, live location,
 * mini-apps, communities, group extras, threads, channel comments, bots,
 * one-time invites, duress PIN, hidden/locked chats, multi-account,
 * proxy settings, QR desktop login, translation/OCR/transcription,
 * stickers/wallpapers/ringtones from bundled assets.
 * Everything is local or rides the existing E2EE relay transport.
 */
public final class Extras {
    private Extras() {}

    // ---------- small helpers ----------

    static JSONArray arr(MainActivity a, String key) {
        JSONArray v = a.store.root.optJSONArray(key);
        if (v == null) {
            v = new JSONArray();
            try { a.store.root.put(key, v); } catch (Exception ignored) {}
        }
        return v;
    }

    static JSONObject obj(MainActivity a, String key) {
        JSONObject v = a.store.root.optJSONObject(key);
        if (v == null) {
            v = new JSONObject();
            try { a.store.root.put(key, v); } catch (Exception ignored) {}
        }
        return v;
    }

    static void dialog(MainActivity a, String title, String msg) {
        new AlertDialog.Builder(a).setTitle(title).setMessage(msg)
                .setPositiveButton("知道了", null).show();
    }

    static void promptText(MainActivity a, String title, String hint, String initial,
                           java.util.function.Consumer<String> ok) {
        EditText input = a.glassInput(hint, false);
        if (initial != null) input.setText(initial);
        LinearLayout box = a.col();
        a.pad(box, 20, 8, 20, 4);
        box.addView(input);
        new AlertDialog.Builder(a).setTitle(title).setView(box)
                .setPositiveButton("确定", (d, w) -> ok.accept(input.getText().toString().trim()))
                .setNegativeButton("取消", null).show();
    }

    static void sendToMember(MainActivity a, String memberPub, JSONObject p) {
        new Thread(() -> {
            try {
                String bundle = Crypto.encryptTo(a.myPriv(), a.myPub(), a.myName(), memberPub, p);
                a.deliverBundle(bundle, memberPub);
            } catch (Exception ignored) {}
        }).start();
    }

    static boolean isOwnerOrAdmin(MainActivity a, JSONObject chat) {
        return a.myPub().equals(chat.optString("ownerPub"))
                || a.jsonArrayContains(chat.optJSONArray("admins"), a.myPub());
    }

    // ---------- settings rows ----------

    static void addSettingsRows(MainActivity a, LinearLayout list) {
        TgFeatures.addSettingsRows(a, list);
        row(a, list, "扫一扫", "扫好友二维码 / 粘贴邀请码或链接加好友", v -> scanEntry(a));
        row(a, list, "搜一搜", "搜聊天、联系人、消息、动态", v -> globalSearch(a));
        row(a, list, "视频号", "好友动态里的视频和图片", v -> videoFeed(a));
        row(a, list, "摇一摇 / 附近的人", "只发现同一 Wi-Fi 的雄聊用户，不上传位置", v -> nearbyPeople(a));
        row(a, list, "文件传输助手", "给自己发文件和文字，手机电脑互传", v -> a.showChat("saved"));
        row(a, list, "我的收藏", "收藏的消息都在收藏夹", v -> a.showChat("saved"));
        row(a, list, "表情包", "自己添加表情、建表情包、收藏，内置大雄贴纸", v -> showStickers(a, null));
        row(a, list, "🧩 小程序", "记事本、计算器、骰子、二维码、单位换算", v -> showMiniApps(a));
        row(a, list, "🏘 社区", "把多个群聊/频道装进一个社区", v -> showCommunities(a));
        row(a, list, "🤖 机器人", "自动回复、提醒、翻译命令", v -> showBots(a));
        row(a, list, "🎟 一次性邀请链接", "用一次就失效的加好友邀请", v -> createOneTimeInvite(a));
        row(a, list, "💻 电脑扫码登录", "扫桌面端二维码，加密同步会话", v -> promptQrLogin(a));
        row(a, list, "👥 多账号切换", "多个身份快速切换", v -> showAccounts(a));
        row(a, list, "🕶 隐藏聊天", a.hiddenUnlocked ? "已显示隐藏聊天，点击重新隐藏" : "输入应用锁 PIN 显示隐藏聊天",
                v -> toggleHidden(a));
        row(a, list, "🚨 应急 PIN（假界面）", "输入应急 PIN 打开空的假资料，真数据隐藏",
                v -> promptDuressPin(a));
        row(a, list, "🌐 代理设置", "HTTP / SOCKS5 代理连中继，可测试", v -> promptProxy(a));
        row(a, list, "壁纸与铃声", "自定义壁纸（相册添加）· 内置壁纸 · 贴纸 · 铃声", v -> showAssets(a));
        row(a, list, "🌍 翻译设置", "离线词典 + 可选在线翻译接口", v -> promptTranslateSettings(a));
        row(a, list, "📖 使用教程", "内置帮助与隐私说明", v -> showHelp(a));
    }

    static void row(MainActivity a, LinearLayout list, String title, String sub,
                    View.OnClickListener click) {
        list.addView(a.settingRow(title, sub, a.tv("›", 20, MainActivity.MUTED, false), click));
        list.addView(a.spacer(8));
    }

    // ---------- chat menu ----------

    static void addChatMenuItems(MainActivity a, JSONObject chat, List<String> items) {
        String type = chat.optString("type");
        items.add(chat.optBoolean("hidden") ? "取消隐藏聊天" : "隐藏聊天");
        items.add(chat.optString("chatPinHash", "").isEmpty() ? "设置单聊锁" : "关闭单聊锁");
        items.add("聊天壁纸");
        if ("group".equals(type) || "channel".equals(type)) {
            items.add("群公告");
            items.add("群文件");
            items.add("群相册");
            items.add("话题列表");
            items.add("语音房");
            items.add("群语音通话");
            items.add("群视频通话");
            if (isOwnerOrAdmin(a, chat)) {
                items.add("慢速模式设置");
                items.add("论坛模式开关");
            }
        }
        if ("channel".equals(type)) {
            items.add("频道评论区");
            if (isOwnerOrAdmin(a, chat)) items.add("匿名管理员发帖开关");
        }
        if ("dm".equals(type)) items.add("实时位置共享");
        TgFeatures.addChatMenuItems(a, chat, items);
    }

    static boolean handleChatMenu(MainActivity a, JSONObject chat, String item) {
        if (TgFeatures.handleChatMenu(a, chat, item)) return true;
        try {
            switch (item) {
                case "隐藏聊天":
                    chat.put("hidden", true); a.store.save(); a.toast("已隐藏，在设置里解锁显示"); a.showMain(); return true;
                case "取消隐藏聊天":
                    chat.put("hidden", false); a.store.save(); a.refresh(); return true;
                case "设置单聊锁": promptChatLock(a, chat); return true;
                case "关闭单聊锁":
                    chat.put("chatPinHash", ""); a.store.save(); a.toast("单聊锁已关闭"); return true;
                case "聊天壁纸": showWallpapers(a, chat); return true;
                case "群公告": showAnnouncement(a, chat); return true;
                case "群文件": showGroupFiles(a, chat); return true;
                case "群相册": showGroupAlbum(a, chat); return true;
                case "话题列表": showTopics(a, chat); return true;
                case "语音房": startGroupCall(a, chat, false, true); return true;
                case "群语音通话": startGroupCall(a, chat, false, false); return true;
                case "群视频通话": startGroupCall(a, chat, true, false); return true;
                case "慢速模式设置": promptSlowMode(a, chat); return true;
                case "论坛模式开关":
                    chat.put("forumMode", !chat.optBoolean("forumMode"));
                    a.store.save();
                    a.toast(chat.optBoolean("forumMode") ? "论坛模式已开：发消息先选话题" : "论坛模式已关");
                    syncChatSetting(a, chat, "forumMode", chat.optBoolean("forumMode") ? "1" : "0");
                    return true;
                case "频道评论区": showChannelComments(a, chat); return true;
                case "匿名管理员发帖开关":
                    chat.put("anonAdmin", !chat.optBoolean("anonAdmin"));
                    a.store.save();
                    a.toast(chat.optBoolean("anonAdmin") ? "匿名发帖已开：频道帖子不显示你的名字" : "匿名发帖已关");
                    return true;
                case "实时位置共享": startLiveLocation(a, chat); return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    static void syncChatSetting(MainActivity a, JSONObject chat, String key, String value) {
        try {
            JSONObject p = new JSONObject();
            p.put("type", "chat-setting");
            p.put("chatId", chat.optString("id"));
            p.put("key", key);
            p.put("value", value);
            JSONArray members = chat.optJSONArray("members");
            if (members != null) {
                for (int i = 0; i < members.length(); i++) {
                    String mp = members.optString(i);
                    if (!mp.isEmpty() && !mp.equals(a.myPub())) sendToMember(a, mp, p);
                }
            }
        } catch (Exception ignored) {}
    }

    // ---------- payload routing ----------

    /** Returns true if handled. */
    static boolean handlePayload(MainActivity a, JSONObject p, String senderPub,
                                 String senderName, JSONObject groupChat) {
        try {
            String type = p.optString("type");
            switch (type) {
                case "chat-setting": {
                    JSONObject chat = a.store.findChat(p.optString("chatId"));
                    if (chat != null && (senderPub.equals(chat.optString("ownerPub"))
                            || a.jsonArrayContains(chat.optJSONArray("admins"), senderPub))) {
                        String key = p.optString("key");
                        if ("announcement".equals(key)) chat.put("announcement", p.optString("value"));
                        else if ("slowModeSec".equals(key)) chat.put("slowModeSec", Integer.parseInt(p.optString("value", "0")));
                        else if ("forumMode".equals(key)) chat.put("forumMode", "1".equals(p.optString("value")));
                        else if (key.startsWith("perm")) chat.put(key, "1".equals(p.optString("value")));
                        a.store.save(); a.refresh();
                    }
                    return true;
                }
                case "story": { return TgFeatures.handleStory(a, p, senderPub, senderName); }
                case "live-location": {
                    JSONObject m = a.store.findMessage(p.optString("targetId"));
                    if (m != null) {
                        m.put("lat", p.optDouble("lat"));
                        m.put("lng", p.optDouble("lng"));
                        m.put("address", String.format(Locale.US, "%.6f, %.6f",
                                p.optDouble("lat"), p.optDouble("lng")));
                        m.put("liveUntil", p.optLong("liveUntil"));
                        a.store.save(); a.refresh();
                    }
                    return true;
                }
                case "channel-comment": {
                    JSONObject chat = a.store.findChat(p.optString("chatId"));
                    if (chat != null) {
                        JSONArray comments = chat.optJSONArray("comments");
                        if (comments == null) { comments = new JSONArray(); chat.put("comments", comments); }
                        JSONObject c = new JSONObject();
                        c.put("id", p.optString("commentId"));
                        c.put("name", senderName);
                        c.put("pub", senderPub);
                        c.put("body", p.optString("body"));
                        c.put("ts", p.optLong("ts", System.currentTimeMillis()));
                        boolean dup = false;
                        for (int i = 0; i < comments.length(); i++) {
                            if (c.optString("id").equals(comments.optJSONObject(i).optString("id"))) dup = true;
                        }
                        if (!dup) comments.put(c);
                        a.store.save(); a.refresh();
                    }
                    return true;
                }
                case "join-request":
                case "join-notify": {
                    return handleJoinPayload(a, p, senderPub, senderName);
                }
                case "invite-accept": {
                    return handleInviteAccept(a, p, senderPub, senderName);
                }
                case "invite-result": {
                    if (p.optBoolean("ok")) {
                        a.ensureContact(senderName, senderPub);
                        a.createDmChat(senderPub, senderName);
                        a.toast("一次性邀请已通过，已添加 " + senderName);
                    } else {
                        a.toast("邀请无效：可能已使用或已过期");
                    }
                    a.refresh();
                    return true;
                }
                case "group-call-join":
                case "group-call-offer":
                case "group-call-answer":
                case "group-call-ice":
                case "group-call-leave": {
                    GroupCallActivity.dispatch(p, senderPub, senderName);
                    return true;
                }
                case "qr-login-session": {
                    a.toast("收到桌面端会话同步请求");
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    // ---------- view-once ----------

    static void openViewOnce(MainActivity a, JSONObject chat, JSONObject m) {
        // Screenshots allowed everywhere by default (user bug reports);
        // view-once still deletes both sides with no trace after viewing.
        a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout box = a.col();
        boolean video = "video".equals(m.optString("kind"));
        Runnable finish = () -> {
            String id = m.optString("id");
            a.deleteMessageNoTrace(m);
            a.sendControl(chat, "delete", id, "");
            a.applyScreenshotSetting();
            a.refresh();
        };
        if (video) {
            new Thread(() -> {
                File f = m.optBoolean("chunkedFile")
                        ? FileTransfer.assemble(a, m.optString("id"), m.optInt("totalChunks"),
                                m.optString("fileName"), m.optString("sha256"))
                        : a.store.mediaToCache(m.optString("mediaId"), m.optString("fileName", "video.mp4"));
                a.ui.post(() -> {
                    if (f == null) { a.toast("视频还没收完整"); a.applyScreenshotSetting(); return; }
                    VideoView vv = new VideoView(a);
                    vv.setVideoPath(f.getAbsolutePath());
                    MediaController mc = new MediaController(a);
                    mc.setAnchorView(vv);
                    vv.setMediaController(mc);
                    box.addView(vv, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, a.dp(320)));
                    new AlertDialog.Builder(a).setTitle("阅后即焚视频（仅一次）").setView(box)
                            .setPositiveButton("看完删除", (d, w) -> { vv.stopPlayback(); finish.run(); })
                            .setOnDismissListener(d -> { vv.stopPlayback(); finish.run(); })
                            .show();
                    vv.setOnPreparedListener(mp -> vv.start());
                });
            }).start();
        } else {
            byte[] bytes = a.store.getMedia(m.optString("mediaId"));
            if (bytes == null) { a.toast("照片还没下载完整"); a.applyScreenshotSetting(); return; }
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            ImageView iv = new ImageView(a);
            iv.setImageBitmap(bmp);
            iv.setAdjustViewBounds(true);
            box.addView(iv);
            new AlertDialog.Builder(a).setTitle("阅后即焚照片（仅一次）").setView(box)
                    .setPositiveButton("看完删除", (d, w) -> finish.run())
                    .setOnDismissListener(d -> finish.run())
                    .show();
        }
    }

    // ---------- live location ----------

    static LocationListener liveListener;

    static void startLiveLocation(MainActivity a, JSONObject chat) {
        if (a.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            new AlertDialog.Builder(a).setTitle("允许定位？")
                    .setMessage("实时位置共享需要定位权限，在你选的时间内把位置加密发给对方。随时可停止。")
                    .setPositiveButton("允许", (d, w) -> a.requestPermissions(
                            new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION}, 53))
                    .setNegativeButton("取消", null).show();
            return;
        }
        String[] opts = {"15 分钟", "1 小时", "8 小时"};
        long[] durs = {15 * 60_000L, 3600_000L, 8 * 3600_000L};
        new AlertDialog.Builder(a).setTitle("实时位置共享多久？")
                .setItems(opts, (d, which) -> {
                    long until = System.currentTimeMillis() + durs[which];
                    JSONObject m = a.newMessage(chat, "location", "", true);
                    try {
                        m.put("liveUntil", until);
                        m.put("address", "实时位置共享中…");
                    } catch (Exception ignored) {}
                    a.addMessage(chat, m);
                    a.dispatch(chat, m);
                    a.refresh();
                    LocationManager lm = (LocationManager) a.getSystemService(android.content.Context.LOCATION_SERVICE);
                    if (lm == null) return;
                    if (liveListener != null) {
                        try { lm.removeUpdates(liveListener); } catch (Exception ignored) {}
                    }
                    liveListener = new LocationListener() {
                        @Override public void onLocationChanged(Location loc) {
                            if (System.currentTimeMillis() > until) {
                                try { lm.removeUpdates(this); } catch (Exception ignored) {}
                                return;
                            }
                            try {
                                m.put("lat", loc.getLatitude());
                                m.put("lng", loc.getLongitude());
                                m.put("address", String.format(Locale.US, "%.6f, %.6f",
                                        loc.getLatitude(), loc.getLongitude()));
                            } catch (Exception ignored) {}
                            a.store.save();
                            try {
                                JSONObject p = new JSONObject();
                                p.put("type", "live-location");
                                p.put("targetId", m.optString("id"));
                                p.put("lat", loc.getLatitude());
                                p.put("lng", loc.getLongitude());
                                p.put("liveUntil", until);
                                if ("dm".equals(chat.optString("type"))) {
                                    sendToMember(a, chat.optString("peerPub"), p);
                                } else {
                                    JSONArray members = chat.optJSONArray("members");
                                    if (members != null) {
                                        for (int i = 0; i < members.length(); i++) {
                                            String mp = members.optString(i);
                                            if (!mp.isEmpty() && !mp.equals(a.myPub())) sendToMember(a, mp, p);
                                        }
                                    }
                                }
                            } catch (Exception ignored) {}
                            a.refresh();
                        }
                        @Override public void onStatusChanged(String p, int s, Bundle e) {}
                        @Override public void onProviderEnabled(String p) {}
                        @Override public void onProviderDisabled(String p) {}
                    };
                    try {
                        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 15000, 10, liveListener);
                        lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 15000, 10, liveListener);
                        Location last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                        if (last == null) last = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                        if (last != null) liveListener.onLocationChanged(last);
                    } catch (Exception e) {
                        a.toast("定位失败：" + e.getMessage());
                    }
                    a.toast("实时位置共享已开始");
                }).show();
    }

    // ---------- mini-apps (local only, no remote code) ----------

    static void showMiniApps(MainActivity a) {
        String[] items = {"📝 记事本", "🧮 计算器", "🎲 骰子 / 抛硬币", "🔳 二维码生成器", "📐 单位换算"};
        new AlertDialog.Builder(a).setTitle("小程序（本地运行）")
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0: miniNotes(a); break;
                        case 1: miniCalc(a); break;
                        case 2: miniDice(a); break;
                        case 3: miniQr(a); break;
                        case 4: miniConvert(a); break;
                    }
                }).show();
    }

    static void miniNotes(MainActivity a) {
        JSONArray notes = arr(a, "miniNotes");
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        EditText input = a.glassInput("写一条记事…", false);
        box.addView(input);
        TextView listTv = a.tv("", 14, MainActivity.TEXT, false);
        Runnable render = () -> {
            StringBuilder sb = new StringBuilder();
            for (int i = notes.length() - 1; i >= 0; i--) {
                JSONObject n = notes.optJSONObject(i);
                if (n != null) sb.append("· ").append(n.optString("body")).append("\n");
            }
            listTv.setText(sb.length() == 0 ? "还没有记事" : sb.toString());
        };
        render.run();
        Button add = a.goldBtn("添加");
        add.setOnClickListener(v -> {
            String t = input.getText().toString().trim();
            if (t.isEmpty()) return;
            try {
                JSONObject n = new JSONObject();
                n.put("body", t); n.put("ts", System.currentTimeMillis());
                notes.put(n);
            } catch (Exception ignored) {}
            a.store.save(); input.setText(""); render.run();
        });
        box.addView(a.spacer(8)); box.addView(add); box.addView(a.spacer(8));
        ScrollView scroll = new ScrollView(a); scroll.addView(listTv);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, a.dp(260)));
        new AlertDialog.Builder(a).setTitle("记事本").setView(box)
                .setPositiveButton("关闭", null)
                .setNeutralButton("清空", (d, w) -> {
                    try { a.store.root.put("miniNotes", new JSONArray()); } catch (Exception ignored) {}
                    a.store.save();
                }).show();
    }

    static void miniCalc(MainActivity a) {
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        EditText input = a.glassInput("例如 (12+8)*3/4", false);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        box.addView(input);
        TextView out = a.tv("= ?", 20, MainActivity.GOLD_LIGHT, true);
        box.addView(a.spacer(8)); box.addView(out);
        Button calc = a.goldBtn("计算");
        calc.setOnClickListener(v -> {
            try {
                double r = evalExpr(input.getText().toString());
                out.setText("= " + (r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(r)));
            } catch (Exception e) { out.setText("表达式不对"); }
        });
        box.addView(a.spacer(8)); box.addView(calc);
        new AlertDialog.Builder(a).setTitle("计算器").setView(box)
                .setPositiveButton("关闭", null).show();
    }

    static double evalExpr(String s) {
        s = s.replace(" ", "").replace("×", "*").replace("÷", "/");
        int[] pos = {0};
        double v = parseAddSub(s, pos);
        if (pos[0] != s.length()) throw new IllegalArgumentException();
        return v;
    }
    static double parseAddSub(String s, int[] pos) {
        double v = parseMulDiv(s, pos);
        while (pos[0] < s.length() && (s.charAt(pos[0]) == '+' || s.charAt(pos[0]) == '-')) {
            char op = s.charAt(pos[0]++);
            double r = parseMulDiv(s, pos);
            v = op == '+' ? v + r : v - r;
        }
        return v;
    }
    static double parseMulDiv(String s, int[] pos) {
        double v = parseAtom(s, pos);
        while (pos[0] < s.length() && (s.charAt(pos[0]) == '*' || s.charAt(pos[0]) == '/')) {
            char op = s.charAt(pos[0]++);
            double r = parseAtom(s, pos);
            v = op == '*' ? v * r : v / r;
        }
        return v;
    }
    static double parseAtom(String s, int[] pos) {
        if (pos[0] < s.length() && s.charAt(pos[0]) == '(') {
            pos[0]++;
            double v = parseAddSub(s, pos);
            if (pos[0] >= s.length() || s.charAt(pos[0]) != ')') throw new IllegalArgumentException();
            pos[0]++;
            return v;
        }
        if (pos[0] < s.length() && s.charAt(pos[0]) == '-') { pos[0]++; return -parseAtom(s, pos); }
        int start = pos[0];
        while (pos[0] < s.length() && (Character.isDigit(s.charAt(pos[0])) || s.charAt(pos[0]) == '.')) pos[0]++;
        if (start == pos[0]) throw new IllegalArgumentException();
        return Double.parseDouble(s.substring(start, pos[0]));
    }

    static void miniDice(MainActivity a) {
        Random rnd = new Random();
        TextView out = a.tv("🎲 ?", 34, MainActivity.TEXT, true);
        out.setGravity(Gravity.CENTER);
        LinearLayout box = a.col(); a.pad(box, 16, 12, 16, 12);
        box.addView(out);
        LinearLayout row = a.row();
        Button dice = a.goldBtn("掷骰子");
        dice.setOnClickListener(v -> out.setText("🎲 " + (1 + rnd.nextInt(6))));
        Button coin = a.ghostBtn("抛硬币");
        coin.setOnClickListener(v -> out.setText(rnd.nextBoolean() ? "🪙 正面" : "🪙 反面"));
        row.addView(dice); row.addView(a.spacer(8)); row.addView(coin);
        box.addView(a.spacer(12)); box.addView(row);
        new AlertDialog.Builder(a).setTitle("骰子 / 硬币").setView(box)
                .setPositiveButton("关闭", null).show();
    }

    static void miniQr(MainActivity a) {
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        EditText input = a.glassInput("输入文字或链接", false);
        box.addView(input);
        ImageView iv = new ImageView(a);
        iv.setLayoutParams(new LinearLayout.LayoutParams(a.dp(240), a.dp(240)));
        box.addView(a.spacer(8)); box.addView(iv);
        Button gen = a.goldBtn("生成二维码");
        gen.setOnClickListener(v -> {
            Bitmap bmp = a.qrBitmap(input.getText().toString().trim(), 480);
            if (bmp != null) iv.setImageBitmap(bmp); else a.toast("生成失败");
        });
        box.addView(a.spacer(8)); box.addView(gen);
        new AlertDialog.Builder(a).setTitle("二维码生成器").setView(box)
                .setPositiveButton("关闭", null).show();
    }

    static void miniConvert(MainActivity a) {
        String[][] units = {
                {"公里 → 英里", "0.621371"}, {"英里 → 公里", "1.60934"},
                {"公斤 → 磅", "2.20462"}, {"磅 → 公斤", "0.453592"},
                {"米 → 英尺", "3.28084"}, {"升 → 加仑", "0.264172"},
                {"平方米 → 平方英尺", "10.7639"}, {"人民币 → 美元(约)", "0.138"},
        };
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        EditText input = a.glassInput("输入数值", false);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        box.addView(input);
        TextView out = a.tv("", 15, MainActivity.TEXT, false);
        box.addView(a.spacer(8)); box.addView(out);
        Button go = a.goldBtn("换算");
        go.setOnClickListener(v -> {
            try {
                double x = Double.parseDouble(input.getText().toString().trim());
                StringBuilder sb = new StringBuilder();
                for (String[] u : units) {
                    sb.append(u[0]).append("：")
                      .append(String.format(Locale.US, "%.4f", x * Double.parseDouble(u[1])))
                      .append("\n");
                }
                sb.append("摄氏 → 华氏：").append(String.format(Locale.US, "%.1f", x * 9 / 5 + 32));
                out.setText(sb.toString());
            } catch (Exception e) { out.setText("请输入数字"); }
        });
        box.addView(a.spacer(8)); box.addView(go);
        new AlertDialog.Builder(a).setTitle("单位换算").setView(box)
                .setPositiveButton("关闭", null).show();
    }

    // ---------- communities ----------

    static void showCommunities(MainActivity a) {
        JSONArray communities = arr(a, "communities");
        List<String> items = new ArrayList<>();
        for (int i = 0; i < communities.length(); i++) {
            JSONObject c = communities.optJSONObject(i);
            if (c != null) items.add("🏘 " + c.optString("name")
                    + "（" + (c.optJSONArray("chatIds") == null ? 0 : c.optJSONArray("chatIds").length()) + " 个群/频道）");
        }
        items.add("＋ 新建社区");
        new AlertDialog.Builder(a).setTitle("社区")
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w == items.size() - 1) {
                        promptText(a, "新建社区", "社区名称", "", name -> {
                            if (name.isEmpty()) return;
                            try {
                                JSONObject c = new JSONObject();
                                c.put("id", Store.newId());
                                c.put("name", name);
                                c.put("chatIds", new JSONArray());
                                communities.put(c);
                            } catch (Exception ignored) {}
                            a.store.save();
                            showCommunities(a);
                        });
                    } else {
                        showCommunity(a, communities.optJSONObject(w));
                    }
                }).show();
    }

    static void showCommunity(MainActivity a, JSONObject community) {
        if (community == null) return;
        JSONArray chatIds = community.optJSONArray("chatIds");
        if (chatIds == null) chatIds = new JSONArray();
        List<String> items = new ArrayList<>();
        List<JSONObject> chats = new ArrayList<>();
        for (int i = 0; i < chatIds.length(); i++) {
            JSONObject chat = a.store.findChat(chatIds.optString(i));
            if (chat != null) {
                chats.add(chat);
                items.add(("channel".equals(chat.optString("type")) ? "📣 " : "👥 ")
                        + chat.optString("title"));
            }
        }
        items.add("＋ 把群聊/频道加入社区");
        items.add("🗑 删除社区");
        final JSONArray fChatIds = chatIds;
        new AlertDialog.Builder(a).setTitle("🏘 " + community.optString("name"))
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w < chats.size()) {
                        a.showChat(chats.get(w).optString("id"));
                    } else if (w == items.size() - 2) {
                        List<JSONObject> candidates = new ArrayList<>();
                        JSONArray all = a.store.chats();
                        for (int i = 0; i < all.length(); i++) {
                            JSONObject c = all.optJSONObject(i);
                            if (c != null && ("group".equals(c.optString("type"))
                                    || "channel".equals(c.optString("type")))) candidates.add(c);
                        }
                        if (candidates.isEmpty()) { a.toast("还没有群聊或频道"); return; }
                        String[] titles = new String[candidates.size()];
                        for (int i = 0; i < candidates.size(); i++) titles[i] = candidates.get(i).optString("title");
                        new AlertDialog.Builder(a).setTitle("选择群聊/频道")
                                .setItems(titles, (dd, ww) -> {
                                    String id = candidates.get(ww).optString("id");
                                    boolean exists = false;
                                    for (int i = 0; i < fChatIds.length(); i++) {
                                        if (id.equals(fChatIds.optString(i))) exists = true;
                                    }
                                    if (!exists) fChatIds.put(id);
                                    try { community.put("chatIds", fChatIds); } catch (Exception ignored) {}
                                    a.store.save();
                                    showCommunity(a, community);
                                }).show();
                    } else {
                        JSONArray communities = arr(a, "communities");
                        for (int i = communities.length() - 1; i >= 0; i--) {
                            JSONObject c = communities.optJSONObject(i);
                            if (c != null && community.optString("id").equals(c.optString("id"))) {
                                communities.remove(i);
                            }
                        }
                        a.store.save();
                        a.toast("社区已删除（群聊本身还在）");
                    }
                }).show();
    }

    // ---------- group extras ----------

    static void addAnnouncementBar(MainActivity a, JSONObject chat, LinearLayout root) {
        String ann = chat.optString("announcement", "");
        JSONArray pins = chat.optJSONArray("pinnedMsgIds");
        if (!ann.isEmpty()) {
            TextView bar = a.tv("📢 群公告：" + ann, 13, MainActivity.GOLD_LIGHT, false);
            bar.setBackgroundColor(MainActivity.CARD);
            a.pad(bar, 16, 8, 16, 8);
            bar.setOnClickListener(v -> showAnnouncement(a, chat));
            root.addView(bar);
        }
        if (pins != null && pins.length() > 0) {
            StringBuilder sb = new StringBuilder("📌 置顶消息 " + pins.length() + " 条");
            for (int i = 0; i < Math.min(3, pins.length()); i++) {
                JSONObject pm = a.store.findMessage(pins.optString(i));
                if (pm != null) sb.append("\n· ").append(a.lastMessageTextPreview(pm));
            }
            TextView bar = a.tv(sb.toString(), 12.5f, MainActivity.MUTED, false);
            bar.setBackgroundColor(MainActivity.BG2);
            a.pad(bar, 16, 7, 16, 7);
            root.addView(bar);
        }
    }

    static void showAnnouncement(MainActivity a, JSONObject chat) {
        String ann = chat.optString("announcement", "");
        if (isOwnerOrAdmin(a, chat)) {
            promptText(a, "群公告", "输入公告内容（留空清除）", ann, text -> {
                try { chat.put("announcement", text); } catch (Exception ignored) {}
                a.store.save();
                syncChatSetting(a, chat, "announcement", text);
                a.refresh();
            });
        } else {
            dialog(a, "群公告", ann.isEmpty() ? "暂无公告" : ann);
        }
    }

    static List<JSONObject> chatMessagesOf(MainActivity a, String chatId) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray msgs = a.store.messages();
        for (int i = 0; i < msgs.length(); i++) {
            JSONObject m = msgs.optJSONObject(i);
            if (m != null && chatId.equals(m.optString("chatId")) && !m.optBoolean("deleted")) out.add(m);
        }
        return out;
    }

    static void showGroupFiles(MainActivity a, JSONObject chat) {
        List<JSONObject> files = new ArrayList<>();
        for (JSONObject m : chatMessagesOf(a, chat.optString("id"))) {
            if ("file".equals(m.optString("kind")) || "video".equals(m.optString("kind"))) files.add(m);
        }
        if (files.isEmpty()) { dialog(a, "群文件", "这个群还没有文件。"); return; }
        String[] items = new String[files.size()];
        for (int i = 0; i < files.size(); i++) {
            JSONObject m = files.get(i);
            items[i] = ("video".equals(m.optString("kind")) ? "🎬 " : "📄 ")
                    + m.optString("fileName") + " · " + a.fmtSize(m.optLong("fileSize"));
        }
        new AlertDialog.Builder(a).setTitle("群文件（" + files.size() + "）")
                .setItems(items, (d, w) -> a.openMedia(files.get(w))).show();
    }

    static void showGroupAlbum(MainActivity a, JSONObject chat) {
        List<JSONObject> media = new ArrayList<>();
        for (JSONObject m : chatMessagesOf(a, chat.optString("id"))) {
            if ("image".equals(m.optString("kind")) || "video".equals(m.optString("kind"))) media.add(m);
        }
        if (media.isEmpty()) { dialog(a, "群相册", "这个群还没有照片或视频。"); return; }
        ScrollView scroll = new ScrollView(a);
        GridLayout grid = new GridLayout(a);
        grid.setColumnCount(3);
        int cell = (a.getResources().getDisplayMetrics().widthPixels - a.dp(48)) / 3;
        for (JSONObject m : media) {
            FrameLayout frame = new FrameLayout(a);
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(a.rounded(MainActivity.CARD, 10));
            byte[] bytes = a.store.getMedia("video".equals(m.optString("kind"))
                    ? m.optString("thumbMediaId") : m.optString("mediaId"));
            if (bytes != null) {
                Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (bmp != null) iv.setImageBitmap(bmp);
            }
            frame.addView(iv, new FrameLayout.LayoutParams(cell, cell));
            if ("video".equals(m.optString("kind"))) {
                TextView tag = a.tv("▶", 16, MainActivity.TEXT, true);
                FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.gravity = Gravity.CENTER;
                frame.addView(tag, tlp);
            }
            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = cell; glp.height = cell;
            glp.setMargins(a.dp(2), a.dp(2), a.dp(2), a.dp(2));
            frame.setLayoutParams(glp);
            frame.setOnClickListener(v -> {
                if ("video".equals(m.optString("kind"))) a.playVideo(m); else a.openMedia(m);
            });
            grid.addView(frame);
        }
        scroll.addView(grid);
        new AlertDialog.Builder(a).setTitle("群相册（" + media.size() + "）")
                .setView(scroll).setPositiveButton("关闭", null).show();
    }

    // ---------- topics / threads / forum ----------

    static void showTopics(MainActivity a, JSONObject chat) {
        Map<String, Integer> counts = new HashMap<>();
        for (JSONObject m : chatMessagesOf(a, chat.optString("id"))) {
            String t = m.optString("topic", "");
            if (!t.isEmpty()) counts.put(t, counts.getOrDefault(t, 0) + 1);
        }
        List<String> items = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            items.add("# " + e.getKey() + "（" + e.getValue() + " 条）");
        }
        items.add("＋ 在新话题发消息");
        new AlertDialog.Builder(a).setTitle("话题")
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w == items.size() - 1) {
                        promptText(a, "新话题", "话题名称", "", topic -> {
                            if (topic.isEmpty()) return;
                            promptText(a, "# " + topic, "消息内容", "", body -> {
                                if (body.isEmpty()) return;
                                JSONObject m = a.newMessage(chat, "text", body, true);
                                try { m.put("topic", topic); } catch (Exception ignored) {}
                                a.addMessage(chat, m);
                                a.dispatch(chat, m);
                                a.refresh();
                            });
                        });
                    } else {
                        String topic = items.get(w).substring(2, items.get(w).lastIndexOf("（"));
                        showTopicMessages(a, chat, topic);
                    }
                }).show();
    }

    static void showTopicMessages(MainActivity a, JSONObject chat, String topic) {
        StringBuilder sb = new StringBuilder();
        for (JSONObject m : chatMessagesOf(a, chat.optString("id"))) {
            if (topic.equals(m.optString("topic"))) {
                sb.append(m.optString("senderName")).append("：")
                  .append(a.lastMessageTextPreview(m)).append("\n");
            }
        }
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        TextView tv = a.tv(sb.length() == 0 ? "暂无消息" : sb.toString(), 14, MainActivity.TEXT, false);
        ScrollView scroll = new ScrollView(a); scroll.addView(tv);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, a.dp(300)));
        EditText input = a.glassInput("在这个话题发言…", false);
        box.addView(a.spacer(8)); box.addView(input);
        new AlertDialog.Builder(a).setTitle("# " + topic).setView(box)
                .setPositiveButton("发送", (d, w) -> {
                    String body = input.getText().toString().trim();
                    if (body.isEmpty()) return;
                    JSONObject m = a.newMessage(chat, "text", body, true);
                    try { m.put("topic", topic); } catch (Exception ignored) {}
                    a.addMessage(chat, m);
                    a.dispatch(chat, m);
                    a.refresh();
                })
                .setNegativeButton("关闭", null).show();
    }

    static void showThread(MainActivity a, JSONObject chat, JSONObject root) {
        String threadId = root.optString("threadId", root.optString("id"));
        StringBuilder sb = new StringBuilder();
        sb.append(root.optString("senderName")).append("：")
          .append(a.lastMessageTextPreview(root)).append("\n");
        for (JSONObject m : chatMessagesOf(a, chat.optString("id"))) {
            if (threadId.equals(m.optString("threadId"))
                    && !m.optString("id").equals(root.optString("id"))) {
                sb.append("↳ ").append(m.optString("senderName")).append("：")
                  .append(a.lastMessageTextPreview(m)).append("\n");
            }
        }
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        TextView tv = a.tv(sb.toString(), 14, MainActivity.TEXT, false);
        ScrollView scroll = new ScrollView(a); scroll.addView(tv);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, a.dp(280)));
        EditText input = a.glassInput("回复这个话题串…", false);
        box.addView(a.spacer(8)); box.addView(input);
        new AlertDialog.Builder(a).setTitle("话题回复串").setView(box)
                .setPositiveButton("回复", (d, w) -> {
                    String body = input.getText().toString().trim();
                    if (body.isEmpty()) return;
                    JSONObject m = a.newMessage(chat, "text", body, true);
                    try {
                        m.put("threadId", threadId);
                        m.put("replyTo", root.optString("id"));
                        if (!root.optString("topic").isEmpty()) m.put("topic", root.optString("topic"));
                    } catch (Exception ignored) {}
                    a.addMessage(chat, m);
                    a.dispatch(chat, m);
                    a.refresh();
                })
                .setNegativeButton("关闭", null).show();
    }

    // ---------- channel comments ----------

    static void showChannelComments(MainActivity a, JSONObject chat) {
        JSONArray comments = chat.optJSONArray("comments");
        if (comments == null) comments = new JSONArray();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < comments.length(); i++) {
            JSONObject c = comments.optJSONObject(i);
            if (c != null) sb.append(c.optString("name")).append("：")
                    .append(c.optString("body")).append("\n");
        }
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        TextView tv = a.tv(sb.length() == 0 ? "还没有评论，来写第一条。" : sb.toString(),
                14, MainActivity.TEXT, false);
        ScrollView scroll = new ScrollView(a); scroll.addView(tv);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, a.dp(280)));
        EditText input = a.glassInput("写评论…", false);
        box.addView(a.spacer(8)); box.addView(input);
        new AlertDialog.Builder(a).setTitle("频道评论区").setView(box)
                .setPositiveButton("发表", (d, w) -> {
                    String body = input.getText().toString().trim();
                    if (body.isEmpty()) return;
                    try {
                        JSONObject c = new JSONObject();
                        c.put("id", Store.newId());
                        c.put("name", a.myName());
                        c.put("pub", a.myPub());
                        c.put("body", body);
                        c.put("ts", System.currentTimeMillis());
                        JSONArray cs = chat.optJSONArray("comments");
                        if (cs == null) { cs = new JSONArray(); chat.put("comments", cs); }
                        cs.put(c);
                        a.store.save();
                        JSONObject p = new JSONObject();
                        p.put("type", "channel-comment");
                        p.put("chatId", chat.optString("id"));
                        p.put("commentId", c.optString("id"));
                        p.put("body", body);
                        p.put("ts", c.optLong("ts"));
                        JSONArray members = chat.optJSONArray("members");
                        if (members != null) {
                            for (int i = 0; i < members.length(); i++) {
                                String mp = members.optString(i);
                                if (!mp.isEmpty() && !mp.equals(a.myPub())) sendToMember(a, mp, p);
                            }
                        }
                        String owner = chat.optString("ownerPub");
                        if (!owner.isEmpty() && !owner.equals(a.myPub())) sendToMember(a, owner, p);
                    } catch (Exception ignored) {}
                    a.toast("评论已发表");
                })
                .setNegativeButton("关闭", null).show();
    }

    // ---------- slow mode / outgoing decoration ----------

    static boolean checkSlowMode(MainActivity a, JSONObject chat) {
        int slow = chat.optInt("slowModeSec", 0);
        if (slow <= 0 || isOwnerOrAdmin(a, chat)) return true;
        long last = chat.optLong("myLastSendTs", 0);
        long wait = last + slow * 1000L - System.currentTimeMillis();
        if (wait > 0) {
            a.toast("慢速模式：还要等 " + (wait / 1000 + 1) + " 秒才能再发");
            return false;
        }
        try { chat.put("myLastSendTs", System.currentTimeMillis()); } catch (Exception ignored) {}
        a.store.save();
        return true;
    }

    static void promptSlowMode(MainActivity a, JSONObject chat) {
        String[] opts = {"关闭", "10 秒", "30 秒", "1 分钟", "5 分钟"};
        int[] secs = {0, 10, 30, 60, 300};
        new AlertDialog.Builder(a).setTitle("慢速模式（每人间隔）")
                .setItems(opts, (d, w) -> {
                    try { chat.put("slowModeSec", secs[w]); } catch (Exception ignored) {}
                    a.store.save();
                    syncChatSetting(a, chat, "slowModeSec", String.valueOf(secs[w]));
                    a.toast(secs[w] == 0 ? "慢速模式已关闭" : "慢速模式：" + opts[w]);
                }).show();
    }

    static void decorateOutgoing(MainActivity a, JSONObject chat, JSONObject m) {
        try {
            if ("channel".equals(chat.optString("type")) && chat.optBoolean("anonAdmin")) {
                m.put("anon", true);
                m.put("senderName", "频道");
            }
        } catch (Exception ignored) {}
    }

    // ---------- bots ----------

    static void showBots(MainActivity a) {
        String[] items = {"自动回复规则", "提醒机器人（/remind）", "翻译机器人（/tr）", "机器人命令说明"};
        new AlertDialog.Builder(a).setTitle("机器人（本地运行）")
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0: showAutoReplyRules(a); break;
                        case 1: dialog(a, "提醒机器人",
                                "在「雄聊小助手」聊天里发：\n/remind 30 喝水\n表示 30 分钟后提醒你。\n/remind list 查看提醒。"); break;
                        case 2: dialog(a, "翻译机器人",
                                "在「雄聊小助手」聊天里发：\n/tr hello\n/tr 你好\n离线词典翻译，设置里可加在线翻译接口。"); break;
                        case 3: dialog(a, "机器人命令 API",
                                "本地机器人框架：命令在小助手聊天里以 / 开头。\n"
                                + "/help 帮助\n/tr <文字> 翻译\n/remind <分钟> <内容> 提醒\n"
                                + "/remind list 提醒列表\n/dice 骰子\n/coin 硬币\n"
                                + "自动回复规则：私聊收到包含关键词的消息时自动回复（可在机器人设置里增删）。\n"
                                + "所有机器人都在本机运行，不联网、不上传消息。"); break;
                    }
                }).show();
    }

    static void showAutoReplyRules(MainActivity a) {
        JSONArray rules = arr(a, "autoReplyRules");
        List<String> items = new ArrayList<>();
        for (int i = 0; i < rules.length(); i++) {
            JSONObject r = rules.optJSONObject(i);
            if (r != null) items.add("「" + r.optString("keyword") + "」→ " + r.optString("reply"));
        }
        items.add("＋ 添加规则");
        items.add(rules.length() > 0 ? "🗑 删除全部规则" : "（暂无规则）");
        new AlertDialog.Builder(a).setTitle("自动回复规则")
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w == items.size() - 2) {
                        promptText(a, "关键词", "对方消息包含这个词时触发", "", kw -> {
                            if (kw.isEmpty()) return;
                            promptText(a, "自动回复内容", "回复什么", "", reply -> {
                                if (reply.isEmpty()) return;
                                try {
                                    JSONObject r = new JSONObject();
                                    r.put("keyword", kw); r.put("reply", reply);
                                    rules.put(r);
                                } catch (Exception ignored) {}
                                a.store.save();
                                a.toast("规则已添加");
                            });
                        });
                    } else if (w == items.size() - 1 && rules.length() > 0) {
                        try { a.store.root.put("autoReplyRules", new JSONArray()); } catch (Exception ignored) {}
                        a.store.save();
                        a.toast("已删除全部规则");
                    }
                }).show();
    }

    static void maybeAutoReply(MainActivity a, JSONObject chat, JSONObject m) {
        try {
            if (!"dm".equals(chat.optString("type")) || m.optBoolean("mine")) return;
            if (!"text".equals(m.optString("kind"))) return;
            JSONArray rules = a.store.root.optJSONArray("autoReplyRules");
            if (rules == null) return;
            String body = m.optString("body");
            for (int i = 0; i < rules.length(); i++) {
                JSONObject r = rules.optJSONObject(i);
                if (r != null && body.contains(r.optString("keyword"))) {
                    a.ui.postDelayed(() -> {
                        a.sendText(chat, r.optString("reply"), null);
                        a.refresh();
                    }, 800);
                    return;
                }
            }
        } catch (Exception ignored) {}
    }

    static boolean botCommand(MainActivity a, String text) {
        String cmd = text.trim();
        JSONObject botChat = a.store.findChat("bot");
        if (botChat == null) return false;
        try {
            if (cmd.startsWith("/tr ")) {
                String q = cmd.substring(4).trim();
                String result = translateText(a, q);
                replyBot(a, botChat, "🌍 " + q + "\n→ " + result);
                return true;
            }
            if (cmd.startsWith("/remind")) {
                String rest = cmd.substring("/remind".length()).trim();
                if (rest.equals("list") || rest.isEmpty()) {
                    JSONArray rems = arr(a, "reminders");
                    StringBuilder sb = new StringBuilder("⏰ 提醒列表：\n");
                    if (rems.length() == 0) sb.append("（无）");
                    for (int i = 0; i < rems.length(); i++) {
                        JSONObject r = rems.optJSONObject(i);
                        if (r != null) sb.append("· ").append(r.optString("body"))
                                .append("（").append(new java.text.SimpleDateFormat("MM-dd HH:mm",
                                        Locale.CHINA).format(new java.util.Date(r.optLong("at"))))
                                .append("）\n");
                    }
                    replyBot(a, botChat, sb.toString());
                    return true;
                }
                String[] parts = rest.split("\\s+", 2);
                int minutes = Integer.parseInt(parts[0]);
                String body = parts.length > 1 ? parts[1] : "提醒";
                JSONObject r = new JSONObject();
                r.put("id", Store.newId());
                r.put("body", body);
                r.put("at", System.currentTimeMillis() + minutes * 60_000L);
                arr(a, "reminders").put(r);
                a.store.save();
                replyBot(a, botChat, "⏰ 好，" + minutes + " 分钟后提醒你：" + body);
                return true;
            }
            if (cmd.equals("/dice")) {
                replyBot(a, botChat, "🎲 " + (1 + new Random().nextInt(6)));
                return true;
            }
            if (cmd.equals("/coin")) {
                replyBot(a, botChat, new Random().nextBoolean() ? "🪙 正面" : "🪙 反面");
                return true;
            }
        } catch (Exception e) {
            replyBot(a, botChat, "命令格式不对，发 /help 看说明。");
            return true;
        }
        return false;
    }

    static void replyBot(MainActivity a, JSONObject botChat, String text) {
        a.ui.postDelayed(() -> {
            JSONObject m = a.newMessage(botChat, "text", text, false);
            try { m.put("senderName", "雄聊小助手"); m.put("read", true); } catch (Exception ignored) {}
            a.addMessage(botChat, m);
            if ("bot".equals(a.currentChatId)) a.showChat("bot");
        }, 300);
    }

    /** Fire due reminders; called from the expiry timer. */
    static void checkReminders(MainActivity a) {
        try {
            JSONArray rems = a.store.root.optJSONArray("reminders");
            if (rems == null) return;
            long now = System.currentTimeMillis();
            boolean changed = false;
            for (int i = rems.length() - 1; i >= 0; i--) {
                JSONObject r = rems.optJSONObject(i);
                if (r != null && r.optLong("at") <= now) {
                    a.postNotification("⏰ 雄聊提醒", r.optString("body"), r.optString("id"));
                    rems.remove(i);
                    changed = true;
                }
            }
            if (changed) a.store.save();
        } catch (Exception ignored) {}
    }

    // ---------- one-time invites ----------

    static void createOneTimeInvite(MainActivity a) {
        String token = Store.newId().replace("-", "").substring(0, 16);
        long expires = System.currentTimeMillis() + 24 * 3600_000L;
        try {
            JSONObject inv = new JSONObject();
            inv.put("tokenHash", Crypto.sha256Hex(token));
            inv.put("expiresAt", expires);
            inv.put("used", false);
            arr(a, "oneTimeInvites").put(inv);
            a.store.save();
        } catch (Exception ignored) {}
        String code = "XLONE1." + Crypto.b64url((a.myPub() + "|" + a.myName() + "|" + token)
                .getBytes(StandardCharsets.UTF_8));
        String link = "https://xl.xingqiba888.top/invite/" + code;
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        box.addView(a.tv("一次性邀请链接（24 小时内有效，用一次就失效）：\n\n" + link
                + "\n\n没有雄聊的人装好后粘贴这串码也能加你：\n" + code, 13.5f, MainActivity.TEXT, false));
        Bitmap qr = a.qrBitmap(link, 480);
        if (qr != null) {
            ImageView iv = new ImageView(a);
            iv.setImageBitmap(qr);
            iv.setLayoutParams(new LinearLayout.LayoutParams(a.dp(220), a.dp(220)));
            box.addView(a.spacer(8)); box.addView(iv);
        }
        new AlertDialog.Builder(a).setTitle("一次性邀请").setView(box)
                .setPositiveButton("复制链接", (d, w) -> a.copyText("一次性邀请链接", link))
                .setNeutralButton("分享", (d, w) -> shareText(a, link + "\n邀请码：" + code))
                .setNegativeButton("关闭", null).show();
    }

    static void shareText(MainActivity a, String text) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, text);
            a.startActivity(Intent.createChooser(i, "分享"));
        } catch (Exception ignored) {}
    }

    /** Acceptor side: redeem a one-time invite code. */
    static boolean redeemOneTimeInvite(MainActivity a, String code) {
        try {
            String raw = new String(Crypto.unb64url(code.substring("XLONE1.".length())),
                    StandardCharsets.UTF_8);
            String[] parts = raw.split("\\|", 3);
            if (parts.length != 3) return false;
            String inviterPub = parts[0], inviterName = parts[1], token = parts[2];
            if (inviterPub.equals(a.myPub())) { a.toast("这是你自己的邀请"); return true; }
            JSONObject p = new JSONObject();
            p.put("type", "invite-accept");
            p.put("tokenHash", Crypto.sha256Hex(token));
            p.put("ts", System.currentTimeMillis());
            sendToMember(a, inviterPub, p);
            a.ensureContact(inviterName, inviterPub);
            a.toast("已发送邀请验证，等对方确认…");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean handleInviteAccept(MainActivity a, JSONObject p, String senderPub, String senderName) {
        try {
            JSONArray invites = arr(a, "oneTimeInvites");
            boolean ok = false;
            for (int i = 0; i < invites.length(); i++) {
                JSONObject inv = invites.optJSONObject(i);
                if (inv != null && p.optString("tokenHash").equals(inv.optString("tokenHash"))
                        && !inv.optBoolean("used")
                        && System.currentTimeMillis() < inv.optLong("expiresAt")) {
                    inv.put("used", true);
                    ok = true;
                    break;
                }
            }
            a.store.save();
            JSONObject result = new JSONObject();
            result.put("type", "invite-result");
            result.put("ok", ok);
            sendToMember(a, senderPub, result);
            if (ok) {
                a.ensureContact(senderName, senderPub);
                a.createDmChat(senderPub, senderName);
                a.toast(senderName + " 通过一次性邀请加了你");
                a.refresh();
            }
        } catch (Exception ignored) {}
        return true;
    }

    // ---------- @username handles + links ----------

    static String normalizeHandle(String raw) {
        String h = raw == null ? "" : raw.trim();
        if (h.startsWith("@")) h = h.substring(1).trim();
        // Latin letters case-insensitive (existing usernames keep working);
        // Chinese/symbols preserved as-is.
        return h.toLowerCase(Locale.ROOT);
    }

    /** 1-40 chars, anything goes （中文/字母/数字/符号） except whitespace,
     *  control chars and '/' '#' '?' which would break links. */
    static String validateHandle(String h) {
        if (h == null || h.isEmpty()) return "@用户名不能为空";
        if (h.codePointCount(0, h.length()) > 40) return "@用户名最多 40 个字符";
        for (int i = 0; i < h.length(); i++) {
            char c = h.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                return "@用户名不能包含空格";
            }
            if (c == '/' || c == '#' || c == '?') {
                return "@用户名不能包含 / # ?（会弄坏链接），其他符号都可以";
            }
        }
        return null;
    }

    static String handleLink(String handle) {
        return "https://xl.xingqiba888.top/@" + android.net.Uri.encode(handle);
    }

    static JSONObject fetchHandleCard(MainActivity a, String handle) {
        // Two rounds, Nostr + ntfy in parallel each round: a single slow or
        // blocked relay must not make an existing @username unfindable.
        for (int round = 0; round < 2; round++) {
            final java.util.concurrent.atomic.AtomicReference<JSONObject> best =
                    new java.util.concurrent.atomic.AtomicReference<>(null);
            java.util.function.Consumer<JSONObject> consider = c -> {
                if (c != null && Account.verifyDiscoveryCard(c, "handle", handle)) {
                    best.updateAndGet(cur -> (cur == null
                            || c.optLong("ts") < cur.optLong("ts")) ? c : cur);
                }
            };
            Thread t1 = new Thread(() -> {
                try {
                    String hash = Account.accountHash("handle", handle);
                    for (String content : Nostr.fetchByDTag(Nostr.DEFAULT_RELAYS, 30078,
                            "xl-discovery-" + hash, 8000)) {
                        try { consider.accept(new JSONObject(content)); } catch (Exception ignored) {}
                    }
                } catch (Throwable ignored) {}
            });
            Thread t2 = new Thread(() -> {
                try {
                    String blob = a.fetchFromRelays(
                            Account.discoveryTopic("handle", handle), "xl-discovery");
                    if (blob != null) consider.accept(new JSONObject(blob));
                } catch (Throwable ignored) {}
            });
            t1.setDaemon(true); t2.setDaemon(true); t1.start(); t2.start();
            try { t1.join(10000); } catch (Exception ignored) {}
            try { t2.join(10000); } catch (Exception ignored) {}
            if (best.get() != null) return best.get();
        }
        return null;
    }

    /** Publish my @username claim card to ntfy + Nostr in parallel.
     *  Returns true only if at least one relay accepted it. */
    static boolean publishHandleClaim(MainActivity a, String handle, long claimTs) {
        try {
            JSONObject card = Account.makeDiscoveryCard(a.myName(), a.myPub(), "handle",
                    handle, a.myPriv(), a.myAvatarB64(), claimTs);
            final java.util.concurrent.atomic.AtomicBoolean ok =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            Thread t1 = new Thread(() -> {
                if (a.publishToRelays(Account.discoveryTopic("handle", handle),
                        card.toString())) ok.set(true);
            });
            Thread t2 = new Thread(() -> {
                if (Nostr.publish(Nostr.DEFAULT_RELAYS, Account.discoverySeed("handle", handle),
                        30078, "xl-discovery-" + Account.accountHash("handle", handle),
                        card.toString(), 8000)) ok.set(true);
            });
            t1.setDaemon(true); t2.setDaemon(true); t1.start(); t2.start();
            try { t1.join(22000); } catch (Exception ignored) {}
            try { t2.join(12000); } catch (Exception ignored) {}
            return ok.get();
        } catch (Throwable t) { return false; }
    }

    /** Republish my @username claim (every app open / avatar change).
     *  Without this, a claim whose first publish failed (relays blocked)
     *  stayed invisible forever while the app showed it as claimed. */
    static void republishHandleClaim(MainActivity a) {
        try {
            if (a.store.identity() == null) return;
            final String handle = a.store.identity().optString("handle", "");
            if (handle.isEmpty()) return;
            if (!a.store.settings().optBoolean("handleSearchable", true)) return;
            long ts = a.store.identity().optLong("handleClaimTs", 0);
            if (ts <= 0) {
                ts = System.currentTimeMillis();
                try { a.store.identity().put("handleClaimTs", ts); a.store.save(); }
                catch (Exception ignored) {}
            }
            final long claimTs = ts;
            new Thread(() -> {
                boolean ok = publishHandleClaim(a, handle, claimTs);
                a.slog("@用户名认领重发 @" + handle + "：" + (ok ? "成功" : "失败（中继连不上）"));
            }, "xl-handle-republish").start();
        } catch (Throwable ignored) {}
    }

    static void claimHandle(MainActivity a, String rawHandle) {
        String handle = normalizeHandle(rawHandle);
        String err = validateHandle(handle);
        if (err != null) { a.toast(err); return; }
        AlertDialog checking = new AlertDialog.Builder(a).setTitle("正在检查用户名")
                .setMessage("正在中继上检查 @" + handle + " 是否可用，最多约 15 秒。连不上时开 VPN 再试。")
                .setCancelable(true).show();
        new Thread(() -> {
            JSONObject existing = fetchHandleCard(a, handle);
            a.ui.post(() -> {
                try { checking.dismiss(); } catch (Exception ignored) {}
                if (existing != null && !a.myPub().equals(existing.optString("pub"))) {
                    new AlertDialog.Builder(a).setTitle("@" + handle + " 已被占用")
                            .setMessage("这个用户名先被别人认领了。试试：\n@"
                                    + handle + "_official\n@" + handle + "2026\n@the_" + handle)
                            .setPositiveButton("知道了", null).show();
                    return;
                }
                String old = a.store.identity() == null ? ""
                        : a.store.identity().optString("handle", "");
                Runnable doClaim = () -> new Thread(() -> {
                    boolean published = false;
                    // Preserve original claim time (own existing card, or the
                    // stored ts when re-claiming the same handle) so
                    // earliest-claim-wins keeps favouring the first owner.
                    long claimTs = System.currentTimeMillis();
                    if (existing != null && a.myPub().equals(existing.optString("pub"))
                            && existing.optLong("ts") > 0) claimTs = existing.optLong("ts");
                    else if (handle.equals(old)
                            && a.store.identity().optLong("handleClaimTs", 0) > 0)
                        claimTs = a.store.identity().optLong("handleClaimTs", 0);
                    try {
                        published = publishHandleClaim(a, handle, claimTs);
                        if (!old.isEmpty() && !old.equals(handle)) {
                            JSONObject rel = new JSONObject();
                            rel.put("kind", "xl-handle-released");
                            rel.put("handle", old);
                            rel.put("ts", System.currentTimeMillis());
                            rel.put("sig", Crypto.sign(a.myPriv(),
                                    ("release:" + old).getBytes(StandardCharsets.UTF_8)));
                            a.publishToRelays(Account.discoveryTopic("handle", old), rel.toString());
                        }
                    } catch (Exception ignored) {}
                    final boolean fPublished = published;
                    final long fClaimTs = claimTs;
                    a.ui.post(() -> {
                        try {
                            a.store.identity().put("handle", handle);
                            a.store.identity().put("handleClaimTs", fClaimTs);
                            a.store.settings().put("handleSearchable", true);
                        } catch (Exception ignored) {}
                        a.store.save();
                        a.toast(fPublished ? "已认领 @" + handle + "，别人搜 @" + handle + " 就能找到你"
                                : "用户名已保存，但没发布到中继（连不上）。开 VPN 后打开雄聊会自动重发，发布成功前别人搜不到");
                        a.showMain();
                    });
                }).start();
                if (!old.isEmpty() && !old.equals(handle)) {
                    new AlertDialog.Builder(a).setTitle("更换用户名？")
                            .setMessage("你现在的用户名是 @" + old + "。换成 @" + handle
                                    + " 后，旧用户名会被释放，别人可能认领它，旧链接也会失效。")
                            .setPositiveButton("确认更换", (d, w) -> doClaim.run())
                            .setNegativeButton("取消", null).show();
                } else {
                    doClaim.run();
                }
            });
        }).start();
    }

    static void searchHandle(MainActivity a, String rawHandle) {
        String handle = normalizeHandle(rawHandle);
        String err = validateHandle(handle);
        if (err != null) { a.toast(err); return; }
        AlertDialog searching = new AlertDialog.Builder(a).setTitle("正在搜索")
                .setMessage("正在中继上查找 @" + handle + "，最多约 15 秒。连不上时开 VPN 再试。")
                .setCancelable(true).show();
        new Thread(() -> {
            JSONObject card = fetchHandleCard(a, handle);
            a.ui.post(() -> {
                try { searching.dismiss(); } catch (Exception ignored) {}
                if (card == null) {
                    boolean relayDown = RelayService.lastRelayOkAt == 0
                            || RelayService.lastRelayFailAt > RelayService.lastRelayOkAt;
                    new AlertDialog.Builder(a).setTitle("没找到 @" + handle)
                            .setMessage(relayDown
                                    ? "中继好像连不上，所以查不到。\n\n请开 VPN 后再搜一次；也可以让对方发邀请码给你添加。"
                                    : "可能原因：\n1. 对方还没认领这个 @用户名\n2. 对方关闭了「被搜索」\n3. 用户名写错了（不用加 @ 也可以搜）\n\n也可以让对方发邀请码给你添加，最稳。")
                            .setPositiveButton("知道了", null)
                            .setNegativeButton("用邀请码添加", (d, w) -> a.promptAddContact())
                            .show();
                    return;
                }
                String pub = card.optString("pub");
                if (pub.equals(a.myPub())) { a.toast("这是你自己"); return; }
                new AlertDialog.Builder(a).setTitle("@" + handle)
                        .setMessage(card.optString("name") + "\n指纹：\n" + Crypto.fingerprint(pub)
                                + "\n\n请通过可信渠道核对指纹，防止冒充。")
                        .setPositiveButton("添加好友", (d, w) -> {
                            JSONObject contact = a.ensureContact(card.optString("name", "雄聊用户"), pub);
                            a.applyPeerAvatar(contact, card.optString("avatarB64", ""));
                            a.sendFriendRequest(pub, card.optString("name", "雄聊用户"));
                            JSONObject chat = a.createDmChat(pub, card.optString("name", "雄聊用户"));
                            a.toast("已添加 @" + handle);
                            a.openChat(chat.optString("id"));
                        })
                        .setNegativeButton("取消", null).show();
            });
        }).start();
    }

    static void showMyHandle(MainActivity a) {
        String handle = a.store.identity() == null ? ""
                : a.store.identity().optString("handle", "");
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        if (handle.isEmpty()) {
            box.addView(a.tv("你还没有 @用户名。认领一个，别人不用手机号/邮箱，搜 @用户名就能加你。\n"
                    + "规则：1-40 个字符，中文、字母、数字、符号都可以（不能有空格和 / # ?）。用户名全网唯一，先到先得；认领时会先查中继上是否已被占用。没有中心服务器，极端情况下两人同一秒认领可能冲突，搜索时以最早的签名认领为准。",
                    13.5f, MainActivity.TEXT, false));
        } else {
            String link = handleLink(handle);
            box.addView(a.tv("你的用户名：@" + handle + "\n链接：" + link
                    + "\n备用链接：xiongliao://@" + handle, 15, MainActivity.TEXT, true));
            Bitmap qr = a.qrBitmap(link, 480);
            if (qr != null) {
                ImageView iv = new ImageView(a);
                iv.setImageBitmap(qr);
                iv.setLayoutParams(new LinearLayout.LayoutParams(a.dp(220), a.dp(220)));
                box.addView(a.spacer(8)); box.addView(iv);
            }
            boolean searchable = a.store.settings().optBoolean("handleSearchable", true);
            Button toggle = a.ghostBtn(searchable ? "关闭被搜索（隐藏用户名）" : "开启被搜索");
            toggle.setOnClickListener(v -> {
                try { a.store.settings().put("handleSearchable", !searchable); } catch (Exception ignored) {}
                a.store.save();
                a.toast(!searchable ? "已开启：别人可以搜到你的 @用户名"
                        : "已隐藏：别人搜不到你（已发布的名片会随中继过期）");
            });
            box.addView(a.spacer(8)); box.addView(toggle);
        }
        EditText input = a.glassInput(handle.isEmpty() ? "输入想认领的用户名，如 daxiong" : "输入新用户名更换",
                false);
        box.addView(a.spacer(10)); box.addView(input);
        new AlertDialog.Builder(a).setTitle("我的 @用户名").setView(box)
                .setPositiveButton(handle.isEmpty() ? "认领" : "更换",
                        (d, w) -> claimHandle(a, input.getText().toString()))
                .setNeutralButton("复制链接", (d, w) -> {
                    if (!handle.isEmpty()) a.copyText("用户名链接", handleLink(handle));
                })
                .setNegativeButton("关闭", null).show();
    }

    // ---------- group/channel links ----------

    static String chatInviteLink(MainActivity a, JSONObject chat) {
        return "https://xl.xingqiba888.top/join/" + a.groupInviteCode(chat);
    }

    static void showChatLink(MainActivity a, JSONObject chat) {
        String code = a.groupInviteCode(chat);
        String link = "https://xl.xingqiba888.top/join/" + code;
        boolean channel = "channel".equals(chat.optString("type"));
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        String pubName = chat.optString("publicName", "");
        box.addView(a.tv((channel ? "频道" : "群聊") + "邀请链接：\n" + link
                + (pubName.isEmpty() ? "" : "\n公开链接：https://xl.xingqiba888.top/c/" + pubName)
                + "\n\n没有雄聊的人装好后粘贴邀请码也能加入：\n" + code,
                13.5f, MainActivity.TEXT, false));
        Bitmap qr = a.qrBitmap(link, 480);
        if (qr != null) {
            ImageView iv = new ImageView(a);
            iv.setImageBitmap(qr);
            iv.setLayoutParams(new LinearLayout.LayoutParams(a.dp(220), a.dp(220)));
            box.addView(a.spacer(8)); box.addView(iv);
        }
        AlertDialog.Builder b = new AlertDialog.Builder(a)
                .setTitle((channel ? "频道" : "群聊") + "链接").setView(box)
                .setPositiveButton("复制链接", (d, w) -> a.copyText("邀请链接", link))
                .setNeutralButton("分享", (d, w) -> shareText(a, link + "\n邀请码：" + code))
                .setNegativeButton("关闭", null);
        b.show();
        if (isOwnerOrAdmin(a, chat)) {
            // Admin controls in a follow-up dialog.
            new AlertDialog.Builder(a).setTitle("链接管理（管理员）")
                    .setItems(new String[]{"设置公开 @名称", "重置邀请链接（换群密钥）",
                            "链接有效期", "人数上限", "加入审批开关"}, (d, w) -> {
                        switch (w) {
                            case 0:
                                promptText(a, "公开 @名称", "如 daxiong_channel", pubName, name -> {
                                    String h = normalizeHandle(name);
                                    String err = validateHandle(h);
                                    if (err != null) { a.toast(err); return; }
                                    claimChannelName(a, chat, h);
                                });
                                break;
                            case 1: resetInviteLink(a, chat); break;
                            case 2: promptInviteExpiry(a, chat); break;
                            case 3: promptInviteLimit(a, chat); break;
                            case 4:
                                try { chat.put("joinApproval", !chat.optBoolean("joinApproval")); }
                                catch (Exception ignored) {}
                                a.store.save();
                                a.toast(chat.optBoolean("joinApproval")
                                        ? "加入审批已开：新人加入需你批准" : "加入审批已关");
                                break;
                        }
                    }).show();
        }
    }

    static void claimChannelName(MainActivity a, JSONObject chat, String handle) {
        new Thread(() -> {
            JSONObject existing = fetchHandleCard(a, handle);
            a.ui.post(() -> {
                if (existing != null && !a.myPub().equals(existing.optString("pub"))) {
                    a.toast("@" + handle + " 已被占用，换一个试试");
                    return;
                }
                new Thread(() -> {
                    try {
                        JSONObject card = Account.makeDiscoveryCard(
                                chat.optString("title"), a.myPub(), "handle", handle, a.myPriv());
                        a.publishToRelays(Account.discoveryTopic("handle", handle), card.toString());
                        Nostr.publish(Nostr.DEFAULT_RELAYS, Account.discoverySeed("handle", handle),
                                30078, "xl-discovery-" + Account.accountHash("handle", handle),
                                card.toString(), 8000);
                    } catch (Exception ignored) {}
                    a.ui.post(() -> {
                        try { chat.put("publicName", handle); } catch (Exception ignored) {}
                        a.store.save();
                        a.toast("公开链接已设置：https://xl.xingqiba888.top/c/" + handle);
                    });
                }).start();
            });
        }).start();
    }

    static void resetInviteLink(MainActivity a, JSONObject chat) {
        new AlertDialog.Builder(a).setTitle("重置邀请链接？")
                .setMessage("会更换群密钥并把新密钥发给现有成员。旧链接/旧邀请码将失效，"
                        + "用旧链接进来的人读不到之后的消息。")
                .setPositiveButton("重置", (d, w) -> {
                    try {
                        String newKey = Crypto.b64(Crypto.newGroupKey());
                        chat.put("groupKey", newKey);
                        chat.put("inviteId", Store.newId());
                        chat.put("inviteUses", 0);
                        a.store.save();
                        JSONObject p = new JSONObject();
                        p.put("type", "group-rekey");
                        p.put("chatId", chat.optString("id"));
                        p.put("groupKey", newKey);
                        p.put("members", chat.optJSONArray("members"));
                        JSONArray members = chat.optJSONArray("members");
                        if (members != null) {
                            for (int i = 0; i < members.length(); i++) {
                                String mp = members.optString(i);
                                if (!mp.isEmpty() && !mp.equals(a.myPub())) sendToMember(a, mp, p);
                            }
                        }
                        a.toast("邀请链接已重置");
                        showChatLink(a, chat);
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("取消", null).show();
    }

    static void promptInviteExpiry(MainActivity a, JSONObject chat) {
        String[] opts = {"永不过期", "1 小时", "24 小时", "7 天"};
        long[] vals = {0, 3600_000L, 24 * 3600_000L, 7 * 24 * 3600_000L};
        new AlertDialog.Builder(a).setTitle("邀请链接有效期")
                .setItems(opts, (d, w) -> {
                    try {
                        chat.put("inviteExpiresAt",
                                vals[w] == 0 ? 0 : System.currentTimeMillis() + vals[w]);
                    } catch (Exception ignored) {}
                    a.store.save();
                    a.toast("有效期：" + opts[w]);
                }).show();
    }

    static void promptInviteLimit(MainActivity a, JSONObject chat) {
        promptText(a, "人数上限", "最多可通过链接加入的人数，0=不限",
                String.valueOf(chat.optInt("inviteMaxUses", 0)), text -> {
                    try {
                        int n = Integer.parseInt(text.trim());
                        chat.put("inviteMaxUses", Math.max(0, n));
                        a.store.save();
                        a.toast(n <= 0 ? "人数不限" : "最多 " + n + " 人通过链接加入");
                    } catch (Exception e) { a.toast("请输入数字"); }
                });
    }

    /** Deep link routing: xiongliao://@handle, xiongliao://join?code=...,
     *  xiongliao://invite?code=... */
    static boolean handleDeepLink(MainActivity a, Uri uri) {
        try {
            if (uri == null) return false;
            if ("https".equals(uri.getScheme())
                    && "xl.xingqiba888.top".equals(uri.getHost())) {
                String path = uri.getPath() == null ? "" : uri.getPath();
                if (path.startsWith("/@")) {
                    searchHandle(a, path.substring(2));
                    return true;
                }
                if (path.startsWith("/c/")) {
                    searchHandle(a, path.substring(3));
                    return true;
                }
                if (path.startsWith("/join/")) {
                    confirmJoinByCode(a, Uri.decode(path.substring(6)));
                    return true;
                }
                if (path.startsWith("/invite/")) {
                    String code = Uri.decode(path.substring(8));
                    if (code.startsWith("XLONE1.")) redeemOneTimeInvite(a, code);
                    else a.addContactByCode(code);
                    return true;
                }
                return false;
            }
            if (!"xiongliao".equals(uri.getScheme())) return false;
            String code = uri.getQueryParameter("code");
            if (code != null && !code.isEmpty()) {
                if (code.startsWith("XLONE1.")) { redeemOneTimeInvite(a, code); return true; }
                if (code.startsWith("XLGR1.") || code.startsWith("XLCH1.")) {
                    confirmJoinByCode(a, code);
                    return true;
                }
                a.addContactByCode(code);
                return true;
            }
            String authority = uri.getAuthority();
            if (authority != null && authority.startsWith("@")) {
                searchHandle(a, authority.substring(1));
                return true;
            }
            String host = uri.getHost();
            if (host != null && !host.isEmpty() && !"join".equals(host) && !"invite".equals(host)) {
                searchHandle(a, host);
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    static void confirmJoinByCode(MainActivity a, String code) {
        try {
            String raw = new String(Crypto.unb64url(code.substring(6)), StandardCharsets.UTF_8);
            JSONObject o = new JSONObject(raw);
            boolean channel = code.startsWith("XLCH1.");
            new AlertDialog.Builder(a)
                    .setTitle(channel ? "加入频道？" : "加入群聊？")
                    .setMessage("「" + o.optString("title") + "」\n创建者：" + o.optString("ownerName"))
                    .setPositiveButton("加入", (d, w) -> a.joinByCode(code))
                    .setNegativeButton("取消", null).show();
        } catch (Exception e) {
            a.toast("邀请链接无效");
        }
    }

    // ---------- join approval / limits (payload cases) ----------

    static boolean handleJoinPayload(MainActivity a, JSONObject p, String senderPub, String senderName) {
        try {
            String type = p.optString("type");
            if ("join-notify".equals(type)) {
                JSONObject chat = a.store.findChat(p.optString("chatId"));
                if (chat != null && a.myPub().equals(chat.optString("ownerPub"))) {
                    int uses = chat.optInt("inviteUses", 0) + 1;
                    chat.put("inviteUses", uses);
                    JSONArray members = chat.optJSONArray("members");
                    if (members == null) { members = new JSONArray(); chat.put("members", members); }
                    if (!a.jsonArrayContains(members, senderPub)) members.put(senderPub);
                    a.store.save();
                    int max = chat.optInt("inviteMaxUses", 0);
                    if (max > 0 && uses >= max) {
                        a.toast("邀请链接已达人数上限，建议重置链接");
                    }
                }
                return true;
            }
            if ("join-request".equals(type)) {
                JSONObject chat = a.store.findChat(p.optString("chatId"));
                if (chat == null) return true;
                int max = chat.optInt("inviteMaxUses", 0);
                if (max > 0 && chat.optInt("inviteUses", 0) >= max) {
                    JSONObject deny = new JSONObject();
                    deny.put("type", "invite-result");
                    deny.put("ok", false);
                    sendToMember(a, senderPub, deny);
                    return true;
                }
                new AlertDialog.Builder(a)
                        .setTitle("加入申请")
                        .setMessage(senderName + " 想加入「" + chat.optString("title") + "」")
                        .setPositiveButton("批准", (d, w) -> {
                            try {
                                JSONArray members = chat.optJSONArray("members");
                                if (members == null) { members = new JSONArray(); chat.put("members", members); }
                                if (!a.jsonArrayContains(members, senderPub)) members.put(senderPub);
                                chat.put("inviteUses", chat.optInt("inviteUses", 0) + 1);
                                a.store.save();
                                JSONObject invite = new JSONObject();
                                invite.put("type", "channel".equals(chat.optString("type"))
                                        ? "channel-invite" : "group-invite");
                                invite.put("chatId", chat.optString("id"));
                                invite.put("chatTitle", chat.optString("title"));
                                invite.put("groupKey", chat.optString("groupKey"));
                                invite.put("members", members);
                                invite.put("ownerPub", chat.optString("ownerPub", a.myPub()));
                                sendToMember(a, senderPub, invite);
                                a.toast("已批准 " + senderName);
                            } catch (Exception ignored) {}
                        })
                        .setNegativeButton("拒绝", null)
                        .show();
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    // ---------- linkify ----------

    static void linkify(MainActivity a, TextView tv, String text) {
        try {
            android.text.SpannableString ss = new android.text.SpannableString(text);
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("https://xl\\.xingqiba888\\.top/[^\\s]+|xiongliao://[^\\s]+|@[a-zA-Z][a-zA-Z0-9_]{4,31}")
                    .matcher(text);
            boolean any = false;
            while (m.find()) {
                any = true;
                final String hit = m.group();
                ss.setSpan(new android.text.style.ClickableSpan() {
                    @Override public void onClick(View widget) {
                        if (hit.startsWith("xiongliao://") || hit.startsWith("https://")) {
                            handleDeepLink(a, Uri.parse(hit));
                        } else {
                            searchHandle(a, hit);
                        }
                    }
                    @Override public void updateDrawState(android.text.TextPaint ds) {
                        ds.setColor(MainActivity.GOLD_LIGHT);
                        ds.setUnderlineText(true);
                    }
                }, m.start(), m.end(), android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (any) {
                tv.setText(ss);
                tv.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            }
        } catch (Exception ignored) {}
    }

    // ---------- duress / hidden / chat lock ----------

    static void promptDuressPin(MainActivity a) {
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        box.addView(a.tv("设置应急 PIN 后，在应用锁界面输入它会打开一个空的假资料，"
                + "真实聊天、联系人全部隐藏。输入真 PIN 才进真实资料。\n"
                + "先在设置里开启应用锁 PIN 才能用。留空保存 = 关闭应急 PIN。",
                13.5f, MainActivity.TEXT, false));
        EditText pin = a.glassInput("应急 PIN", true);
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(a.spacer(8)); box.addView(pin);
        new AlertDialog.Builder(a).setTitle("应急 PIN（假界面）").setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    String p = pin.getText().toString().trim();
                    try {
                        a.store.settings().put("duressPinHash",
                                p.isEmpty() ? "" : Crypto.sha256Hex("xl-pin:" + p));
                    } catch (Exception ignored) {}
                    a.store.save();
                    a.toast(p.isEmpty() ? "应急 PIN 已关闭" : "应急 PIN 已设置");
                })
                .setNegativeButton("取消", null).show();
    }

    static void toggleHidden(MainActivity a) {
        if (a.hiddenUnlocked) {
            a.hiddenUnlocked = false;
            a.toast("隐藏聊天已重新隐藏");
            a.showMain();
            return;
        }
        String pinHash = a.store.settings().optString("pinHash", "");
        if (pinHash.isEmpty()) {
            a.hiddenUnlocked = true;
            a.toast("已显示隐藏聊天（建议先设置应用锁 PIN）");
            a.showMain();
            return;
        }
        promptText(a, "显示隐藏聊天", "输入应用锁 PIN", "", pin -> {
            if (Crypto.sha256Hex("xl-pin:" + pin).equals(pinHash)) {
                a.hiddenUnlocked = true;
                a.toast("已显示隐藏聊天");
                a.showMain();
            } else {
                a.toast("PIN 不对");
            }
        });
    }

    static void promptChatLock(MainActivity a, JSONObject chat) {
        promptText(a, "设置单聊锁", "为这个聊天设置 PIN", "", pin -> {
            if (pin.length() < 4) { a.toast("PIN 至少 4 位"); return; }
            try { chat.put("chatPinHash", Crypto.sha256Hex("xl-chat-pin:" + pin)); }
            catch (Exception ignored) {}
            a.store.save();
            a.chatUnlockedIds.add(chat.optString("id"));
            a.toast("单聊锁已设置，下次打开需输入 PIN");
        });
    }

    static void promptChatUnlock(MainActivity a, JSONObject chat) {
        promptText(a, "🔒 " + chat.optString("title"), "输入这个聊天的 PIN", "", pin -> {
            if (Crypto.sha256Hex("xl-chat-pin:" + pin).equals(chat.optString("chatPinHash"))) {
                a.chatUnlockedIds.add(chat.optString("id"));
                a.showChat(chat.optString("id"));
            } else {
                a.toast("PIN 不对");
                a.showMain();
            }
        });
    }

    // ---------- multi-account ----------

    static JSONObject snapshotAccount(MainActivity a) {
        JSONObject snap = new JSONObject();
        try {
            snap.put("identity", a.store.root.optJSONObject("identity"));
            snap.put("contacts", a.store.root.optJSONArray("contacts"));
            snap.put("chats", a.store.root.optJSONArray("chats"));
            snap.put("messages", a.store.root.optJSONArray("messages"));
            snap.put("moments", a.store.root.optJSONArray("moments"));
            snap.put("scheduled", a.store.root.optJSONArray("scheduled"));
        } catch (Exception ignored) {}
        return snap;
    }

    static void restoreAccount(MainActivity a, JSONObject snap) {
        try {
            a.store.root.put("identity", snap.optJSONObject("identity"));
            a.store.root.put("contacts", snap.optJSONArray("contacts") == null
                    ? new JSONArray() : snap.optJSONArray("contacts"));
            a.store.root.put("chats", snap.optJSONArray("chats") == null
                    ? new JSONArray() : snap.optJSONArray("chats"));
            a.store.root.put("messages", snap.optJSONArray("messages") == null
                    ? new JSONArray() : snap.optJSONArray("messages"));
            a.store.root.put("moments", snap.optJSONArray("moments") == null
                    ? new JSONArray() : snap.optJSONArray("moments"));
            a.store.root.put("scheduled", snap.optJSONArray("scheduled") == null
                    ? new JSONArray() : snap.optJSONArray("scheduled"));
            a.store.save();
        } catch (Exception ignored) {}
    }

    static void showAccounts(MainActivity a) {
        JSONArray accounts = arr(a, "accounts");
        String currentPub = a.myPub();
        List<String> items = new ArrayList<>();
        items.add("当前：" + a.myName()
                + (a.store.identity() != null && !a.store.identity().optString("handle").isEmpty()
                    ? " @" + a.store.identity().optString("handle") : ""));
        for (int i = 0; i < accounts.length(); i++) {
            JSONObject snap = accounts.optJSONObject(i);
            JSONObject id = snap == null ? null : snap.optJSONObject("identity");
            if (id != null && !currentPub.equals(id.optString("pub"))) {
                items.add("切换到：" + id.optString("name", "账号")
                        + (id.optString("handle").isEmpty() ? "" : " @" + id.optString("handle")));
            }
        }
        items.add("＋ 添加新账号（新身份）");
        new AlertDialog.Builder(a).setTitle("多账号切换")
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w == 0) return;
                    // Save current into accounts list first.
                    JSONObject current = snapshotAccount(a);
                    boolean replaced = false;
                    for (int i = 0; i < accounts.length(); i++) {
                        JSONObject snap = accounts.optJSONObject(i);
                        JSONObject id = snap == null ? null : snap.optJSONObject("identity");
                        if (id != null && currentPub.equals(id.optString("pub"))) {
                            try { accounts.put(i, current); } catch (Exception ignored) {}
                            replaced = true;
                        }
                    }
                    if (!replaced) accounts.put(current);
                    if (w == items.size() - 1) {
                        // New identity, empty profile.
                        try {
                            java.security.KeyPair kp = Crypto.newIdentity();
                            JSONObject id = new JSONObject();
                            id.put("name", "大雄");
                            id.put("pub", Crypto.b64(kp.getPublic().getEncoded()));
                            id.put("priv", Crypto.b64(kp.getPrivate().getEncoded()));
                            JSONObject snap = new JSONObject();
                            snap.put("identity", id);
                            snap.put("contacts", new JSONArray());
                            snap.put("chats", new JSONArray());
                            snap.put("messages", new JSONArray());
                            snap.put("moments", new JSONArray());
                            snap.put("scheduled", new JSONArray());
                            accounts.put(snap);
                            a.store.save();
                            restoreAccount(a, snap);
                            a.ensureBuiltInChats();
                            a.chatUnlockedIds.clear();
                            a.currentChatId = null;
                            a.toast("已切换到新账号，去设置里改昵称/认领用户名");
                            a.showMain();
                        } catch (Exception e) {
                            a.toast("创建账号失败");
                        }
                        return;
                    }
                    // Switch to chosen snapshot (index w-1 among non-current).
                    int seen = 0;
                    for (int i = 0; i < accounts.length(); i++) {
                        JSONObject snap = accounts.optJSONObject(i);
                        JSONObject id = snap == null ? null : snap.optJSONObject("identity");
                        if (id == null || currentPub.equals(id.optString("pub"))) continue;
                        seen++;
                        if (seen == w) {
                            a.store.save();
                            restoreAccount(a, snap);
                            a.ensureBuiltInChats();
                            a.chatUnlockedIds.clear();
                            a.currentChatId = null;
                            a.toast("已切换账号：" + id.optString("name"));
                            a.showMain();
                            return;
                        }
                    }
                }).show();
    }

    // ---------- proxy ----------

    static void applyProxy(MainActivity a) {
        try {
            JSONObject st = a.store.settings();
            Net.proxyType = st.optString("proxyType", "");
            Net.proxyHost = st.optString("proxyHost", "");
            Net.proxyPort = st.optInt("proxyPort", 0);
        } catch (Exception ignored) {}
    }

    static void promptProxy(MainActivity a) {
        JSONObject st = a.store.settings();
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        box.addView(a.tv("代理只用于连接公共中继（消息本身仍然端到端加密）。"
                + "留空主机 = 不用代理。", 13, MainActivity.MUTED, false));
        EditText type = a.glassInput("类型：http 或 socks5", false);
        type.setText(st.optString("proxyType", ""));
        EditText host = a.glassInput("主机，如 127.0.0.1", false);
        host.setText(st.optString("proxyHost", ""));
        EditText port = a.glassInput("端口，如 7890", false);
        port.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (st.optInt("proxyPort", 0) > 0) port.setText(String.valueOf(st.optInt("proxyPort")));
        box.addView(a.spacer(8)); box.addView(type);
        box.addView(a.spacer(8)); box.addView(host);
        box.addView(a.spacer(8)); box.addView(port);
        new AlertDialog.Builder(a).setTitle("代理设置").setView(box)
                .setPositiveButton("保存并测试", (d, w) -> {
                    try {
                        st.put("proxyType", type.getText().toString().trim().toLowerCase(Locale.ROOT));
                        st.put("proxyHost", host.getText().toString().trim());
                        st.put("proxyPort", port.getText().toString().trim().isEmpty()
                                ? 0 : Integer.parseInt(port.getText().toString().trim()));
                    } catch (Exception ignored) {}
                    a.store.save();
                    applyProxy(a);
                    a.toast("正在测试代理连中继…");
                    new Thread(() -> {
                        JSONArray relays = st.optJSONArray("relays");
                        String relay = relays != null && relays.length() > 0
                                ? relays.optString(0) : "https://ntfy.sh";
                        boolean ok = Net.relayPublish(relay, "xl-proxy-test",
                                "{\"kind\":\"xl-proxy-test\",\"ts\":" + System.currentTimeMillis() + "}");
                        a.ui.post(() -> a.toast(ok ? "✅ 代理可用，中继连通" : "❌ 连不上，检查代理类型/主机/端口"));
                    }).start();
                })
                .setNegativeButton("取消", null).show();
    }

    // ---------- QR desktop login ----------

    static void promptQrLogin(MainActivity a) {
        LinearLayout box = a.col(); a.pad(box, 16, 8, 16, 8);
        box.addView(a.tv("在电脑上打开雄聊桌面页（desktop.html），它会显示一个二维码和一串登录码。"
                + "把登录码粘贴到这里（或扫码后粘贴），确认后手机会把加密的会话同步给电脑。"
                + "电脑端只能看到你批准同步的内容。", 13.5f, MainActivity.TEXT, false));
        EditText input = a.glassInput("粘贴 XLQR1. 开头的登录码", false);
        input.setMinLines(2);
        box.addView(a.spacer(8)); box.addView(input);
        new AlertDialog.Builder(a).setTitle("电脑扫码登录").setView(box)
                .setPositiveButton("确认登录", (d, w) -> approveQrLogin(a, input.getText().toString().trim()))
                .setNegativeButton("取消", null).show();
    }

    static void approveQrLogin(MainActivity a, String code) {
        try {
            if (!code.startsWith("XLQR1.")) { a.toast("登录码格式不对"); return; }
            JSONObject o = new JSONObject(new String(
                    Crypto.unb64url(code.substring(6)), StandardCharsets.UTF_8));
            String desktopPub = o.optString("pub");
            if (desktopPub.isEmpty()) { a.toast("登录码无效"); return; }
            new AlertDialog.Builder(a).setTitle("确认电脑登录？")
                    .setMessage("电脑端指纹：\n" + Crypto.fingerprint(desktopPub)
                            + "\n\n确认后将把你的昵称、联系人和最近聊天加密同步到这台电脑。")
                    .setPositiveButton("确认", (d, w) -> new Thread(() -> {
                        try {
                            JSONObject session = new JSONObject();
                            session.put("type", "qr-login-session");
                            session.put("name", a.myName());
                            session.put("pub", a.myPub());
                            session.put("handle", a.store.identity() == null ? ""
                                    : a.store.identity().optString("handle", ""));
                            session.put("contacts", a.store.contacts());
                            JSONArray recent = new JSONArray();
                            JSONArray msgs = a.store.messages();
                            for (int i = Math.max(0, msgs.length() - 100); i < msgs.length(); i++) {
                                recent.put(msgs.optJSONObject(i));
                            }
                            session.put("recentMessages", recent);
                            session.put("chats", a.store.chats());
                            String bundle = Crypto.encryptTo(a.myPriv(), a.myPub(), a.myName(),
                                    desktopPub, session);
                            boolean ok = a.deliverBundle(bundle, desktopPub);
                            a.ui.post(() -> a.toast(ok ? "✅ 已同步到电脑" : "发送失败，检查网络/中继"));
                        } catch (Exception e) {
                            a.ui.post(() -> a.toast("同步失败：" + e.getMessage()));
                        }
                    }).start())
                    .setNegativeButton("取消", null).show();
        } catch (Exception e) {
            a.toast("登录码无效");
        }
    }

    // ---------- translation / OCR / transcription ----------

    static Map<String, String> dictCache;

    static Map<String, String> loadDict(MainActivity a) {
        if (dictCache != null) return dictCache;
        dictCache = new HashMap<>();
        try (InputStream in = a.getAssets().open("dict/zh_en.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            JSONObject o = new JSONObject(out.toString("UTF-8"));
            java.util.Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                dictCache.put(k, o.optString(k));
                dictCache.put(o.optString(k).toLowerCase(Locale.ROOT), k);
            }
        } catch (Exception ignored) {}
        // Built-in essentials if asset missing.
        String[][] basic = {{"你好","hello"},{"谢谢","thank you"},{"再见","goodbye"},
                {"早上好","good morning"},{"晚安","good night"},{"我爱你","I love you"},
                {"多少钱","how much"},{"在哪里","where"},{"朋友","friend"},{"明天","tomorrow"}};
        for (String[] pair : basic) {
            dictCache.putIfAbsent(pair[0], pair[1]);
            dictCache.putIfAbsent(pair[1].toLowerCase(Locale.ROOT), pair[0]);
        }
        return dictCache;
    }

    static String translateText(MainActivity a, String text) {
        Map<String, String> dict = loadDict(a);
        String key = text.trim();
        String hit = dict.get(key);
        if (hit == null) hit = dict.get(key.toLowerCase(Locale.ROOT));
        if (hit != null) return hit;
        // Word-by-word fallback for Chinese: longest-match segmentation.
        StringBuilder sb = new StringBuilder();
        int i = 0;
        boolean any = false;
        while (i < key.length()) {
            String best = null;
            for (int len = Math.min(6, key.length() - i); len >= 1; len--) {
                String sub = key.substring(i, i + len);
                if (dict.containsKey(sub)) { best = sub; break; }
            }
            if (best != null) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(dict.get(best));
                i += best.length();
                any = true;
            } else {
                sb.append(key.charAt(i));
                i++;
            }
        }
        if (any) return sb.toString();
        // English word-by-word.
        StringBuilder sb2 = new StringBuilder();
        for (String w : key.toLowerCase(Locale.ROOT).split("\\s+")) {
            String t = dict.get(w);
            sb2.append(t == null ? w : t).append(' ');
        }
        return sb2.toString().trim();
    }

    static void translateMessage(MainActivity a, JSONObject m) {
        String body = m.optString("body");
        if (body.isEmpty()) { a.toast("这条消息没有文字"); return; }
        String endpoint = a.store.settings().optString("translateEndpoint", "");
        if (!endpoint.isEmpty()) {
            a.toast("正在在线翻译…");
            new Thread(() -> {
                String result = null;
                try {
                    java.net.URL url = new java.net.URL(endpoint);
                    java.net.HttpURLConnection c = Net.open(url);
                    c.setRequestMethod("POST");
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(15000);
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json");
                    JSONObject req = new JSONObject();
                    req.put("q", body);
                    req.put("source", "auto");
                    req.put("target", body.matches(".*[\\u4e00-\\u9fff].*") ? "en" : "zh");
                    try (java.io.OutputStream out = c.getOutputStream()) {
                        out.write(req.toString().getBytes(StandardCharsets.UTF_8));
                    }
                    if (c.getResponseCode() >= 200 && c.getResponseCode() < 300) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        try (InputStream in = c.getInputStream()) {
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        }
                        JSONObject resp = new JSONObject(out.toString("UTF-8"));
                        result = resp.optString("translatedText", "");
                    }
                } catch (Exception ignored) {}
                final String fr = result;
                a.ui.post(() -> dialog(a, "翻译",
                        body + "\n\n→ " + (fr == null || fr.isEmpty()
                                ? translateText(a, body) + "\n（在线接口失败，已用离线词典）" : fr)));
            }).start();
            return;
        }
        dialog(a, "翻译（离线词典）", body + "\n\n→ " + translateText(a, body)
                + "\n\n离线词典适合常用词句；长句可在设置里加在线翻译接口。");
    }

    static void promptTranslateSettings(MainActivity a) {
        promptText(a, "在线翻译接口", "LibreTranslate 兼容接口地址，留空只用离线词典",
                a.store.settings().optString("translateEndpoint", ""), url -> {
                    try { a.store.settings().put("translateEndpoint", url.trim()); }
                    catch (Exception ignored) {}
                    a.store.save();
                    a.toast(url.trim().isEmpty() ? "已改为离线词典翻译" : "在线翻译接口已保存");
                });
    }

    static void ocrImage(MainActivity a, JSONObject m) {
        // No bundled OCR engine (would bloat the APK and need native libs);
        // use Android's platform text recognition when the device offers it
        // via ACTION_PROCESS_TEXT-style apps, else be honest.
        byte[] bytes = a.store.getMedia(m.optString("mediaId"));
        if (bytes == null) { a.toast("图片还没下载完整"); return; }
        new AlertDialog.Builder(a).setTitle("图片文字识别（OCR）")
                .setMessage("雄聊没有内置 OCR 引擎（会大幅增大安装包）。"
                        + "可以把图片分享到手机自带的相册/识图功能识别文字，"
                        + "或长按图片用系统「提取文字」（部分手机支持）。")
                .setPositiveButton("打开图片", (d, w) -> a.openMedia(m))
                .setNegativeButton("取消", null).show();
    }

    static void transcribeVoice(MainActivity a, JSONObject chat, JSONObject m) {
        if (!SpeechRecognizer.isRecognitionAvailable(a)) {
            dialog(a, "语音转文字", "这台手机没有可用的语音识别服务，无法转文字。");
            return;
        }
        new AlertDialog.Builder(a).setTitle("语音转文字")
                .setMessage("安卓语音识别只能识别麦克风实时声音，不能直接识别已录好的语音文件。"
                        + "\n\n点「开始听写」后把语音消息播放出来对着麦克风，或自己复述，"
                        + "识别结果会发到这个聊天里。识别尽量在设备端进行，取决于手机的识别服务。")
                .setPositiveButton("开始听写", (d, w) -> startDictation(a, chat))
                .setNegativeButton("取消", null).show();
    }

    static void startDictation(MainActivity a, JSONObject chat) {
        if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 43);
            a.toast("请先允许录音权限");
            return;
        }
        SpeechRecognizer recognizer = SpeechRecognizer.createSpeechRecognizer(a);
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
        intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) { a.toast("正在听，请说话…"); }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onError(int error) {
                a.toast("识别失败（错误码 " + error + "）");
                recognizer.destroy();
            }
            @Override public void onResults(Bundle results) {
                ArrayList<String> texts = results.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION);
                if (texts != null && !texts.isEmpty()) {
                    a.sendText(chat, "🎙 " + texts.get(0), null);
                    a.refresh();
                }
                recognizer.destroy();
            }
            @Override public void onPartialResults(Bundle partialResults) {}
            @Override public void onEvent(int eventType, Bundle params) {}
        });
        recognizer.startListening(intent);
    }

    // ---------- bundled assets UI ----------

    static String[] listAssets(MainActivity a, String dir) {
        try {
            String[] names = a.getAssets().list(dir);
            return names == null ? new String[0] : names;
        } catch (Exception e) {
            return new String[0];
        }
    }

    static Bitmap assetBitmap(MainActivity a, String path, int sample) {
        try (InputStream in = a.getAssets().open(path)) {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeStream(in, null, opts);
        } catch (Exception e) {
            return null;
        }
    }


    static JSONArray customStickers(MainActivity a) {
        JSONArray arr = a.store.settings().optJSONArray("customStickers");
        if (arr == null) {
            arr = new JSONArray();
            try { a.store.settings().put("customStickers", arr); } catch (Exception ignored) {}
        }
        return arr;
    }

    static void showStickers(MainActivity a, JSONObject chat) {
        ScrollView scroll = new ScrollView(a);
        LinearLayout box = a.col();
        a.pad(box, 12, 8, 12, 12);
        scroll.addView(box);
        Button add = a.goldBtn("＋ 添加我的表情（相册/拍照）");
        add.setOnClickListener(v -> {
            String[] opts = {"从相册添加", "拍照添加", "导入表情包", "导出我的表情包"};
            new AlertDialog.Builder(a).setTitle("添加表情")
                    .setItems(opts, (d, w) -> {
                        if (w == 0) a.pickStickerFromAlbum();
                        else if (w == 1) a.takeStickerPhoto();
                        else if (w == 2) importStickerPack(a);
                        else exportStickerPack(a);
                    }).show();
        });
        box.addView(add);
        box.addView(a.spacer(10));
        JSONArray mine = customStickers(a);
        box.addView(a.tv("我的表情（" + mine.length() + "）· 长按收藏/删除/改包名", 14, MainActivity.GOLD, true));
        if (mine.length() == 0) {
            box.addView(a.tv("还没有自己的表情。点上面按钮，从相册选图就能做成表情包。", 13, MainActivity.MUTED, false));
        } else {
            GridLayout grid = new GridLayout(a);
            grid.setColumnCount(4);
            int cell = (a.getResources().getDisplayMetrics().widthPixels - a.dp(72)) / 4;
            // favorites first
            java.util.List<JSONObject> sorted = new ArrayList<>();
            for (int i = 0; i < mine.length(); i++) {
                JSONObject st = mine.optJSONObject(i);
                if (st != null) sorted.add(st);
            }
            sorted.sort((x, y) -> Boolean.compare(y.optBoolean("fav"), x.optBoolean("fav")));
            for (JSONObject st : sorted) {
                ImageView iv = new ImageView(a);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                byte[] bytes = a.store.getMedia(st.optString("mediaId"));
                if (bytes != null) {
                    Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (bmp != null) iv.setImageBitmap(bmp);
                }
                GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                glp.width = cell; glp.height = cell;
                glp.setMargins(a.dp(3), a.dp(3), a.dp(3), a.dp(3));
                iv.setLayoutParams(glp);
                iv.setOnClickListener(v -> {
                    if (chat == null) { a.toast("打开任意聊天，在表情面板里发送"); return; }
                    byte[] b = a.store.getMedia(st.optString("mediaId"));
                    if (b == null) { a.toast("表情文件不见了"); return; }
                    JSONObject m = a.newMessage(chat, "image", "", true);
                    try {
                        m.put("mediaId", a.store.putMedia(b));
                        m.put("fileName", "sticker.jpg");
                        m.put("fileSize", b.length);
                        m.put("stickerPack", st.optString("pack", "我的表情"));
                    } catch (Exception ignored) {}
                    a.addMessage(chat, m);
                    a.dispatch(chat, m);
                    a.refresh();
                });
                iv.setOnLongClickListener(v -> { stickerMenu(a, st); return true; });
                grid.addView(iv);
            }
            box.addView(grid);
        }
        box.addView(a.spacer(12));
        box.addView(a.tv("内置大雄贴纸", 14, MainActivity.GOLD, true));
        String[] names = listAssets(a, "stickers");
        GridLayout grid2 = new GridLayout(a);
        grid2.setColumnCount(4);
        int cell2 = (a.getResources().getDisplayMetrics().widthPixels - a.dp(72)) / 4;
        for (String name : names) {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Bitmap bmp = assetBitmap(a, "stickers/" + name, 2);
            if (bmp != null) iv.setImageBitmap(bmp);
            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = cell2; glp.height = cell2;
            glp.setMargins(a.dp(3), a.dp(3), a.dp(3), a.dp(3));
            iv.setLayoutParams(glp);
            iv.setOnClickListener(v -> {
                if (chat == null) { a.toast("打开任意聊天，在表情面板里发送"); return; }
                new Thread(() -> {
                    try (InputStream in = a.getAssets().open("stickers/" + name)) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        byte[] bytes = a.compressImage(out.toByteArray());
                        a.ui.post(() -> {
                            JSONObject m = a.newMessage(chat, "image", "", true);
                            try {
                                m.put("mediaId", a.store.putMedia(bytes));
                                m.put("fileName", name);
                                m.put("fileSize", bytes.length);
                            } catch (Exception ignored) {}
                            a.addMessage(chat, m);
                            a.dispatch(chat, m);
                            a.refresh();
                        });
                    } catch (Exception ignored) {}
                }).start();
            });
            grid2.addView(iv);
        }
        box.addView(grid2);
        new AlertDialog.Builder(a).setTitle(chat == null ? "表情包管理" : "表情包（点按发送）")
                .setView(scroll).setNegativeButton("关闭", null).show();
    }

    static void stickerMenu(MainActivity a, JSONObject st) {
        String[] opts = {st.optBoolean("fav") ? "取消收藏" : "收藏", "改包名", "删除这个表情"};
        new AlertDialog.Builder(a).setTitle(st.optString("pack", "我的表情"))
                .setItems(opts, (d, w) -> {
                    try {
                        if (w == 0) {
                            st.put("fav", !st.optBoolean("fav"));
                            a.store.save();
                            a.toast(st.optBoolean("fav") ? "已收藏" : "已取消收藏");
                        } else if (w == 1) {
                            promptText(a, "表情包名字", "例如：大雄专属", st.optString("pack", "我的表情"), name -> {
                                try { st.put("pack", name.isEmpty() ? "我的表情" : name); } catch (Exception ignored) {}
                                a.store.save();
                                a.toast("已改包名");
                            });
                        } else {
                            JSONArray arr = customStickers(a);
                            for (int i = arr.length() - 1; i >= 0; i--) {
                                JSONObject x = arr.optJSONObject(i);
                                if (x != null && st.optString("id").equals(x.optString("id"))) arr.remove(i);
                            }
                            a.store.save();
                            a.toast("已删除");
                        }
                    } catch (Exception ignored) {}
                }).show();
    }

    static void exportStickerPack(MainActivity a) {
        try {
            JSONArray mine = customStickers(a);
            if (mine.length() == 0) { a.toast("还没有自己的表情，先添加"); return; }
            JSONArray out = new JSONArray();
            for (int i = 0; i < mine.length(); i++) {
                JSONObject st = mine.optJSONObject(i);
                byte[] b = a.store.getMedia(st.optString("mediaId"));
                if (b == null) continue;
                JSONObject o = new JSONObject();
                o.put("pack", st.optString("pack", "我的表情"));
                o.put("fav", st.optBoolean("fav"));
                o.put("data", Crypto.b64(b));
                out.put(o);
            }
            String text = "XLSTICKER1." + Crypto.b64url(out.toString().getBytes(StandardCharsets.UTF_8));
            a.copyText("雄聊表情包", text);
            shareText(a, text);
            a.toast("表情包已复制，可分享给朋友导入");
        } catch (Exception e) { a.toast("导出失败"); }
    }

    static void importStickerPack(MainActivity a) {
        promptText(a, "导入表情包", "粘贴 XLSTICKER1. 开头的表情包", "", text -> {
            try {
                if (!text.startsWith("XLSTICKER1.")) { a.toast("格式不对"); return; }
                JSONArray in = new JSONArray(new String(
                        Crypto.unb64url(text.substring(11)), StandardCharsets.UTF_8));
                JSONArray mine = customStickers(a);
                int n = 0;
                for (int i = 0; i < in.length(); i++) {
                    JSONObject o = in.optJSONObject(i);
                    if (o == null) continue;
                    JSONObject st = new JSONObject();
                    st.put("id", java.util.UUID.randomUUID().toString());
                    st.put("mediaId", a.store.putMedia(Crypto.unb64(o.optString("data"))));
                    st.put("pack", o.optString("pack", "导入的表情"));
                    st.put("fav", o.optBoolean("fav"));
                    mine.put(st);
                    n++;
                }
                a.store.save();
                a.toast("已导入 " + n + " 个表情");
            } catch (Exception e) { a.toast("导入失败"); }
        });
    }

    // ---------- wallpapers: built-in + user custom (album) ----------

    /** Wallpaper spec: {kind: builtin|custom, name, mediaId, blur, dim, fit}.
     *  Global spec lives in settings.globalWallpaper; per-chat override in
     *  chat.wallpaperSpec {mode: inherit|none|builtin|custom, ...spec}.
     *  Custom images are encrypted media blobs (Store.putMedia). */
    static JSONObject globalWallpaperSpec(MainActivity a) {
        JSONObject spec = a.store.settings().optJSONObject("globalWallpaper");
        return spec == null ? new JSONObject() : spec;
    }

    static JSONObject chatWallpaperSpec(MainActivity a, JSONObject chat) {
        JSONObject spec = chat.optJSONObject("wallpaperSpec");
        if (spec != null && spec.has("mode")) return spec;
        // Legacy v0.1 field: chat.wallpaper = built-in asset name.
        String legacy = chat.optString("wallpaper", "");
        JSONObject migrated = new JSONObject();
        try {
            if (legacy.isEmpty()) {
                migrated.put("mode", "inherit");
            } else {
                migrated.put("mode", "builtin");
                migrated.put("kind", "builtin");
                migrated.put("name", legacy);
                migrated.put("blur", 0);
                migrated.put("dim", 25);
                migrated.put("fit", "crop");
            }
        } catch (Exception ignored) {}
        return migrated;
    }

    /** Effective spec for a chat, or null for the default backdrop. */
    static JSONObject effectiveWallpaper(MainActivity a, JSONObject chat) {
        JSONObject spec = chatWallpaperSpec(a, chat);
        String mode = spec.optString("mode", "inherit");
        if ("none".equals(mode)) return null;
        if ("inherit".equals(mode)) {
            JSONObject g = globalWallpaperSpec(a);
            return g.has("kind") ? g : null;
        }
        return spec;
    }

    static JSONArray customWallpapers(MainActivity a) {
        JSONArray arr = a.store.settings().optJSONArray("customWallpapers");
        if (arr == null) {
            arr = new JSONArray();
            try { a.store.settings().put("customWallpapers", arr); } catch (Exception ignored) {}
        }
        return arr;
    }

    static void saveWallpaperSpec(MainActivity a, String scope, JSONObject spec) {
        try {
            if ("global".equals(scope)) {
                if (spec == null) a.store.settings().remove("globalWallpaper");
                else a.store.settings().put("globalWallpaper", spec);
            } else {
                JSONObject chat = a.store.findChat(scope);
                if (chat == null) return;
                chat.put("wallpaperSpec", spec);
                chat.put("wallpaper", ""); // legacy field superseded
            }
        } catch (Exception ignored) {}
        a.store.save();
        a.refresh();
    }

    static void showWallpapers(MainActivity a, JSONObject chat) {
        showWallpaperManager(a, chat.optString("id"));
    }

    /** Wallpaper manager for scope "global" or a chat id. */
    static void showWallpaperManager(MainActivity a, String scope) {
        boolean global = "global".equals(scope);
        JSONObject chat = global ? null : a.store.findChat(scope);
        LinearLayout root = a.col();
        a.pad(root, 16, 10, 16, 10);
        String status;
        if (global) {
            JSONObject g = globalWallpaperSpec(a);
            status = g.has("kind") ? "当前全局壁纸：" + specLabel(g)
                    : "当前：默认液态玻璃背景（所有聊天共用）";
        } else {
            JSONObject spec = chatWallpaperSpec(a, chat);
            String mode = spec.optString("mode", "inherit");
            status = "none".equals(mode) ? "这个聊天：无壁纸（默认背景）"
                    : "inherit".equals(mode) ? "这个聊天：跟随全局壁纸"
                    : "这个聊天：" + specLabel(spec);
        }
        root.addView(a.tv(status, 13.5f, MainActivity.MUTED, false));
        root.addView(a.spacer(10));

        LinearLayout actions = a.row();
        Button addBtn = a.goldBtn("＋ 从相册添加");
        addBtn.setOnClickListener(v -> a.openWallpaperAlbum(scope));
        actions.addView(addBtn);
        Button sysBtn = a.ghostBtn("系统选择");
        sysBtn.setOnClickListener(v -> {
            a.pendingWallpaperScope = scope;
            a.pickWallpaperSystem();
        });
        actions.addView(sysBtn);
        root.addView(actions);
        root.addView(a.spacer(6));
        root.addView(a.tv("自己添加的照片只加密存在本机，不会发给任何人。点任意壁纸可预览并调模糊/压暗。",
                12, MainActivity.MUTED, false));
        root.addView(a.spacer(10));

        ScrollView scroll = new ScrollView(a);
        LinearLayout content = a.col();

        JSONArray customs = customWallpapers(a);
        if (customs.length() > 0) {
            content.addView(a.tv("我的壁纸（长按删除）", 14, MainActivity.GOLD, true));
            content.addView(a.spacer(6));
            content.addView(wallpaperGrid(a, scope, customs, true));
            content.addView(a.spacer(12));
        }
        content.addView(a.tv("内置液态玻璃壁纸", 14, MainActivity.GOLD, true));
        content.addView(a.spacer(6));
        JSONArray builtins = new JSONArray();
        for (String n : listAssets(a, "wallpapers")) {
            JSONObject o = new JSONObject();
            try { o.put("name", n); } catch (Exception ignored) {}
            builtins.put(o);
        }
        content.addView(wallpaperGrid(a, scope, builtins, false));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, a.dp(420)));

        AlertDialog.Builder builder = new AlertDialog.Builder(a)
                .setTitle(global ? "全局聊天壁纸" : "聊天壁纸")
                .setView(root)
                .setNegativeButton("关闭", null);
        if (global) {
            builder.setNeutralButton("恢复默认背景", (d, w) -> {
                saveWallpaperSpec(a, "global", null);
                a.toast("已恢复默认背景");
            });
        } else {
            builder.setNeutralButton("跟随全局", (d, w) -> {
                JSONObject spec = new JSONObject();
                try { spec.put("mode", "inherit"); } catch (Exception ignored) {}
                saveWallpaperSpec(a, scope, spec);
                a.toast("这个聊天已跟随全局壁纸");
            });
            builder.setPositiveButton("无壁纸", (d, w) -> {
                JSONObject spec = new JSONObject();
                try { spec.put("mode", "none"); } catch (Exception ignored) {}
                saveWallpaperSpec(a, scope, spec);
                a.toast("这个聊天已设为无壁纸");
            });
        }
        builder.show();
    }

    static String specLabel(JSONObject spec) {
        if ("custom".equals(spec.optString("kind"))) {
            String n = spec.optString("name", "我的照片");
            return "我的照片 · " + n;
        }
        return "内置 · " + spec.optString("name", "");
    }

    static GridLayout wallpaperGrid(MainActivity a, String scope,
                                    JSONArray items, boolean custom) {
        GridLayout grid = new GridLayout(a);
        grid.setColumnCount(3);
        int cell = (a.getResources().getDisplayMetrics().widthPixels - a.dp(72)) / 3;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(a.glassDrawable(14));
            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = cell;
            glp.height = (int) (cell * 1.35f);
            glp.setMargins(a.dp(3), a.dp(3), a.dp(3), a.dp(3));
            iv.setLayoutParams(glp);
            LiquidGlass.pressAnim(iv);
            final JSONObject fItem = item;
            if (custom) {
                new Thread(() -> {
                    byte[] bytes = a.store.getMedia(fItem.optString("mediaId"));
                    if (bytes != null) {
                        Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        if (bmp != null) a.ui.post(() -> iv.setImageBitmap(bmp));
                    }
                }).start();
                iv.setOnClickListener(v -> {
                    JSONObject spec = new JSONObject();
                    try {
                        spec.put("kind", "custom");
                        spec.put("mediaId", fItem.optString("mediaId"));
                        spec.put("name", fItem.optString("name", "我的照片"));
                        spec.put("blur", 6);
                        spec.put("dim", 35);
                        spec.put("fit", "crop");
                    } catch (Exception ignored) {}
                    showWallpaperEditor(a, scope, spec);
                });
                iv.setOnLongClickListener(v -> {
                    new AlertDialog.Builder(a).setTitle("删除这张壁纸？")
                            .setMessage("只删雄聊里保存的这份，相册原图不受影响。正在使用它的聊天会恢复默认/全局。")
                            .setPositiveButton("删除", (d, w) ->
                                    deleteCustomWallpaper(a, fItem.optString("mediaId")))
                            .setNegativeButton("取消", null).show();
                    return true;
                });
            } else {
                new Thread(() -> {
                    Bitmap bmp = assetBitmap(a, "wallpapers/" + fItem.optString("name"), 4);
                    if (bmp != null) a.ui.post(() -> iv.setImageBitmap(bmp));
                }).start();
                iv.setOnClickListener(v -> {
                    JSONObject spec = new JSONObject();
                    try {
                        spec.put("kind", "builtin");
                        spec.put("name", fItem.optString("name"));
                        spec.put("blur", 0);
                        spec.put("dim", 25);
                        spec.put("fit", "crop");
                    } catch (Exception ignored) {}
                    showWallpaperEditor(a, scope, spec);
                });
            }
            grid.addView(iv);
        }
        return grid;
    }

    static void deleteCustomWallpaper(MainActivity a, String mediaId) {
        try {
            JSONArray customs = customWallpapers(a);
            JSONArray kept = new JSONArray();
            for (int i = 0; i < customs.length(); i++) {
                JSONObject o = customs.optJSONObject(i);
                if (o != null && !mediaId.equals(o.optString("mediaId"))) kept.put(o);
            }
            a.store.settings().put("customWallpapers", kept);
            JSONObject g = globalWallpaperSpec(a);
            if (mediaId.equals(g.optString("mediaId"))) {
                a.store.settings().remove("globalWallpaper");
            }
            JSONArray chats = a.store.chats();
            for (int i = 0; i < chats.length(); i++) {
                JSONObject c = chats.optJSONObject(i);
                if (c == null) continue;
                JSONObject spec = c.optJSONObject("wallpaperSpec");
                if (spec != null && mediaId.equals(spec.optString("mediaId"))) {
                    JSONObject inherit = new JSONObject();
                    inherit.put("mode", "inherit");
                    c.put("wallpaperSpec", inherit);
                }
            }
            a.store.deleteMedia(mediaId);
            wallpaperCache.clear();
            a.store.save();
            a.toast("已删除这张壁纸");
            a.refresh();
        } catch (Exception ignored) {}
    }

    /** Called after the user picks a photo from album/system picker. */
    static void onWallpaperPicked(MainActivity a, String scope, Uri uri, String name) {
        a.pendingWallpaperScope = null;
        a.toast("正在处理壁纸…");
        new Thread(() -> {
            try {
                byte[] raw;
                try (InputStream in = a.getContentResolver().openInputStream(uri)) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    raw = out.toByteArray();
                }
                byte[] bytes = a.compressWallpaper(raw);
                if (bytes == null) {
                    a.ui.post(() -> a.toast("这张照片读不出来，换一张试试"));
                    return;
                }
                String mediaId = a.store.putMedia(bytes);
                String label = name == null || name.isEmpty() ? "我的照片" : name;
                JSONObject entry = new JSONObject();
                entry.put("mediaId", mediaId);
                entry.put("name", label);
                entry.put("ts", System.currentTimeMillis());
                JSONArray customs = customWallpapers(a);
                // Newest first.
                JSONArray reordered = new JSONArray();
                reordered.put(entry);
                for (int i = 0; i < customs.length(); i++) reordered.put(customs.opt(i));
                a.store.settings().put("customWallpapers", reordered);
                a.store.save();
                JSONObject spec = new JSONObject();
                spec.put("kind", "custom");
                spec.put("mediaId", mediaId);
                spec.put("name", label);
                spec.put("blur", 6);
                spec.put("dim", 35);
                spec.put("fit", "crop");
                a.ui.post(() -> showWallpaperEditor(a, scope, spec));
            } catch (Exception e) {
                a.ui.post(() -> a.toast("添加壁纸失败：" + e.getMessage()));
            }
        }).start();
    }

    /** Preview + blur/dim/fit editor, apply to global or this chat. */
    static void showWallpaperEditor(MainActivity a, String scope, JSONObject specIn) {
        JSONObject spec = new JSONObject();
        try {
            java.util.Iterator<String> keys = specIn.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                spec.put(k, specIn.opt(k));
            }
        } catch (Exception ignored) {}

        LinearLayout root = a.col();
        a.pad(root, 16, 10, 16, 10);

        FrameLayout preview = new FrameLayout(a);
        preview.setBackground(a.backdropDrawable());
        preview.setClipToOutline(true);
        preview.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), a.dp(22));
            }
        });
        ImageView iv = new ImageView(a);
        preview.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View dimOverlay = new View(a);
        preview.addView(dimOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Sample bubbles so readability is obvious while adjusting.
        LinearLayout samples = a.col();
        a.pad(samples, 14, 16, 14, 16);
        TextView other = a.tv("这张壁纸好看吗？", 14, MainActivity.TEXT, false);
        other.setBackground(a.rounded(MainActivity.BUBBLE_OTHER, 18));
        a.pad(other, 12, 8, 12, 8);
        LinearLayout otherWrap = a.row();
        otherWrap.addView(other);
        samples.addView(otherWrap);
        samples.addView(a.spacer(8));
        TextView mine = a.tv("液态玻璃，牛逼！", 14, MainActivity.TEXT, false);
        mine.setBackground(a.rounded(MainActivity.BUBBLE_ME, 18));
        a.pad(mine, 12, 8, 12, 8);
        LinearLayout mineWrap = a.row();
        mineWrap.setGravity(Gravity.END);
        mineWrap.addView(mine);
        samples.addView(mineWrap);
        preview.addView(samples, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL));
        root.addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, a.dp(340)));

        Runnable applyPreview = () -> {
            String fit = spec.optString("fit", "crop");
            iv.setScaleType("fit".equals(fit) ? ImageView.ScaleType.FIT_CENTER
                    : "stretch".equals(fit) ? ImageView.ScaleType.FIT_XY
                    : ImageView.ScaleType.CENTER_CROP);
            int dim = spec.optInt("dim", 35);
            dimOverlay.setBackgroundColor(Color.argb((int) (dim / 100f * 255), 6, 14, 38));
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                int blur = spec.optInt("blur", 0);
                if (blur > 0) {
                    iv.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                            blur * 1.6f, blur * 1.6f, android.graphics.Shader.TileMode.CLAMP));
                } else {
                    iv.setRenderEffect(null);
                }
            }
        };
        new Thread(() -> {
            Bitmap bmp = loadWallpaperBitmap(a, spec, 2);
            if (bmp != null) a.ui.post(() -> { iv.setImageBitmap(bmp); applyPreview.run(); });
        }).start();
        applyPreview.run();

        root.addView(a.spacer(12));
        TextView blurLabel = a.tv("模糊（毛玻璃）：" + spec.optInt("blur", 0), 13.5f,
                MainActivity.TEXT, false);
        root.addView(blurLabel);
        SeekBar blurBar = new SeekBar(a);
        blurBar.setMax(25);
        blurBar.setProgress(spec.optInt("blur", 0));
        blurBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                try { spec.put("blur", p); } catch (Exception ignored) {}
                blurLabel.setText("模糊（毛玻璃）：" + p);
                applyPreview.run();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        root.addView(blurBar);
        TextView dimLabel = a.tv("压暗（保证文字看得清）：" + spec.optInt("dim", 35) + "%",
                13.5f, MainActivity.TEXT, false);
        root.addView(dimLabel);
        SeekBar dimBar = new SeekBar(a);
        dimBar.setMax(80);
        dimBar.setProgress(spec.optInt("dim", 35));
        dimBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                try { spec.put("dim", p); } catch (Exception ignored) {}
                dimLabel.setText("压暗（保证文字看得清）：" + p + "%");
                applyPreview.run();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        root.addView(dimBar);

        LinearLayout fitRow = a.row();
        String[][] fits = {{"crop", "填充裁剪"}, {"fit", "完整显示"}, {"stretch", "拉伸"}};
        Button[] fitBtns = new Button[fits.length];
        for (int i = 0; i < fits.length; i++) {
            final String fitKey = fits[i][0];
            Button b = a.btn(fits[i][1],
                    fitKey.equals(spec.optString("fit", "crop"))
                            ? MainActivity.GOLD : MainActivity.CARD,
                    fitKey.equals(spec.optString("fit", "crop"))
                            ? Color.parseColor("#1A1405") : MainActivity.TEXT);
            fitBtns[i] = b;
            b.setOnClickListener(v -> {
                try { spec.put("fit", fitKey); } catch (Exception ignored) {}
                for (int j = 0; j < fits.length; j++) {
                    boolean active = fits[j][0].equals(fitKey);
                    fitBtns[j].setBackground(a.rounded(
                            active ? MainActivity.GOLD : MainActivity.CARD, 16));
                    fitBtns[j].setTextColor(active
                            ? Color.parseColor("#1A1405") : MainActivity.TEXT);
                }
                applyPreview.run();
            });
            fitRow.addView(b);
        }
        root.addView(fitRow);

        boolean global = "global".equals(scope);
        AlertDialog.Builder builder = new AlertDialog.Builder(a)
                .setTitle("壁纸预览")
                .setView(root)
                .setNegativeButton("取消", null);
        if (global) {
            builder.setPositiveButton("设为全局壁纸", (d, w) -> {
                saveWallpaperSpec(a, "global", spec);
                a.toast("已设为全局聊天壁纸");
            });
        } else {
            builder.setPositiveButton("仅这个聊天", (d, w) -> {
                try { spec.put("mode", spec.optString("kind")); } catch (Exception ignored) {}
                saveWallpaperSpec(a, scope, spec);
                a.toast("已设为这个聊天的壁纸");
            });
            builder.setNeutralButton("设为全局", (d, w) -> {
                JSONObject g = new JSONObject();
                try {
                    java.util.Iterator<String> keys = spec.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        if (!"mode".equals(k)) g.put(k, spec.opt(k));
                    }
                } catch (Exception ignored) {}
                saveWallpaperSpec(a, "global", g);
                a.toast("已设为全局聊天壁纸");
            });
        }
        builder.show();
    }

    static Bitmap loadWallpaperBitmap(MainActivity a, JSONObject spec, int sample) {
        try {
            if ("custom".equals(spec.optString("kind"))) {
                byte[] bytes = a.store.getMedia(spec.optString("mediaId"));
                if (bytes == null) return null;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            }
            return assetBitmap(a, "wallpapers/" + spec.optString("name"), sample);
        } catch (Exception e) {
            return null;
        }
    }

    private static final java.util.Map<String, Bitmap> wallpaperCache =
            new java.util.HashMap<>();

    static void applyChatWallpaper(MainActivity a, JSONObject chat, LinearLayout root) {
        JSONObject spec = effectiveWallpaper(a, chat);
        if (spec == null) return; // default liquid-glass backdrop stays
        String cacheKey = spec.optString("kind") + "|" + spec.optString("name")
                + "|" + spec.optString("mediaId") + "|" + spec.optInt("blur");
        new Thread(() -> {
            Bitmap bmp;
            synchronized (wallpaperCache) { bmp = wallpaperCache.get(cacheKey); }
            if (bmp == null) {
                Bitmap raw = loadWallpaperBitmap(a, spec, 1);
                if (raw == null) return;
                bmp = LiquidGlass.frostBlur(raw, spec.optInt("blur", 0));
                synchronized (wallpaperCache) {
                    if (wallpaperCache.size() > 6) wallpaperCache.clear();
                    wallpaperCache.put(cacheKey, bmp);
                }
            }
            final Bitmap fb = bmp;
            a.ui.post(() -> root.setBackground(new LiquidGlass.WallpaperDrawable(
                    fb, spec.optString("fit", "crop"), spec.optInt("dim", 35))));
        }).start();
    }

    static MediaPlayer ringtonePlayer;

    static void showAssets(MainActivity a) {
        String[] items = {"全局聊天壁纸（可从相册添加）", "贴纸包", "铃声试听", "通知音试听", "吉祥物原图"};
        new AlertDialog.Builder(a).setTitle("壁纸与铃声")
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0: showWallpaperManager(a, "global"); break;
                        case 1: {
                            JSONObject saved = a.store.findChat("saved");
                            if (saved != null) showStickers(a, saved);
                            break;
                        }
                        case 2: showRingtones(a, "ringtones"); break;
                        case 3: showRingtones(a, "ringtones"); break;
                        case 4: showMascot(a); break;
                    }
                }).show();
    }

    static void showRingtones(MainActivity a, String dir) {
        String[] names = listAssets(a, dir);
        if (names.length == 0) { a.toast("铃声还没打包进来"); return; }
        new AlertDialog.Builder(a).setTitle("铃声（点按试听并设为来电铃声）")
                .setItems(names, (d, w) -> {
                    try {
                        if (ringtonePlayer != null) { ringtonePlayer.release(); ringtonePlayer = null; }
                        android.content.res.AssetFileDescriptor afd =
                                a.getAssets().openFd(dir + "/" + names[w]);
                        ringtonePlayer = new MediaPlayer();
                        ringtonePlayer.setDataSource(afd.getFileDescriptor(),
                                afd.getStartOffset(), afd.getLength());
                        ringtonePlayer.prepare();
                        ringtonePlayer.start();
                        a.store.settings().put("ringtone", names[w]);
                        a.store.save();
                        a.toast("已设为来电铃声：" + names[w]);
                    } catch (Exception e) {
                        a.toast("播放失败");
                    }
                }).show();
    }

    static void showMascot(MainActivity a) {
        Bitmap bmp = assetBitmap(a, "mascot/mascot_bear.png", 2);
        if (bmp == null) { a.toast("吉祥物原图还没打包进来"); return; }
        ImageView iv = new ImageView(a);
        iv.setImageBitmap(bmp);
        iv.setAdjustViewBounds(true);
        new AlertDialog.Builder(a).setTitle("大雄熊").setView(iv)
                .setPositiveButton("关闭", null).show();
    }

    static void showHelp(MainActivity a) {
        String[] files = {"getting-started.txt", "privacy.txt", "calls.txt",
                "vault.txt", "relays.txt", "faq.txt"};
        String[] titles = {"快速上手", "隐私说明", "通话说明", "密码库说明", "中继与翻墙", "常见问题"};
        new AlertDialog.Builder(a).setTitle("使用教程")
                .setItems(titles, (d, w) -> {
                    String text = readAssetText(a, "help/" + files[w]);
                    dialog(a, titles[w], text == null ? "教程文件还没打包进来。" : text);
                }).show();
    }

    static String readAssetText(MainActivity a, String path) {
        try (InputStream in = a.getAssets().open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- group calls / voice rooms ----------

    static void startGroupCall(MainActivity a, JSONObject chat, boolean video, boolean voiceRoom) {
        JSONArray members = chat.optJSONArray("members");
        int count = members == null ? 0 : members.length();
        if (count <= 1) { a.toast("群里还没有其他成员"); return; }
        if (count > 8) {
            a.toast("群通话网状连接最多 8 人，当前 " + count + " 人，前 8 人可加入");
        }
        Intent intent = new Intent(a, GroupCallActivity.class);
        intent.putExtra("chatId", chat.optString("id"));
        intent.putExtra("title", chat.optString("title"));
        intent.putExtra("video", video);
        intent.putExtra("voiceRoom", voiceRoom);
        a.startActivity(intent);
    }

    // ---------- Telegram / WeChat style additions ----------

    static void patPat(MainActivity a, JSONObject chat) {
        String who = "group".equals(chat.optString("type")) ? "群友" : chat.optString("title", "对方");
        a.sendText(chat, "👋 " + a.myName() + " 拍了拍 " + who, null);
        a.refresh();
    }

    static void startChain(MainActivity a, JSONObject chat) {
        if (!"group".equals(chat.optString("type"))) {
            a.toast("群接龙要在群聊里发起"); return;
        }
        promptText(a, "群接龙", "接龙主题，如：周六聚餐报名", "", topic -> {
            if (topic.isEmpty()) return;
            a.sendText(chat, "🧾 群接龙：" + topic + "\n1. " + a.myName()
                    + "\n（接龙的群友复制这条，往下加自己的名字再发出来）", null);
            a.refresh();
        });
    }

    static void promptSilentSend(MainActivity a, JSONObject chat) {
        promptText(a, "静默发送", "这条消息不会提醒对方（不响铃不弹窗）", "", text -> {
            if (text.isEmpty()) return;
            JSONObject m = a.newMessage(chat, "text", text, true);
            try { m.put("silent", true); } catch (Exception ignored) {}
            a.addMessage(chat, m);
            a.dispatch(chat, m);
            a.toast("已静默发送");
            a.refresh();
        });
    }

    static void voiceInput(MainActivity a, JSONObject chat) {
        if (!SpeechRecognizer.isRecognitionAvailable(a)) {
            dialog(a, "语音输入", "这台手机没有可用的语音识别服务。可以用输入框旁边的「语音」按钮发语音消息。");
            return;
        }
        startDictation(a, chat);
    }

    static void collectMessage(MainActivity a, JSONObject chat, JSONObject m) {
        JSONObject saved = a.store.findChat("saved");
        if (saved == null) { a.toast("收藏夹不存在"); return; }
        JSONObject copy = a.newMessage(saved, m.optString("kind", "text"),
                m.optString("body"), true);
        try {
            if (m.has("mediaId")) copy.put("mediaId", m.optString("mediaId"));
            if (m.has("fileName")) copy.put("fileName", m.optString("fileName"));
            copy.put("collectedFrom", chat.optString("title"));
        } catch (Exception ignored) {}
        a.addMessage(saved, copy);
        a.toast("已收藏到收藏夹");
    }

    static void multiSelect(MainActivity a, JSONObject chat, JSONObject anchor) {
        JSONArray all = a.store.messages();
        List<JSONObject> msgs = new ArrayList<>();
        for (int i = 0; i < all.length(); i++) {
            JSONObject m = all.optJSONObject(i);
            if (m != null && chat.optString("id").equals(m.optString("chatId"))
                    && !m.optBoolean("deleted")) msgs.add(m);
        }
        if (msgs.size() > 50) msgs = msgs.subList(msgs.size() - 50, msgs.size());
        String[] labels = new String[msgs.size()];
        boolean[] checked = new boolean[msgs.size()];
        for (int i = 0; i < msgs.size(); i++) {
            String b = a.lastMessageTextPreview(msgs.get(i));
            labels[i] = b.length() > 40 ? b.substring(0, 40) + "…" : b;
            checked[i] = msgs.get(i).optString("id").equals(anchor.optString("id"));
        }
        final List<JSONObject> fmsgs = msgs;
        new AlertDialog.Builder(a).setTitle("多选消息")
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("收藏选中", (d, w) -> {
                    int n = 0;
                    for (int i = 0; i < fmsgs.size(); i++)
                        if (checked[i]) { collectMessage(a, chat, fmsgs.get(i)); n++; }
                    a.toast("已收藏 " + n + " 条");
                })
                .setNeutralButton("复制选中", (d, w) -> {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < fmsgs.size(); i++)
                        if (checked[i]) sb.append(a.lastMessageTextPreview(fmsgs.get(i))).append("\n");
                    a.copyText("多选消息", sb.toString().trim());
                    a.toast("已复制");
                })
                .setNegativeButton("删除选中", (d, w) -> {
                    int n = 0;
                    for (int i = 0; i < fmsgs.size(); i++)
                        if (checked[i]) { a.deleteMessageNoTrace(fmsgs.get(i)); n++; }
                    a.store.save();
                    a.toast("已删除 " + n + " 条（不留痕）");
                    a.refresh();
                }).show();
    }

    static void scanEntry(MainActivity a) {
        a.startQrScan();
    }

    static void globalSearch(MainActivity a) {
        promptText(a, "搜一搜", "输入关键词，搜消息和动态", "", kw -> {
            if (kw.isEmpty()) return;
            StringBuilder sb = new StringBuilder();
            JSONArray all = a.store.messages();
            int n = 0;
            for (int i = all.length() - 1; i >= 0 && n < 30; i--) {
                JSONObject m = all.optJSONObject(i);
                if (m != null && m.optString("body").contains(kw)) {
                    JSONObject c = a.store.findChat(m.optString("chatId"));
                    sb.append("· [").append(c == null ? "聊天" : c.optString("title"))
                      .append("] ").append(m.optString("body")).append("\n");
                    n++;
                }
            }
            JSONArray moments = a.store.moments();
            for (int i = 0; i < moments.length() && n < 40; i++) {
                JSONObject m = moments.optJSONObject(i);
                if (m != null && m.optString("body").contains(kw)) {
                    sb.append("· [动态] ").append(m.optString("body")).append("\n"); n++;
                }
            }
            dialog(a, "搜一搜：" + kw, n == 0 ? "没搜到。聊天列表顶部的搜索框也能搜联系人和聊天。" : sb.toString());
        });
    }

    static void videoFeed(MainActivity a) {
        JSONArray moments = a.store.moments();
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (int i = moments.length() - 1; i >= 0 && n < 30; i--) {
            JSONObject m = moments.optJSONObject(i);
            if (m != null && !m.optString("mediaId").isEmpty()) {
                sb.append("· ").append(m.optString("authorName", "好友")).append("：")
                  .append(m.optString("body", "分享了图片/视频")).append("\n"); n++;
            }
        }
        dialog(a, "视频号", n == 0
                ? "还没有好友分享视频。雄聊没有中心化推荐流，视频号只显示好友动态里的视频和图片，去「动态」页就能看和发布。"
                : sb.toString() + "\n去「动态」页可以播放和评论。");
    }

    static void nearbyPeople(MainActivity a) {
        dialog(a, "摇一摇 / 附近的人",
                "为了隐私，雄聊不上传你的位置，也没有陌生人匹配。\n\n"
                + "「附近的人」只发现和你连同一个 Wi-Fi 的雄聊用户：在「联系人」页下拉就能看到局域网发现的用户，点一下即可添加。\n\n"
                + "不在同一 Wi-Fi 的人，用手机号、@用户名或邀请码添加。");
    }
}
