package com.xiongliao.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Telegram feature port (no server, no payment): Stories, spoiler/format/
 *  effects, quiz polls, group permissions, channel stats, auto-delete,
 *  chat export, privacy/data/call settings, identity card, sessions,
 *  blocked list, two-step verification status, night schedule. */
public final class TgFeatures {
    private TgFeatures() {}

    // ---------- pure logic (headless-tested) ----------
    public static boolean storyAlive(long ts, long now) { return now - ts < 24L * 3600_000L; }
    public static boolean hasSpoiler(String s) { return s != null && s.contains("||") && s.indexOf("||", s.indexOf("||") + 2) > 0; }
    public static String maskSpoiler(String s) {
        if (s == null) return "";
        return s.replaceAll("\\|\\|(.+?)\\|\\|", "▓▓▓▓▓▓");
    }
    public static String stripFormat(String s) {
        if (s == null) return "";
        return s.replaceAll("\\|\\|", "").replaceAll("\\*\\*(.+?)\\*\\*", "$1")
                .replaceAll("~~(.+?)~~", "$1").replaceAll("`(.+?)`", "$1")
                .replaceAll("__(.+?)__", "$1").replaceAll("\\*(.+?)\\*", "$1");
    }
    public static boolean autoDeleteDue(long msgTs, int days, long now) {
        return days > 0 && now - msgTs > days * 86400_000L;
    }
    public static boolean isNight(int hour, int start, int end) {
        if (start == end) return false;
        if (start < end) return hour >= start && hour < end;
        return hour >= start || hour < end;
    }
    public static String fmtBytes(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(java.util.Locale.US, "%.1f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0);
        return String.format(java.util.Locale.US, "%.2f GB", b / 1073741824.0);
    }

    // ---------- settings rows ----------
    static void addSettingsRows(MainActivity a, LinearLayout list) {
        Extras.row(a, list, "Stories 限时动态", "发一条 24 小时后消失的动态，好友可见", v -> showStories(a));
        Extras.row(a, list, "隐私与安全", "最后上线 / 头像可见 / 转发来源 / 通话隐私", v -> showPrivacy(a));
        Extras.row(a, list, "数据与存储", "存储占用、自动下载、缓存清理", v -> showDataStorage(a));
        Extras.row(a, list, "通话设置", "默认扬声器、省流量、来电提醒", v -> showCallSettings(a));
        Extras.row(a, list, "夜间模式定时", "设定夜间时段（雄聊本身是深色液态玻璃）", v -> showNight(a));
        Extras.row(a, list, "我的身份卡", "昵称、@用户名、指纹、邀请码一键分享", v -> showIdentityCard(a));
        Extras.row(a, list, "活跃会话", "本机与桌面同步会话（无服务器）", v -> showSessions(a));
        Extras.row(a, list, "黑名单", "已拉黑的人，可解除", v -> showBlocked(a));
        Extras.row(a, list, "两步验证", "账号密码 + 恢复码双重保护", v -> showTwoStep(a));
    }

    private static Switch toggleRow(MainActivity a, LinearLayout box, String title, String sub,
                                    String key, boolean def) {
        LinearLayout r = a.row(); a.pad(r, 4, 8, 4, 8);
        LinearLayout mid = a.col(); mid.setLayoutParams(a.lpWeight());
        mid.addView(a.tv(title, 15, MainActivity.TEXT, true));
        if (sub != null) mid.addView(a.tv(sub, 12, MainActivity.MUTED, false));
        r.addView(mid);
        Switch sw = new Switch(a);
        sw.setChecked(a.store.settings().optBoolean(key, def));
        sw.setOnCheckedChangeListener((b, on) -> {
            try { a.store.settings().put(key, on); } catch (Exception ignored) {}
            a.store.save();
        });
        r.addView(sw); box.addView(r);
        return sw;
    }

    private static AlertDialog.Builder scrollDialog(MainActivity a, String title, LinearLayout box) {
        ScrollView sv = new ScrollView(a); sv.addView(box);
        return new AlertDialog.Builder(a).setTitle(title).setView(sv)
                .setNegativeButton("关闭", null);
    }
    private static LinearLayout box(MainActivity a) {
        LinearLayout b = a.col(); a.pad(b, 20, 8, 20, 12); return b;
    }

    // ---------- Stories ----------
    static void showStories(MainActivity a) {
        JSONArray stories = Extras.arr(a, "stories");
        long now = System.currentTimeMillis();
        for (int i = stories.length() - 1; i >= 0; i--) {
            JSONObject s = stories.optJSONObject(i);
            if (s == null || !storyAlive(s.optLong("ts"), now)) stories.remove(i);
        }
        a.store.save();
        LinearLayout b = box(a);
        b.addView(a.tv("Stories 24 小时后自动消失，只加密发给好友，中继看不到内容。", 12.5f, MainActivity.MUTED, false));
        Button post = a.goldBtn("发布 Story");
        post.setOnClickListener(v -> Extras.promptText(a, "发布 Story", "这一刻想说什么…", "", text -> {
            if (text.isEmpty()) { a.toast("先写点内容"); return; }
            try {
                JSONObject s = new JSONObject();
                s.put("id", Store.newId()); s.put("authorPub", a.myPub());
                s.put("authorName", a.myName()); s.put("body", text); s.put("ts", System.currentTimeMillis());
                Extras.arr(a, "stories").put(s); a.store.save();
                JSONObject p = new JSONObject();
                p.put("type", "story"); p.put("storyId", s.optString("id"));
                p.put("body", text); p.put("ts", s.optLong("ts"));
                JSONArray contacts = a.store.contacts();
                new Thread(() -> {
                    for (int i = 0; i < contacts.length(); i++) {
                        JSONObject c = contacts.optJSONObject(i);
                        if (c != null) try { Signaling.sendPayload(a, c.optString("pub"), p); }
                        catch (Exception ignored) {}
                    }
                }).start();
                a.toast("Story 已发布，24 小时后消失");
            } catch (Exception e) { a.toast("发布失败"); }
        }));
        b.addView(post); b.addView(a.spacer(10));
        if (stories.length() == 0) b.addView(a.tv("还没有 Story。", 14, MainActivity.MUTED, false));
        for (int i = stories.length() - 1; i >= 0; i--) {
            JSONObject s = stories.optJSONObject(i);
            if (s == null) continue;
            long leftH = Math.max(0, (24L * 3600_000L - (now - s.optLong("ts"))) / 3600_000L);
            b.addView(a.tv(s.optString("authorName", "好友") + " · 还剩约 " + leftH + " 小时", 12, MainActivity.GOLD, true));
            b.addView(a.tv(s.optString("body"), 15, MainActivity.TEXT, false));
            b.addView(a.spacer(8));
        }
        scrollDialog(a, "Stories 限时动态", b).show();
    }

    static boolean handleStory(MainActivity a, JSONObject p, String senderPub, String senderName) {
        try {
            JSONArray stories = Extras.arr(a, "stories");
            for (int i = 0; i < stories.length(); i++)
                if (p.optString("storyId").equals(stories.optJSONObject(i).optString("id"))) return true;
            JSONObject s = new JSONObject();
            s.put("id", p.optString("storyId")); s.put("authorPub", senderPub);
            s.put("authorName", senderName); s.put("body", p.optString("body"));
            s.put("ts", p.optLong("ts", System.currentTimeMillis()));
            stories.put(s); a.store.save(); a.refresh();
        } catch (Exception ignored) {}
        return true;
    }

    // ---------- privacy / data / call / night ----------
    static void showPrivacy(MainActivity a) {
        LinearLayout b = box(a);
        toggleRow(a, b, "显示最后上线", "关：别人看不到你最后上线", "lastSeen", false);
        toggleRow(a, b, "显示在线状态", "关：不暴露是否在线", "onlineStatus", false);
        toggleRow(a, b, "头像对所有人可见", "关：只有好友能看到头像", "avatarPublic", true);
        toggleRow(a, b, "转发时带来源", "关：转发消息不显示原发送者", "forwardSource", true);
        toggleRow(a, b, "手机号可见", "关：资料里不显示手机号", "phoneVisible", false);
        toggleRow(a, b, "允许陌生人来电", "关：只有好友能打语音/视频", "callsFromAnyone", false);
        toggleRow(a, b, "已读回执", "关：对方不知道你读了没有", "readReceipts", false);
        b.addView(a.tv("说明：雄聊没有中心服务器，隐私开关控制本机是否发送/展示这些信息；已发出的旧名片可能保留到过期。", 12, MainActivity.MUTED, false));
        scrollDialog(a, "隐私与安全", b).show();
    }

    static void showDataStorage(MainActivity a) {
        LinearLayout b = box(a);
        long mediaBytes = 0; int mediaCount = 0;
        JSONArray msgs = a.store.messages();
        for (int i = 0; i < msgs.length(); i++) {
            JSONObject m = msgs.optJSONObject(i);
            if (m != null && m.optLong("fileSize") > 0) { mediaBytes += m.optLong("fileSize"); mediaCount++; }
        }
        long cache = dirSize(a.getCacheDir());
        b.addView(a.tv("聊天消息：" + msgs.length() + " 条\n媒体文件：" + mediaCount + " 个，约 " + fmtBytes(mediaBytes)
                + "\n缓存：" + fmtBytes(cache) + "\n联系人：" + a.store.contacts().length()
                + " · 聊天：" + a.store.chats().length(), 14, MainActivity.TEXT, false));
        toggleRow(a, b, "自动下载照片", "关：点开才下载，省流量", "autoDlPhoto", true);
        toggleRow(a, b, "自动下载视频/文件", "关：大文件手动下载", "autoDlFile", false);
        toggleRow(a, b, "省流量模式", "通话和媒体降低码率", "dataSaver", false);
        Button clear = a.ghostBtn("清理缓存");
        clear.setOnClickListener(v -> { deleteDir(a.getCacheDir()); a.toast("缓存已清理"); });
        b.addView(clear);
        scrollDialog(a, "数据与存储", b).show();
    }
    private static long dirSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long s = 0; File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) s += dirSize(k);
        return s;
    }
    private static void deleteDir(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) { if (k.isDirectory()) deleteDir(k); else k.delete(); }
    }

    static void showCallSettings(MainActivity a) {
        LinearLayout b = box(a);
        toggleRow(a, b, "接通默认扬声器", "语音通话默认外放", "callSpeakerDefault", false);
        toggleRow(a, b, "通话省流量", "降低视频码率，弱网更稳", "callDataSaver", false);
        toggleRow(a, b, "来电全屏提醒", "锁屏时全屏显示来电", "callFullScreen", true);
        toggleRow(a, b, "通话震动提醒", null, "callVibrate", true);
        b.addView(a.tv("设置下次通话生效。群通话为点对点网状连接，严格网络下建议开翻墙。", 12, MainActivity.MUTED, false));
        scrollDialog(a, "通话设置", b).show();
    }

    static void showNight(MainActivity a) {
        LinearLayout b = box(a);
        int start = a.store.settings().optInt("nightStart", 22);
        int end = a.store.settings().optInt("nightEnd", 7);
        toggleRow(a, b, "夜间模式定时", "到点自动降低亮度感（深色主题）", "nightSchedule", false);
        b.addView(a.tv("当前时段：" + start + ":00 – " + end + ":00", 14, MainActivity.TEXT, false));
        Button set = a.ghostBtn("设置时段");
        set.setOnClickListener(v -> {
            String[] opts = {"22:00 – 7:00", "23:00 – 6:00", "21:00 – 8:00", "0:00 – 6:00"};
            int[][] se = {{22,7},{23,6},{21,8},{0,6}};
            new AlertDialog.Builder(a).setTitle("夜间时段").setItems(opts, (d, w) -> {
                try {
                    a.store.settings().put("nightStart", se[w][0]);
                    a.store.settings().put("nightEnd", se[w][1]);
                    a.store.settings().put("nightSchedule", true);
                } catch (Exception ignored) {}
                a.store.save(); a.toast("夜间时段已设为 " + opts[w]);
            }).show();
        });
        b.addView(set);
        scrollDialog(a, "夜间模式定时", b).show();
    }

    // ---------- identity / sessions / blocked / two-step ----------
    static void showIdentityCard(MainActivity a) {
        JSONObject id = a.store.identity();
        String handle = id == null ? "" : id.optString("handle", "");
        String card = "雄聊身份卡\n昵称：" + a.myName()
                + (handle.isEmpty() ? "" : "\n@用户名：@" + handle + "\n链接：https://xl.xingqiba888.top/@" + handle)
                + "\n指纹：" + Crypto.fingerprint(a.myPub())
                + "\n邀请码：" + a.inviteCode();
        new AlertDialog.Builder(a).setTitle("我的身份卡").setMessage(card)
                .setPositiveButton("复制", (d, w) -> a.copyText("身份卡", card))
                .setNeutralButton("分享", (d, w) -> shareText(a, card))
                .setNegativeButton("关闭", null).show();
    }

    static void showSessions(MainActivity a) {
        LinearLayout b = box(a);
        b.addView(a.tv("本机（当前设备）· 正在使用", 15, MainActivity.TEXT, true));
        b.addView(a.tv("雄聊没有中心服务器，会话不在云端。桌面端通过加密同步连接，"
                + "在本机退出登录或改密码后，旧同步会话即失效。", 13, MainActivity.MUTED, false));
        Button term = a.ghostBtn("终止其他同步会话");
        term.setOnClickListener(v -> {
            try { a.store.settings().put("syncEpoch", System.currentTimeMillis()); } catch (Exception ignored) {}
            a.store.save(); a.toast("已终止其他同步会话（本机不受影响）");
        });
        b.addView(term);
        scrollDialog(a, "活跃会话", b).show();
    }

    static void showBlocked(MainActivity a) {
        JSONArray blocked = a.store.root.optJSONArray("blockedPubs");
        LinearLayout b = box(a);
        if (blocked == null || blocked.length() == 0) {
            b.addView(a.tv("黑名单是空的。长按对方消息 → 举报/拉黑即可拉黑。", 14, MainActivity.MUTED, false));
        } else {
            for (int i = 0; i < blocked.length(); i++) {
                final int idx = i; String pub = blocked.optString(i);
                JSONObject c = a.store.findContact(pub);
                String name = c == null ? "未知用户" : c.optString("name", "未知用户");
                LinearLayout r = a.row(); a.pad(r, 4, 8, 4, 8);
                TextView t = a.tv(name, 15, MainActivity.TEXT, true);
                t.setLayoutParams(a.lpWeight()); r.addView(t);
                Button un = a.ghostBtn("解除");
                un.setOnClickListener(v -> {
                    JSONArray bl = a.store.root.optJSONArray("blockedPubs");
                    if (bl != null && idx < bl.length()) bl.remove(idx);
                    a.store.save(); a.toast("已解除拉黑"); showBlocked(a);
                });
                r.addView(un); b.addView(r);
            }
        }
        scrollDialog(a, "黑名单", b).show();
    }

    static void showTwoStep(MainActivity a) {
        LinearLayout b = box(a);
        b.addView(a.tv("两步验证已内置：第一步账号密码，第二步恢复码。"
                + "新设备登录需要密码；忘记密码要用恢复码找回，找回后自动生成新恢复码，旧的作废。"
                + "密码和恢复码都丢了，没有服务器能帮你找回，请存进密码库。", 14, MainActivity.TEXT, false));
        toggleRow(a, b, "新设备登录提醒", "本机记录登录尝试，异常时提醒", "loginAlerts", true);
        scrollDialog(a, "两步验证", b).show();
    }

    static void shareText(MainActivity a, String text) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain"); i.putExtra(Intent.EXTRA_TEXT, text);
        a.startActivity(Intent.createChooser(i, "分享"));
    }

    // ---------- chat menu: export / auto-delete / permissions / stats ----------
    static void addChatMenuItems(MainActivity a, JSONObject chat, List<String> items) {
        items.add("导出聊天记录");
        items.add("自动删除消息");
        items.add(chat.optBoolean("linkPreview", true) ? "关闭链接预览" : "开启链接预览");
        String type = chat.optString("type");
        if ("group".equals(type) || "channel".equals(type)) items.add("群权限设置");
        if ("channel".equals(type)) items.add("频道统计");
    }

    static boolean handleChatMenu(MainActivity a, JSONObject chat, String item) {
        switch (item) {
            case "导出聊天记录": exportChat(a, chat); return true;
            case "自动删除消息": promptAutoDelete(a, chat); return true;
            case "关闭链接预览": case "开启链接预览":
                try { chat.put("linkPreview", !chat.optBoolean("linkPreview", true)); }
                catch (Exception ignored) {}
                a.store.save(); a.refresh(); return true;
            case "群权限设置": showGroupPermissions(a, chat); return true;
            case "频道统计": showChannelStats(a, chat); return true;
        }
        return false;
    }

    static void exportChat(MainActivity a, JSONObject chat) {
        StringBuilder sb = new StringBuilder();
        sb.append("雄聊聊天记录导出 · ").append(chat.optString("title")).append("\n\n");
        JSONArray msgs = a.store.messages();
        int n = 0;
        for (int i = 0; i < msgs.length(); i++) {
            JSONObject m = msgs.optJSONObject(i);
            if (m == null || !chat.optString("id").equals(m.optString("chatId"))) continue;
            sb.append(a.fmtTime(m.optLong("ts"))).append(" ")
              .append(m.optBoolean("mine") ? a.myName() : m.optString("senderName", "对方"))
              .append("：").append(stripFormat(m.optString("body"))).append("\n");
            n++;
        }
        String text = sb.toString();
        new AlertDialog.Builder(a).setTitle("导出聊天记录（" + n + " 条）")
                .setMessage(text.length() > 3000 ? text.substring(0, 3000) + "\n…（复制/分享为全文）" : text)
                .setPositiveButton("复制全文", (d, w) -> a.copyText("聊天记录", text))
                .setNeutralButton("分享", (d, w) -> shareText(a, text))
                .setNegativeButton("关闭", null).show();
    }

    static void promptAutoDelete(MainActivity a, JSONObject chat) {
        String[] opts = {"关闭", "1 天后", "7 天后", "30 天后", "90 天后"};
        int[] days = {0, 1, 7, 30, 90};
        new AlertDialog.Builder(a).setTitle("自动删除消息（本机）")
                .setItems(opts, (d, w) -> {
                    try { chat.put("autoDeleteDays", days[w]); } catch (Exception ignored) {}
                    int purged = purgeAutoDelete(a, chat);
                    a.store.save(); a.refresh();
                    a.toast(days[w] == 0 ? "已关闭自动删除"
                            : "超过 " + days[w] + " 天的消息将自动删除" + (purged > 0 ? "，已清理 " + purged + " 条" : ""));
                }).show();
    }

    static int purgeAutoDelete(MainActivity a, JSONObject chat) {
        int days = chat.optInt("autoDeleteDays", 0);
        if (days <= 0) return 0;
        JSONArray msgs = a.store.messages(); int n = 0; long now = System.currentTimeMillis();
        for (int i = msgs.length() - 1; i >= 0; i--) {
            JSONObject m = msgs.optJSONObject(i);
            if (m != null && chat.optString("id").equals(m.optString("chatId"))
                    && autoDeleteDue(m.optLong("ts"), days, now)) { msgs.remove(i); n++; }
        }
        return n;
    }

    static void showGroupPermissions(MainActivity a, JSONObject chat) {
        boolean admin = Extras.isOwnerOrAdmin(a, chat);
        LinearLayout b = box(a);
        if (!admin) b.addView(a.tv("只有群主/管理员能改权限，你可以查看当前设置。", 13, MainActivity.MUTED, false));
        String[][] perms = {
            {"permSend", "成员可发消息"}, {"permMedia", "成员可发图片/文件"},
            {"permInvite", "成员可邀请新人"}, {"permPin", "成员可置顶消息"},
            {"permPoll", "成员可发起投票"}};
        for (String[] p : perms) {
            Switch sw = toggleRow(a, b, p[1], null, "tmp_" + p[0], true);
            sw.setChecked(chat.optBoolean(p[0], true));
            sw.setEnabled(admin);
            sw.setOnCheckedChangeListener((btn, on) -> {
                try { chat.put(p[0], on); } catch (Exception ignored) {}
                a.store.save();
                Extras.syncChatSetting(a, chat, p[0], on ? "1" : "0");
            });
        }
        scrollDialog(a, "群权限设置", b).show();
    }

    static void showChannelStats(MainActivity a, JSONObject chat) {
        JSONArray msgs = a.store.messages();
        int posts = 0, reactions = 0; long media = 0;
        for (int i = 0; i < msgs.length(); i++) {
            JSONObject m = msgs.optJSONObject(i);
            if (m == null || !chat.optString("id").equals(m.optString("chatId"))) continue;
            posts++; media += m.optLong("fileSize");
            JSONObject r = m.optJSONObject("reactions");
            if (r != null) { java.util.Iterator<String> k = r.keys();
                while (k.hasNext()) reactions += r.optInt(k.next()); }
        }
        JSONArray members = chat.optJSONArray("members");
        JSONArray comments = chat.optJSONArray("comments");
        String s = "频道：" + chat.optString("title")
                + "\n成员：" + (members == null ? 1 : members.length())
                + "\n帖子：" + posts + "\n表情回应：" + reactions
                + "\n评论：" + (comments == null ? 0 : comments.length())
                + "\n媒体流量约：" + fmtBytes(media)
                + "\n\n无服务器，统计为本机数据；订阅者数量以成员名单为准。";
        Extras.dialog(a, "频道统计", s);
    }

    // ---------- quiz / spoiler / format / effects ----------
    static void promptQuiz(MainActivity a, JSONObject chat) {
        LinearLayout b = box(a);
        EditText q = a.glassInput("测验问题", false); b.addView(q);
        EditText opts = a.glassInput("选项，每行一个", false); opts.setMinLines(3); b.addView(opts);
        EditText ans = a.glassInput("正确答案序号（从 1 开始）", false); b.addView(ans);
        EditText explain = a.glassInput("答案解析（可选）", false); b.addView(explain);
        new AlertDialog.Builder(a).setTitle("发起测验").setView(b)
                .setPositiveButton("发送", (d, w) -> {
                    JSONArray options = new JSONArray();
                    for (String line : opts.getText().toString().split("\n"))
                        if (!line.trim().isEmpty()) options.put(line.trim());
                    int answer;
                    try { answer = Integer.parseInt(ans.getText().toString().trim()) - 1; }
                    catch (Exception e) { answer = -1; }
                    if (q.getText().toString().trim().isEmpty() || options.length() < 2
                            || answer < 0 || answer >= options.length()) {
                        a.toast("问题、至少两个选项和正确序号不能为空"); return;
                    }
                    JSONObject m = a.newMessage(chat, "poll", "测验：" + q.getText().toString().trim(), true);
                    try {
                        m.put("pollOptions", options); m.put("votes", new JSONObject());
                        m.put("quizAnswer", answer);
                        m.put("quizExplain", explain.getText().toString().trim());
                    } catch (Exception ignored) {}
                    a.addMessage(chat, m); a.dispatch(chat, m); a.refresh();
                }).setNegativeButton("取消", null).show();
    }

    static void promptSpoiler(MainActivity a, JSONObject chat) {
        Extras.promptText(a, "剧透消息", "内容会被遮住，对方点开才看", "", text -> {
            if (text.isEmpty()) return;
            a.sendText(chat, "||" + text + "||", null); a.refresh();
        });
    }

    static void promptFormat(MainActivity a, JSONObject chat) {
        LinearLayout b = box(a);
        b.addView(a.tv("格式写法：**加粗**  *斜体*  `代码`  ~~删除线~~  __下划线__  ||剧透||", 12.5f, MainActivity.MUTED, false));
        EditText input = a.glassInput("输入带格式的文字", false); input.setMinLines(3); b.addView(input);
        new AlertDialog.Builder(a).setTitle("格式消息").setView(b)
                .setPositiveButton("发送", (d, w) -> {
                    String t = input.getText().toString().trim();
                    if (!t.isEmpty()) { a.sendText(chat, t, null); a.refresh(); }
                }).setNegativeButton("取消", null).show();
    }

    static void promptEffect(MainActivity a, JSONObject chat) {
        String[] effects = {"🎉 庆祝", "❤️ 爱心", "🔥 火焰", "🎆 烟花", "👏 鼓掌", "💯 满分"};
        new AlertDialog.Builder(a).setTitle("消息特效").setItems(effects, (d, w) -> {
            Extras.promptText(a, effects[w], "输入消息", "", text -> {
                if (text.isEmpty()) return;
                JSONObject m = a.newMessage(chat, "text", text, true);
                try { m.put("effect", effects[w]); } catch (Exception ignored) {}
                a.addMessage(chat, m); a.dispatch(chat, m); a.refresh();
            });
        }).show();
    }

    /** Render **bold** *italic* `code` ~~strike~~ __underline__ ||spoiler||. */
    static void applyFormatting(MainActivity a, TextView tv, JSONObject m) {
        String body = m.optString("body");
        boolean revealed = m.optBoolean("spoilerRevealed");
        String shown = hasSpoiler(body) && !revealed ? maskSpoiler(body) : body;
        SpannableString ss = new SpannableString(stripFormat(shown));
        // Re-parse original for span ranges on stripped text (simple sequential scan).
        try {
            String plain = stripFormat(shown);
            Matcher mt = Pattern.compile("\\*\\*(.+?)\\*\\*|~~(.+?)~~|`(.+?)`|__(.+?)__|\\*(.+?)\\*")
                    .matcher(shown);
            while (mt.find()) {
                String inner = null; int kind = -1;
                for (int g = 1; g <= 5; g++) if (mt.group(g) != null) { inner = mt.group(g); kind = g; }
                if (inner == null) continue;
                int start = plain.indexOf(inner);
                if (start < 0) continue;
                int end = start + inner.length();
                Object span = kind == 1 ? new StyleSpan(Typeface.BOLD)
                        : kind == 2 ? new StrikethroughSpan()
                        : kind == 3 ? new TypefaceSpan("monospace")
                        : kind == 4 ? new UnderlineSpan()
                        : new StyleSpan(Typeface.ITALIC);
                ss.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (kind == 3) ss.setSpan(new BackgroundColorSpan(Color.parseColor("#0A1128")),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        } catch (Exception ignored) {}
        tv.setText(ss);
        if (hasSpoiler(body)) {
            tv.setOnClickListener(v -> {
                try { m.put("spoilerRevealed", !revealed); } catch (Exception ignored) {}
                a.store.save(); a.refresh();
            });
        }
    }
}
