package com.xiongliao.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.CancellationSignal;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.content.ContentUris;
import android.media.MediaMetadataRetriever;
import android.util.Size;
import android.widget.MediaController;
import android.widget.VideoView;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 雄聊 v0.1 — decentralized, privacy-first messenger.
 * Register with phone/email/username + password (no verification codes),
 * or use a no-registration key identity. Public encrypted relays + Nostr
 * persistence + LAN direct. WebRTC voice/video calls. All UI programmatic.
 */
public class MainActivity extends Activity {

    // Palette: deep navy + bright blue + warm gold (大雄 bear icon direction)
    static final int BG = Color.parseColor("#0A1128");
    static final int BG2 = Color.parseColor("#0E1E42");
    static final int CARD = Color.parseColor("#13233F");
    static final int CARD2 = Color.parseColor("#1B3054");
    static int GOLD = Color.parseColor("#E3B341");
    static int GOLD_LIGHT = Color.parseColor("#F0CD7E");
    static final int BLUE = Color.parseColor("#3D8BFD");
    static final int TEXT = Color.parseColor("#EFF3FA");
    static final int MUTED = Color.parseColor("#93A5C2");
    static final int BUBBLE_ME = Color.parseColor("#2563B8");
    static final int BUBBLE_ME2 = Color.parseColor("#185AAD");
    static final int BUBBLE_OTHER = Color.parseColor("#1B3054");
    static final int DANGER = Color.parseColor("#E5534B");
    static final int GREEN = Color.parseColor("#3FB68B");

    Store store;
    final Handler ui = new Handler(Looper.getMainLooper());
    String currentTab = "chats";
    String currentChatId = null;
    String replyToId = null;
    String editingId = null;
    String draft = "";
    String searchQuery = "";
    boolean unlocked = false;
    boolean emojiOpen = false;
    boolean voiceMode = false;
    final Map<String, String[]> discovered = new HashMap<>(); // pub -> [name, ip]
    MediaRecorder recorder;
    File recordFile;
    long recordStart;
    MediaPlayer player;
    boolean transportsStarted = false;
    static final int REQ_FILE = 41;
    static final int REQ_IMAGE = 42;
    static final int REQ_AUDIO_PERM = 43;
    static final int REQ_NOTIF_PERM = 44;
    static final int REQ_ALBUM_PERM = 55;
    static final int REQ_SYSTEM_MEDIA = 57;
    static final int REQ_WALLPAPER_SYSTEM = 58;
    static final int REQ_AVATAR_PICK = 59;
    static final int REQ_AVATAR_CAMERA = 60;
    static final int REQ_QR_SCAN = 61;
    static final int REQ_CAMERA_PERM = 62;
    static final int REQ_STICKER_PICK = 63;
    static final int REQ_STICKER_CAMERA = 64;
    String pendingAvatarChatId = null;
    /** Wallpaper pick target: "global" or a chat id; null = normal attach. */
    String pendingWallpaperScope = null;
    String pendingAttachChatId = null;
    String folderFilter = "all";
    boolean chatSelectMode = false;
    final java.util.Set<String> selectedChatIds = new java.util.HashSet<>();
    long vaultUnlockedUntil = 0;
    int vaultFails = 0;
    long vaultLockoutUntil = 0;
    String pendingBackupMode = null; // export-all/import-all/export-vault/import-vault
    String pendingBackupPassword = null;
    String pendingMomentImageChat = null;
    static final int REQ_CREATE_DOC = 51;
    static final int REQ_OPEN_DOC = 52;
    static final int REQ_LOCATION_PERM = 53;
    static final int REQ_MOMENT_IMAGE = 54;
    final java.util.Map<String, JSONObject> chunkBuffer = new HashMap<>(); // fileId -> partial
    boolean registerMode = true;
    boolean pendingViewOnce = false;
    boolean decoyMode = false;
    boolean hiddenUnlocked = false;
    final java.util.Set<String> chatUnlockedIds = new java.util.HashSet<>();
    String registerType = "phone";
    static final java.util.List<String> STARTUP_LOG =
            java.util.Collections.synchronizedList(new ArrayList<>());
    boolean initDone = false;

    static void slog(String msg) {
        String line = new SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(new Date())
                + " " + msg;
        STARTUP_LOG.add(line);
        while (STARTUP_LOG.size() > 60) STARTUP_LOG.remove(0);
        android.util.Log.i("XiongLiao", line);
    }

    void showStartupLog() {
        StringBuilder sb = new StringBuilder();
        synchronized (STARTUP_LOG) {
            for (String l : STARTUP_LOG) sb.append(l).append("\n");
        }
        if (sb.length() == 0) sb.append("（暂无日志）");
        TextView tvLog = tv(sb.toString(), 12.5f, TEXT, false);
        tvLog.setTextIsSelectable(true);
        pad(tvLog, 20, 10, 20, 10);
        ScrollView sc = new ScrollView(this);
        sc.addView(tvLog);
        new AlertDialog.Builder(this).setTitle("启动日志（截图发给作者排查）")
                .setView(sc)
                .setPositiveButton("复制日志", (d, w) -> copyText("雄聊启动日志", sb.toString()))
                .setNegativeButton("关闭", null).show();
    }

    // ---------- lifecycle ----------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Screenshots allowed by default everywhere (bug reports).
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        installCrashLogger();
        slog("启动：先画界面，再后台初始化");
        showBootScreen("正在打开雄聊…");
        // Failsafe: whatever happens, never sit on the splash bear forever.
        ui.postDelayed(() -> {
            if (!initDone) {
                slog("初始化超过 8 秒未完成，显示日志与重试");
                showBootScreen("打开有点慢，可能是加密存储或网络卡住了。\n可以重试，或截图下面的日志发给作者。");
            }
        }, 8000);
        new Thread(() -> {
            Store loaded = null;
            String error = null;
            try {
                loaded = Store.get(this);
                slog("本地加密数据已载入");
            } catch (Throwable t) {
                error = String.valueOf(t);
                slog("载入本地数据失败：" + t);
            }
            final Store ready = loaded;
            final String err = error;
            ui.post(() -> finishInit(ready, err));
        }, "xl-init").start();
    }

    void installCrashLogger() {
        try {
            java.io.File crashFile = new java.io.File(getFilesDir(), "crash.log");
            if (crashFile.exists() && crashFile.length() > 0) {
                try {
                    String prev = new String(Store.readAll(crashFile), StandardCharsets.UTF_8);
                    slog("上次崩溃记录：" + prev.substring(0, Math.min(prev.length(), 500)));
                } catch (Exception ignored) {}
                crashFile.delete();
            }
            final Thread.UncaughtExceptionHandler prevHandler =
                    Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, ex) -> {
                try {
                    java.io.StringWriter sw = new java.io.StringWriter();
                    ex.printStackTrace(new java.io.PrintWriter(sw));
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(crashFile)) {
                        out.write((thread.getName() + ": " + sw).getBytes(StandardCharsets.UTF_8));
                    }
                } catch (Exception ignored) {}
                if (prevHandler != null) prevHandler.uncaughtException(thread, ex);
            });
        } catch (Throwable ignored) {}
    }

    /** Minimal first frame: proves the app is alive, shows progress/log. */
    void showBootScreen(String status) {
        try {
            LinearLayout root = col();
            root.setBackground(backdropDrawable());
            root.setGravity(Gravity.CENTER_HORIZONTAL);
            pad(root, 32, 90, 32, 32);
            root.addView(appIconView(84));
            root.addView(spacer(16));
            TextView t = tv("雄聊", 30, GOLD_LIGHT, true);
            t.setGravity(Gravity.CENTER);
            root.addView(t);
            root.addView(spacer(10));
            TextView st = tv(status, 14.5f, TEXT, false);
            st.setGravity(Gravity.CENTER);
            root.addView(st);
            root.addView(spacer(22));
            Button retry = goldBtn("重试打开");
            retry.setOnClickListener(v -> recreate());
            root.addView(retry);
            root.addView(spacer(10));
            Button logBtn = ghostBtn("查看启动日志");
            logBtn.setOnClickListener(v -> showStartupLog());
            root.addView(logBtn);
            setContentView(root);
        } catch (Throwable ignored) {}
    }

    void finishInit(Store loaded, String error) {
        if (loaded == null) {
            showBootScreen("本地数据打开失败：" + error + "\n请截图启动日志发给作者。");
            return;
        }
        store = loaded;
        initDone = true;
        try { Extras.applyProxy(this); } catch (Throwable t) { slog("代理设置失败：" + t); }
        try { applyTheme(); } catch (Throwable t) { slog("主题失败：" + t); }
        try { applyScreenshotSetting(); } catch (Throwable ignored) {}
        RelayService.listener = (bundle, source) -> ui.post(() -> processBundle(bundle, source));
        // Show the real UI FIRST; everything else is deferred and guarded
        // so a slow relay / inbox / service can never freeze entry.
        try {
            if (!store.hasIdentity()) {
                showOnboarding();
            } else if (bioUnlockEnabled() && !unlocked) {
                showBioLock();
            } else if (!store.settings().optString("pinHash", "").isEmpty() && !unlocked) {
                showLock();
            } else {
                unlocked = true;
                showMain();
            }
            slog("界面已打开");
        } catch (Throwable t) {
            slog("打开界面失败：" + t);
            showBootScreen("界面打开失败：" + t + "\n请截图启动日志发给作者。");
            return;
        }
        ui.postDelayed(() -> {
            try { ensureBuiltInChats(); } catch (Throwable t) { slog("内置聊天失败：" + t); }
            try { processInbox(); } catch (Throwable t) { slog("收件箱处理失败：" + t); }
            try { handleInviteIntent(getIntent()); } catch (Throwable t) { slog("邀请链接失败：" + t); }
            if (store.hasIdentity() && unlocked) {
                try { startTransports(); } catch (Throwable t) { slog("传输启动失败：" + t); }
            }
            try { startExpiryTimer(); } catch (Throwable ignored) {}
            maybeAskNotificationPermission();
        }, 350);
    }

    void maybeAskNotificationPermission() {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    && !store.settings().optBoolean("notifPermAsked", false)) {
                new AlertDialog.Builder(this)
                        .setTitle("允许通知？")
                        .setMessage("雄聊需要通知权限，才能在后台提醒你新消息和来电。不允许也能正常聊天，只是后台不会提醒。")
                        .setPositiveButton("允许", (d, w) -> {
                            try { store.settings().put("notifPermAsked", true); } catch (Exception ignored) {}
                            store.save();
                            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF_PERM);
                        })
                        .setNegativeButton("暂不", (d, w) -> {
                            try { store.settings().put("notifPermAsked", true); } catch (Exception ignored) {}
                            store.save();
                        })
                        .show();
            }
        } catch (Throwable t) { slog("通知权限询问失败：" + t); }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleInviteIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        RelayService.appInForeground = true;
        RelayService.listener = (bundle, source) -> ui.post(() -> processBundle(bundle, source));
        if (store != null && initDone) {
            ui.post(() -> {
                try { processInbox(); } catch (Throwable ignored) {}
                try { if (store.hasIdentity()) RelayService.start(this); }
                catch (Throwable ignored) {}
            });
        }
    }

    @Override
    protected void onPause() {
        RelayService.appInForeground = false;
        vaultUnlockedUntil = 0; // vault auto-locks when app backgrounds
        super.onPause();
    }

    void processInbox() {
        try {
            JSONArray inbox = store.inbox();
            if (inbox == null || inbox.length() == 0) return;
            java.util.List<String> bundles = new ArrayList<>();
            for (int i = 0; i < inbox.length(); i++) bundles.add(inbox.optString(i));
            while (inbox.length() > 0) inbox.remove(0);
            store.save();
            for (String b : bundles) processBundle(b, "inbox");
        } catch (Exception ignored) {}
    }

    void applyTheme() {
        try {
            String accent = store.settings().optString("accent", "gold");
            switch (accent) {
                case "blue": GOLD = Color.parseColor("#2E9BFF"); GOLD_LIGHT = Color.parseColor("#7CC4FF"); break;
                case "green": GOLD = Color.parseColor("#3FB68B"); GOLD_LIGHT = Color.parseColor("#7FE3BC"); break;
                case "purple": GOLD = Color.parseColor("#9B6BFF"); GOLD_LIGHT = Color.parseColor("#C4A6FF"); break;
                case "pink": GOLD = Color.parseColor("#FF6B9D"); GOLD_LIGHT = Color.parseColor("#FFA6C4"); break;
                default: GOLD = Color.parseColor("#F2C230"); GOLD_LIGHT = Color.parseColor("#FFD95E"); break;
            }
        } catch (Exception ignored) {}
    }

    float fontScale() {
        try { return (float) store.settings().optDouble("fontScale", 1.0); }
        catch (Exception e) { return 1f; }
    }

    long lastBackAt = 0;
    @Override
    public void onBackPressed() {
        if (currentChatId != null) {
            currentChatId = null;
            replyToId = null;
            editingId = null;
            emojiOpen = false;
            showMain();
        } else if (store != null && store.hasIdentity() && !"chats".equals(currentTab)) {
            currentTab = "chats";
            showMain();
        } else if (store != null && store.hasIdentity()) {
            long now = System.currentTimeMillis();
            if (now - lastBackAt < 2000) super.onBackPressed();
            else { lastBackAt = now; toast("再按一次退出雄聊"); }
        } else {
            super.onBackPressed();
        }
    }

    void applyScreenshotSetting() {
        // Default OFF: user must be able to screenshot (incl. bug reports).
        boolean protect = store != null && store.settings() != null
                && store.settings().optBoolean("screenshotChoiceV5", false)
                && store.settings().optBoolean("screenshotProtection", false);
        if (protect) {
            getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,
                    WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    void startExpiryTimer() {
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                purgeExpired();
                dispatchScheduled();
                Extras.checkReminders(MainActivity.this);
                ui.postDelayed(this, 15000);
            }
        }, 30000);
    }

    void purgeExpired() {
        long now = System.currentTimeMillis();
        JSONArray msgs = store.messages();
        boolean changed = false;
        for (int i = msgs.length() - 1; i >= 0; i--) {
            JSONObject m = msgs.optJSONObject(i);
            if (m != null && m.optLong("expiresAt", 0) > 0 && m.optLong("expiresAt") < now) {
                msgs.remove(i);
                changed = true;
            }
        }
        if (changed) {
            store.save();
            refresh();
        }
    }

    void ensureBuiltInChats() {
        if (store.findChat("saved") == null) {
            JSONObject c = new JSONObject();
            try {
                c.put("id", "saved");
                c.put("type", "saved");
                c.put("title", "收藏夹");
                c.put("createdAt", System.currentTimeMillis());
            } catch (Exception ignored) {}
            store.chats().put(c);
        }
        if (store.findChat("bot") == null) {
            JSONObject c = new JSONObject();
            try {
                c.put("id", "bot");
                c.put("type", "bot");
                c.put("title", "雄聊小助手");
                c.put("createdAt", System.currentTimeMillis());
            } catch (Exception ignored) {}
            store.chats().put(c);
        }
        store.save();
    }

    // ---------- identity helpers ----------

    String myName() {
        JSONObject id = store.identity();
        return id == null ? "我" : id.optString("name", "我");
    }

    String myPub() {
        JSONObject id = store.identity();
        return id == null ? "" : id.optString("pub", "");
    }

    PrivateKey myPriv() {
        try {
            return Crypto.privFromB64(store.identity().optString("priv"));
        } catch (Exception e) {
            return null;
        }
    }

    String inviteCode() {
        try {
            JSONObject o = new JSONObject();
            o.put("name", myName());
            o.put("pub", myPub());
            o.put("relays", store.settings().optJSONArray("relays"));
            return "XL1." + Crypto.b64url(o.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return "";
        }
    }

    // ---------- small UI helpers ----------

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 液态玻璃：分层半透明渐变 + 斜向光泽 + 镜面高光边 + 大圆角。 */
    Drawable rounded(int color, float radiusDp) {
        boolean panel = color == CARD || color == CARD2 || color == BG2
                || color == BUBBLE_OTHER || color == BUBBLE_ME;
        int top = lighten(color, panel ? 0.30f : 0.22f);
        int bottom = darken(color, 0.12f);
        if (panel) {
            top = Color.argb(215, Color.red(top), Color.green(top), Color.blue(top));
            int mid = Color.argb(232, Color.red(color), Color.green(color), Color.blue(color));
            bottom = Color.argb(238, Color.red(bottom), Color.green(bottom), Color.blue(bottom));
            return new LiquidGlass.GlassDrawable(dp((int) Math.max(radiusDp, 14)),
                    top, mid, bottom, Color.argb(52, 255, 255, 255), 0.5f);
        }
        return new LiquidGlass.GlassDrawable(dp((int) Math.max(radiusDp, 14)),
                top, color, bottom, Color.argb(44, 255, 255, 255), 0.4f);
    }

    Drawable roundedStroke(int color, int strokeColor, float radiusDp) {
        int top = lighten(color, 0.28f);
        int bottom = darken(color, 0.12f);
        return new LiquidGlass.GlassDrawable(dp((int) Math.max(radiusDp, 14)),
                Color.argb(205, Color.red(top), Color.green(top), Color.blue(top)),
                Color.argb(228, Color.red(color), Color.green(color), Color.blue(color)),
                Color.argb(240, Color.red(bottom), Color.green(bottom), Color.blue(bottom)),
                strokeColor, 0.8f);
    }

    static int lighten(int color, float f) {
        return Color.rgb(
                Math.min(255, (int) (Color.red(color) + (255 - Color.red(color)) * f)),
                Math.min(255, (int) (Color.green(color) + (255 - Color.green(color)) * f)),
                Math.min(255, (int) (Color.blue(color) + (255 - Color.blue(color)) * f)));
    }

    static int darken(int color, float f) {
        return Color.rgb(
                (int) (Color.red(color) * (1 - f)),
                (int) (Color.green(color) * (1 - f)),
                (int) (Color.blue(color) * (1 - f)));
    }

    /** Colorful glow backdrop so glass translucency reads well:
     *  deep navy -> bright blue glow -> warm accent glow + vignette. */
    Drawable backdropDrawable() {
        return new LiquidGlass.BackdropDrawable(GOLD);
    }

    /** Frosted glass panel: layered translucency, sheen, specular rim. */
    Drawable glassDrawable(float radiusDp) {
        return new LiquidGlass.GlassDrawable(dp((int) radiusDp),
                Color.argb(52, 210, 226, 248),
                Color.argb(34, 120, 155, 205),
                Color.argb(44, 30, 55, 100),
                Color.argb(64, 255, 255, 255), 0.55f);
    }

    /** Set content with a liquid-glass enter transition. */
    void setScreen(View v) {
        v.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(v);
        LiquidGlass.enterAnim(v);
    }

    /** Decorative blur on API 31+ (blurs the view itself; used for glow
     *  decorations only — true backdrop blur is not available pre-31 and
     *  is approximated with translucent gradients everywhere else). */
    void applyBlur(View v, float radius) {
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            try {
                v.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
            } catch (Exception ignored) {}
        }
    }

    /** Floating glass container: margins + glass bg + soft shadow. */
    void makeFloatingGlass(View v, int marginDp, float radiusDp) {
        v.setBackground(glassDrawable(radiusDp));
        v.setElevation(dp(10));
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp instanceof LinearLayout.LayoutParams) {
            ((LinearLayout.LayoutParams) lp).setMargins(dp(marginDp), dp(6), dp(marginDp), dp(marginDp));
        }
    }

    TextView tv(String text, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sizeSp * fontScale());
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        if (sizeSp >= 20) t.setLetterSpacing(0.01f);
        t.setLineSpacing(0, 1.28f);
        t.setIncludeFontPadding(false);
        return t;
    }

    Button btn(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(fg);
        b.setTextSize(15);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setLetterSpacing(0.01f);
        b.setAllCaps(false);
        android.graphics.drawable.StateListDrawable states =
                new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(darken(bg, 0.14f), 14));
        states.addState(new int[]{}, rounded(bg, 14));
        b.setBackground(states);
        b.setElevation(dp(1));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(0); b.setMinimumHeight(0);
        LiquidGlass.pressAnim(b);
        return b;
    }

    /** Circular glass icon button with a drawn stroke icon (no emoji). */
    View iconBtn(int kind, int color, Runnable action) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(rounded(CARD, 22));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(42), dp(42)));
        LiquidGlass.IconView iv = new LiquidGlass.IconView(this, kind, color);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(23), dp(23));
        lp.gravity = Gravity.CENTER;
        iv.setLayoutParams(lp);
        f.addView(iv);
        LiquidGlass.pressAnim(f);
        f.setOnClickListener(v -> action.run());
        return f;
    }

    Button goldBtn(String text) { return btn(text, GOLD, Color.parseColor("#1A1405")); }
    Button ghostBtn(String text) { return btn(text, CARD, TEXT); }

    LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    LinearLayout.LayoutParams lpWeight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    void pad(View v, int l, int t, int r, int b) {
        v.setPadding(dp(l), dp(t), dp(r), dp(b));
    }

    View spacer(int hDp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(hDp)));
        return v;
    }

    TextView avatar(String name, int sizeDp) {
        TextView t = new TextView(this);
        String initial = name == null || name.isEmpty() ? "雄" : name.substring(0, 1);
        t.setText(initial);
        t.setTextColor(Color.WHITE);
        t.setTextSize(sizeDp * 0.42f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        int[] palette = {Color.parseColor("#2F5FA3"), Color.parseColor("#3A6EA5"),
                Color.parseColor("#54677F"), Color.parseColor("#7A6428"),
                Color.parseColor("#33566E"), Color.parseColor("#4A5D8F")};
        int idx = Math.abs((name == null ? "" : name).hashCode()) % palette.length;
        d.setColors(new int[]{lighten(palette[idx], 0.35f), palette[idx],
                darken(palette[idx], 0.18f)});
        d.setOrientation(GradientDrawable.Orientation.TL_BR);
        d.setStroke(Math.max(1, dp(1) / 2), Color.argb(70, 255, 255, 255));
        t.setBackground(d);
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return t;
    }

    /** Circular avatar image if mediaId set, else letter avatar. */
    View avatarView(String name, int sizeDp, String mediaId) {
        if (mediaId != null && !mediaId.isEmpty()) {
            byte[] bytes = store.getMedia(mediaId);
            if (bytes != null) {
                Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (bmp != null) {
                    ImageView iv = new ImageView(this);
                    iv.setImageBitmap(bmp);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
                    iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
                        @Override public void getOutline(View view, android.graphics.Outline outline) {
                            outline.setOval(0, 0, view.getWidth(), view.getHeight());
                        }
                    });
                    iv.setClipToOutline(true);
                    return iv;
                }
            }
        }
        return avatar(name, sizeDp);
    }

    String myAvatarMediaId() {
        JSONObject id = store.identity();
        return id == null ? "" : id.optString("avatarMediaId", "");
    }

    String myAvatarB64() {
        JSONObject id = store.identity();
        return id == null ? "" : id.optString("avatarB64", "");
    }

    void applyPeerAvatar(JSONObject contact, String avatarB64) {
        try {
            if (contact == null || avatarB64 == null || avatarB64.isEmpty()) return;
            String mediaId = store.putMedia(Crypto.unb64(avatarB64));
            contact.put("avatarMediaId", mediaId);
            JSONObject chat = store.dmChatFor(contact.optString("pub"));
            if (chat != null) chat.put("avatarMediaId", mediaId);
            store.save();
        } catch (Exception ignored) {}
    }

    /** Set avatar for self (chat==null) or a group/channel chat. */
    void promptAvatar(JSONObject chat) {
        pendingAvatarChatId = chat == null ? "" : chat.optString("id");
        String[] items = {"从相册选择", "拍照", "移除头像（恢复默认）"};
        new AlertDialog.Builder(this)
                .setTitle(chat == null ? "设置我的头像" : "设置群/频道头像")
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                        i.setType("image/*");
                        try { startActivityForResult(i, REQ_AVATAR_PICK); }
                        catch (Exception e) { toast("打不开相册"); }
                    } else if (which == 1) {
                        Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                        try { startActivityForResult(i, REQ_AVATAR_CAMERA); }
                        catch (Exception e) { toast("打不开相机"); }
                    } else {
                        try {
                            if (chat == null) {
                                store.identity().put("avatarMediaId", "");
                                store.identity().put("avatarB64", "");
                            } else {
                                chat.put("avatarMediaId", "");
                            }
                        } catch (Exception ignored) {}
                        store.save();
                        if (chat == null) republishDiscoveryCard(false);
                        toast("已移除头像");
                        refresh();
                    }
                }).show();
    }

    void previewAndSaveAvatar(Bitmap src) {
        if (src == null) { toast("读不到这张图片"); return; }
        int side = Math.min(src.getWidth(), src.getHeight());
        Bitmap square = Bitmap.createBitmap(src, (src.getWidth() - side) / 2,
                (src.getHeight() - side) / 2, side, side);
        Bitmap scaled = Bitmap.createScaledBitmap(square, 256, 256, true);
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(scaled);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(180), dp(180)));
        LinearLayout box = col();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        pad(box, 20, 12, 20, 4);
        box.addView(iv);
        box.addView(tv("已自动裁成正方形，头像会显示为圆形", 12.5f, MUTED, false));
        new AlertDialog.Builder(this).setTitle("头像预览").setView(box)
                .setPositiveButton("用这张", (d, w) -> {
                    try {
                        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        scaled.compress(Bitmap.CompressFormat.JPEG, 85, out);
                        String mediaId = store.putMedia(out.toByteArray());
                        if (pendingAvatarChatId == null || pendingAvatarChatId.isEmpty()) {
                            Bitmap small = Bitmap.createScaledBitmap(scaled, 128, 128, true);
                            java.io.ByteArrayOutputStream out2 = new java.io.ByteArrayOutputStream();
                            small.compress(Bitmap.CompressFormat.JPEG, 75, out2);
                            store.identity().put("avatarMediaId", mediaId);
                            store.identity().put("avatarB64", Crypto.b64(out2.toByteArray()));
                            store.save();
                            republishDiscoveryCard(false);
                            toast("头像已更新，好友搜你时能看到新头像");
                        } else {
                            JSONObject chat = store.findChat(pendingAvatarChatId);
                            if (chat != null) chat.put("avatarMediaId", mediaId);
                            store.save();
                            toast("群/频道头像已更新（本机显示）");
                        }
                        refresh();
                    } catch (Exception e) { toast("保存头像失败"); }
                })
                .setNegativeButton("取消", null).show();
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    void copyText(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
        toast("已复制");
    }

    String clipboardText() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                return cs == null ? "" : cs.toString();
            }
        } catch (Exception ignored) {}
        return "";
    }

    void shareText(String text) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(i, "分享"));
    }

    String fmtTime(long ts) {
        if (ts <= 0) return "";
        long now = System.currentTimeMillis();
        SimpleDateFormat day = new SimpleDateFormat("MM-dd", Locale.CHINA);
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.CHINA);
        if (day.format(new Date(now)).equals(day.format(new Date(ts)))) return hm.format(new Date(ts));
        if (now - ts < 7L * 24 * 3600 * 1000) {
            return new SimpleDateFormat("E", Locale.CHINA).format(new Date(ts));
        }
        return day.format(new Date(ts));
    }

    String fmtSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0);
    }

    Bitmap qrBitmap(String text, int sizePx) {
        try {
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx);
            Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565);
            for (int y = 0; y < sizePx; y++) {
                for (int x = 0; x < sizePx; x++) {
                    bmp.setPixel(x, y, m.get(x, y) ? Color.parseColor("#0A1128") : Color.WHITE);
                }
            }
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- onboarding: register / login / forgot / no-registration ----------

    EditText glassInput(String hint, boolean password) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(MUTED);
        e.setTextColor(TEXT);
        e.setBackground(glassDrawable(18));
        pad(e, 16, 13, 16, 13);
        if (password) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        // Incognito keyboard: ask the IME not to learn from sensitive input.
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        return e;
    }

    View authorFooter() {
        LinearLayout box = col();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        pad(box, 0, 18, 0, 4);
        TextView t = tv("雄聊 · 去中心化超级隐私通讯", 12, MUTED, false);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        TextView a = tv("作者 Telegram @D6X88 · 频道 t.me/xijinping5864", 12, GOLD, false);
        a.setGravity(Gravity.CENTER);
        a.setOnClickListener(v -> openUrl("https://t.me/xijinping5864"));
        box.addView(a);
        return box;
    }

    void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("无法打开链接");
        }
    }

    /** App icon (user photo) as a rounded image; falls back to monogram. */
    View appIconView(int sizeDp) {
        try {
            ImageView iv = new ImageView(this);
            int resId = getResources().getIdentifier("ic_launcher_foreground", "drawable", getPackageName());
            if (resId != 0) iv.setImageResource(resId);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
            iv.setClipToOutline(true);
            iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(22));
                }
            });
            iv.setElevation(dp(6));
            return iv;
        } catch (Throwable t) {
            return avatar("雄", sizeDp);
        }
    }

    void showOnboarding() {
        currentChatId = null;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(backdropDrawable());
        LinearLayout root = col();
        pad(root, 24, 44, 24, 28);
        scroll.addView(root);

        LinearLayout logoRow = row();
        logoRow.setGravity(Gravity.CENTER);
        logoRow.addView(appIconView(84));
        root.addView(logoRow);
        root.addView(spacer(14));
        TextView title = tv("雄聊", 34, GOLD_LIGHT, true);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView sub = tv("去中心化 · 超级隐私 · 液态玻璃", 14, MUTED, false);
        sub.setGravity(Gravity.CENTER);
        root.addView(sub);
        root.addView(spacer(18));

        // Mode tabs: register / login / no-registration
        LinearLayout tabs = row();
        tabs.setBackground(glassDrawable(22));
        pad(tabs, 6, 6, 6, 6);
        String[][] modes = {{"register", "注册"}, {"login", "登录"}, {"none", "免注册"}};
        for (String[] m : modes) {
            boolean active = m[0].equals(registerMode ? "register" : "login")
                    || ("none".equals(m[0]) && "none".equals(registerType));
            Button b = btn(m[1], active ? GOLD : CARD, active ? Color.parseColor("#1A1405") : TEXT);
            b.setLayoutParams(lpWeight());
            final String mode = m[0];
            b.setOnClickListener(v -> {
                if ("none".equals(mode)) { registerType = "none"; }
                else { registerMode = "register".equals(mode); if ("none".equals(registerType)) registerType = "phone"; }
                showOnboarding();
            });
            tabs.addView(b);
        }
        root.addView(tabs);
        root.addView(spacer(14));

        LinearLayout card = col();
        card.setBackground(glassDrawable(26));
        card.setElevation(dp(12));
        pad(card, 20, 18, 20, 18);
        root.addView(card);

        if ("none".equals(registerType)) {
            card.addView(tv("免注册密钥身份", 18, TEXT, true));
            card.addView(spacer(6));
            card.addView(tv("不用手机号、邮箱和密码，身份就是这台手机里的密钥。换手机需要用身份备份码恢复。之后也可以在设置里绑定账号。", 13.5f, MUTED, false));
            card.addView(spacer(12));
            EditText nameInput = glassInput("你的昵称（例如：大雄）", false);
            card.addView(nameInput);
            card.addView(spacer(14));
            Button create = goldBtn("创建免注册身份");
            pad(create, 16, 13, 16, 13);
            create.setOnClickListener(v -> {
                String name = nameInput.getText().toString().trim();
                if (name.isEmpty()) name = "雄聊用户";
                createIdentity(name, null, null, null, false, null, null);
            });
            card.addView(create);
        } else {
            // Account type selector
            LinearLayout typeRow = row();
            String[][] types = {{"phone", "手机号"}, {"email", "邮箱"}, {"username", "用户名"}};
            for (String[] t : types) {
                boolean active = t[0].equals(registerType);
                Button b = btn(t[1], active ? BLUE : CARD, TEXT);
                b.setLayoutParams(lpWeight());
                final String type = t[0];
                b.setOnClickListener(v -> { registerType = type; showOnboarding(); });
                typeRow.addView(b);
            }
            card.addView(typeRow);
            card.addView(spacer(12));
            card.addView(tv(registerMode ? "注册雄聊账号" : "登录雄聊账号", 18, TEXT, true));
            card.addView(spacer(4));
            card.addView(tv("账号 + 密码，没有验证码。密码只在你手机上加密身份，服务器和中继都看不到。", 13, MUTED, false));
            card.addView(spacer(12));

            EditText nameInput = null;
            if (registerMode) {
                nameInput = glassInput("昵称（例如：大雄）", false);
                card.addView(nameInput);
                card.addView(spacer(10));
            }
            String hint = "phone".equals(registerType) ? "手机号（例如 13800138000）"
                    : "email".equals(registerType) ? "邮箱（例如 you@example.com）" : "用户名（字母数字下划线）";
            EditText accountInput = glassInput(hint, false);
            if ("phone".equals(registerType)) accountInput.setInputType(InputType.TYPE_CLASS_PHONE);
            if ("email".equals(registerType)) accountInput.setInputType(
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            card.addView(accountInput);
            card.addView(spacer(10));
            EditText passInput = glassInput("密码（至少 8 位，建议长一点）", true);
            card.addView(passInput);

            EditText pass2Input = null;
            CheckBox discoverableBox = null;
            EditText questionInput = null;
            EditText answerInput = null;
            if (registerMode) {
                card.addView(spacer(10));
                pass2Input = glassInput("再输入一次密码", true);
                card.addView(pass2Input);
                card.addView(spacer(8));
                discoverableBox = new CheckBox(this);
                discoverableBox.setText("允许别人通过这个账号找到我（默认开，可在设置关闭）");
                discoverableBox.setTextColor(TEXT);
                discoverableBox.setChecked(true);
                card.addView(discoverableBox);
                card.addView(spacer(6));
                card.addView(tv("可选：密保问题（找回密码的备用方式，强度弱于恢复码）", 12.5f, MUTED, false));
                card.addView(spacer(6));
                questionInput = glassInput("密保问题（可不填）", false);
                card.addView(questionInput);
                card.addView(spacer(8));
                answerInput = glassInput("密保答案（可不填）", false);
                card.addView(answerInput);
            }
            card.addView(spacer(14));
            final EditText fName = nameInput, fAccount = accountInput, fPass = passInput,
                    fPass2 = pass2Input, fQ = questionInput, fA = answerInput;
            final CheckBox fDisc = discoverableBox;
            Button main = goldBtn(registerMode ? "注册并进入雄聊" : "登录");
            main.setTextSize(16);
            pad(main, 16, 13, 16, 13);
            main.setOnClickListener(v -> {
                String account = Account.normalize(registerType, fAccount.getText().toString());
                String err = Account.validate(registerType, account);
                if (err != null) { toast(err); return; }
                String password = fPass.getText().toString();
                if (password.length() < 8) { toast("密码至少 8 位"); return; }
                if (registerMode) {
                    if (!password.equals(fPass2.getText().toString())) { toast("两次密码不一致"); return; }
                    String name = fName.getText().toString().trim();
                    if (name.isEmpty()) name = "雄聊用户";
                    createIdentity(name, registerType, account, password,
                            fDisc != null && fDisc.isChecked(),
                            fQ == null ? null : fQ.getText().toString().trim(),
                            fA == null ? null : fA.getText().toString());
                } else {
                    loginWithAccount(registerType, account, password);
                }
            });
            card.addView(main);
            if (!registerMode) {
                card.addView(spacer(10));
                Button autofill = ghostBtn("从密码库填充密码");
                autofill.setOnClickListener(v -> vaultAutofill(accountInput, passInput));
                card.addView(autofill);
                card.addView(spacer(8));
                Button forgot = ghostBtn("忘记密码？用恢复码找回");
                forgot.setOnClickListener(v -> promptForgotPassword());
                card.addView(forgot);
            }
        }

        if (bioUnlockEnabled()
                && !store.settings().optString("bioUnlockBlob", "").isEmpty()) {
            root.addView(spacer(12));
            Button bioBtn = goldBtn("指纹 / 手机密码登录");
            bioBtn.setTextSize(16);
            pad(bioBtn, 16, 13, 16, 13);
            bioBtn.setOnClickListener(v -> bioUnlockLogin());
            root.addView(bioBtn);
            TextView bioHint = tv("已开启指纹/手机密码登录。也可以在下面用账号密码登录。",
                    12.5f, MUTED, false);
            bioHint.setGravity(Gravity.CENTER);
            root.addView(spacer(6));
            root.addView(bioHint);
        }
        root.addView(spacer(12));
        Button restore = ghostBtn("我有身份备份码，恢复身份");
        restore.setOnClickListener(v -> promptRestoreIdentity());
        root.addView(restore);
        root.addView(spacer(8));
        Button logBtn = ghostBtn("启动日志（进不去时截图这个）");
        logBtn.setOnClickListener(v -> showStartupLog());
        root.addView(logBtn);
        root.addView(spacer(10));
        TextView warn = tv("重要：没有服务器帮你重置密码。密码会存进本机加密密码库，注册时还会生成恢复码。密码和恢复码都丢了，账号找不回来——请务必保存恢复码，并导出密码库备份。",
                12.5f, MUTED, false);
        root.addView(warn);
        root.addView(authorFooter());
        setScreen(scroll);
    }

    /** Create identity; if accountType != null, register account+password,
     *  publish login/recovery/discovery blobs, save password to vault,
     *  and force-save a fresh recovery code. */
    void createIdentity(String name, String accountType, String accountId, String password,
                        boolean discoverable, String question, String answer) {
        AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("正在创建账号")
                .setMessage("正在本机生成密钥并加密保存，马上就好…")
                .setCancelable(false)
                .show();
        slog("开始创建身份");
        new Thread(() -> {
            String recoveryCode = null;
            String error = null;
            try {
                KeyPair kp = Crypto.newIdentity();
                JSONObject id = new JSONObject();
                id.put("name", name);
                id.put("pub", Crypto.b64(kp.getPublic().getEncoded()));
                id.put("priv", Crypto.b64(kp.getPrivate().getEncoded()));
                id.put("createdAt", System.currentTimeMillis());
                if (accountType != null) {
                    id.put("accountType", accountType);
                    id.put("accountId", accountId);
                }
                store.root.put("identity", id);
                try { store.settings().put("discoverable", discoverable); } catch (Exception ignored) {}
                if (accountType != null && password != null) {
                    recoveryCode = Account.generateRecoveryCode();
                    // Build login/recovery blobs LOCALLY first and persist them,
                    // so logging in again on this phone never needs the network.
                    try {
                        JSONObject blobs = store.accountBlobs();
                        blobs.put("login", Account.makeLoginBlob(id, accountType, accountId, password).toString());
                        blobs.put("recovery", Account.makeRecoveryBlob(id, accountType, accountId, recoveryCode).toString());
                    } catch (Throwable t) { slog("本机登录密文生成失败：" + t); }
                }
                store.saveSync();
            } catch (Throwable t) {
                error = String.valueOf(t);
                slog("创建身份失败：" + t);
            }
            final String rc = recoveryCode;
            final String err = error;
            ui.post(() -> {
                try { progress.dismiss(); } catch (Exception ignored) {}
                if (err != null) { toast("创建失败：" + err); return; }
                unlocked = true;
                showMain();
                slog("身份创建成功，已进入聊天列表");
                ui.postDelayed(() -> {
                    try { ensureBuiltInChats(); refresh(); } catch (Throwable ignored) {}
                    try { startTransports(); } catch (Throwable t) { slog("传输启动失败：" + t); }
                }, 300);
                if (accountType != null && password != null && rc != null) {
                    try { vaultSaveAccountPassword(accountType, accountId, password, rc); }
                    catch (Throwable ignored) {}
                    publishAccountBlobs(accountType, accountId, password, rc, question, answer, discoverable);
                    showRecoveryCodeDialog(rc, true, () -> { showMyInviteDialog(); maybeOfferBioUnlock(); });
                } else {
                    toast("身份创建成功");
                    showMyInviteDialog();
                }
            });
        }, "xl-create-identity").start();
    }

    void createIdentity(String name) {
        createIdentity(name, null, null, null, false, null, null);
    }

    /** Publish encrypted login/recovery/security/discovery blobs to ntfy
     *  topics + Nostr replaceable events. Runs on a background thread. */
    void publishAccountBlobs(String type, String accountId, String password, String recoveryCode,
                             String question, String answer, boolean discoverable) {
        final JSONObject identity = store.identity();
        new Thread(() -> {
            try {
                JSONObject loginBlob = Account.makeLoginBlob(identity, type, accountId, password);
                JSONObject recoveryBlob = Account.makeRecoveryBlob(identity, type, accountId, recoveryCode);
                JSONObject blobs = store.accountBlobs();
                blobs.put("login", loginBlob.toString());
                blobs.put("recovery", recoveryBlob.toString());
                JSONObject securityBlob = null;
                if (question != null && !question.isEmpty() && answer != null && !answer.trim().isEmpty()) {
                    securityBlob = Account.makeSecurityBlob(identity, type, accountId, question, answer);
                    blobs.put("security", securityBlob.toString());
                }
                JSONObject card = null;
                if (discoverable) {
                    card = Account.makeDiscoveryCard(myName(), myPub(), type, accountId, myPriv());
                    blobs.put("discovery", card.toString());
                } else {
                    blobs.remove("discovery");
                }
                store.save();
                // Discovery FIRST (add-friend depends on it), in parallel
                // with the rest, never queued behind slow blob publishes.
                if (card != null) {
                    final JSONObject fcard = card;
                    new Thread(() -> {
                        boolean a = publishToRelays(Account.discoveryTopic(type, accountId), fcard.toString());
                        boolean b = Nostr.publish(Nostr.DEFAULT_RELAYS, Account.discoverySeed(type, accountId),
                                30078, "xl-discovery-" + Account.accountHash(type, accountId),
                                fcard.toString(), 8000);
                        slog("注册发现名片发布：" + ((a || b) ? "成功" : "失败（中继连不上）"));
                    }, "xl-discovery-first").start();
                }
                // ntfy topics
                publishToRelays(Account.loginTopic(type, accountId), loginBlob.toString());
                publishToRelays(Account.recoveryTopic(type, accountId), recoveryBlob.toString());
                if (securityBlob != null) {
                    publishToRelays("xl-sec-" + Account.accountHash(type, accountId).substring(0, 40),
                            securityBlob.toString());
                }
                // Nostr persistence (kind 30078 replaceable)
                String hash = Account.accountHash(type, accountId);
                Nostr.publish(Nostr.DEFAULT_RELAYS, Account.loginSeed(type, accountId, password),
                        30078, "xl-login-" + hash, loginBlob.toString(), 8000);
                Nostr.publish(Nostr.DEFAULT_RELAYS, Account.recoverySeed(type, accountId, recoveryCode),
                        30078, "xl-recovery-" + hash, recoveryBlob.toString(), 8000);
                if (securityBlob != null) {
                    Nostr.publish(Nostr.DEFAULT_RELAYS, Account.securitySeed(type, accountId, answer),
                            30078, "xl-security-" + hash, securityBlob.toString(), 8000);
                }
                if (card != null) {
                    Nostr.publish(Nostr.DEFAULT_RELAYS, Account.discoverySeed(type, accountId),
                            30078, "xl-discovery-" + hash, card.toString(), 8000);
                }
            } catch (Exception e) { slog("账号密文发布失败：" + e); }
        }).start();
    }

    /** Publish to all ntfy relays IN PARALLEL (was sequential: 5 relays x
     *  up to 75s timeouts meant discovery cards effectively never went
     *  out on a slow/blocked network — add-friend-by-phone root cause). */
    boolean publishToRelays(String topic, String body) {
        JSONArray relays = store.settings().optJSONArray("relays");
        if (relays == null) return false;
        final java.util.concurrent.atomic.AtomicBoolean ok =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.List<Thread> ts = new ArrayList<>();
        for (int i = 0; i < relays.length(); i++) {
            final String relay = relays.optString(i).trim();
            if (relay.isEmpty()) continue;
            Thread t = new Thread(() -> {
                if (Net.relayPublish(relay, topic, body)) ok.set(true);
            });
            t.setDaemon(true); ts.add(t); t.start();
        }
        long deadline = System.currentTimeMillis() + 20000;
        for (Thread t : ts) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) break;
            try { t.join(left); } catch (Exception ignored) {}
        }
        return ok.get();
    }

    /** (Re)publish my discovery card so others can find me by phone /
     *  email / username. Discovery seed is public-deterministic, so this
     *  needs no password and runs on every app start. */
    void republishDiscoveryCard(boolean notify) {
        // @username claim republishes independently of account binding.
        Extras.republishHandleClaim(this);
        try {
            JSONObject id = store.identity();
            if (id == null) return;
            final String type = id.optString("accountType", "");
            final String accountId = id.optString("accountId", "");
            if (type.isEmpty() || accountId.isEmpty()) {
                if (notify) toast("你还没绑定手机号/邮箱/用户名，去设置里绑定后别人才能按账号找到你");
                return;
            }
            if (!store.settings().optBoolean("discoverable", true)) {
                if (notify) toast("你已关闭「允许别人通过账号找到我」，在设置里打开");
                return;
            }
            new Thread(() -> {
                boolean ok = false;
                try {
                    JSONObject card = Account.makeDiscoveryCard(myName(), myPub(), type, accountId, myPriv(), myAvatarB64());
                    store.accountBlobs().put("discovery", card.toString());
                    store.save();
                    boolean a = publishToRelays(Account.discoveryTopic(type, accountId), card.toString());
                    boolean b = Nostr.publish(Nostr.DEFAULT_RELAYS, Account.discoverySeed(type, accountId),
                            30078, "xl-discovery-" + Account.accountHash(type, accountId),
                            card.toString(), 8000);
                    ok = a || b;
                    slog("发现名片发布：" + (ok ? "成功" : "失败（中继连不上）"));
                } catch (Throwable t) { slog("发现名片发布失败：" + t); }
                if (notify) {
                    final boolean fok = ok;
                    ui.post(() -> toast(fok
                            ? "已发布：别人现在可以按你的账号找到你"
                            : "发布失败：中继连不上，开 VPN 后再试一次"));
                }
            }, "xl-discovery").start();
        } catch (Throwable ignored) {}
    }

    /** Send a friend-request payload; peer accepts in contacts page. */
    void sendFriendRequest(String peerPub, String peerName) {
        new Thread(() -> {
            try {
                JSONObject p = new JSONObject();
                p.put("type", "friend-request");
                p.put("fromName", myName());
                if (!myAvatarB64().isEmpty()) p.put("avatarB64", myAvatarB64());
                p.put("ts", System.currentTimeMillis());
                String bundle = Crypto.encryptTo(myPriv(), myPub(), myName(), peerPub, p);
                boolean ok = deliverBundle(bundle, peerPub);
                slog("好友请求发送给 " + peerName + "：" + (ok ? "已送达中继" : "失败"));
            } catch (Throwable ignored) {}
        }, "xl-friend-req").start();
    }

    /** Fetch a blob from ntfy topics IN PARALLEL with a hard cap, so one
     *  unreachable overseas relay cannot stall login for minutes. */
    String fetchFromRelays(String topic, String kindWanted) {
        JSONArray relays = store.settings().optJSONArray("relays");
        if (relays == null) return null;
        final java.util.concurrent.atomic.AtomicReference<String> found =
                new java.util.concurrent.atomic.AtomicReference<>(null);
        java.util.List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < relays.length(); i++) {
            String relay = relays.optString(i).trim();
            if (relay.isEmpty()) continue;
            Thread t = new Thread(() -> {
                try {
                    Net.relayPoll(relay, topic, 0, (bundle, source) -> {
                        try {
                            JSONObject o = new JSONObject(bundle);
                            if (kindWanted == null || kindWanted.equals(o.optString("kind"))) {
                                found.compareAndSet(null, bundle);
                            }
                        } catch (Exception ignored) {}
                    });
                } catch (Throwable ignored) {}
            });
            t.setDaemon(true);
            threads.add(t);
            t.start();
        }
        long deadline = System.currentTimeMillis() + 9000;
        for (Thread t : threads) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0 || found.get() != null) break;
            try { t.join(Math.min(left, 500)); } catch (Exception ignored) {}
            if (found.get() != null) break;
        }
        // brief grace poll for a just-finishing relay
        while (found.get() == null && System.currentTimeMillis() < deadline) {
            boolean anyAlive = false;
            for (Thread t : threads) if (t.isAlive()) { anyAlive = true; break; }
            if (!anyAlive) break;
            try { Thread.sleep(200); } catch (Exception ignored) { break; }
        }
        return found.get();
    }

    /** Local-first login: if this phone already holds the account identity
     *  or its encrypted login blob, verify the password locally — no network,
     *  no waiting on overseas relays. Returns identity JSON or null. */
    JSONObject tryLocalLogin(String type, String accountId, String password) {
        try {
            String blob = store.accountBlobs() == null ? ""
                    : store.accountBlobs().optString("login", "");
            if (!blob.isEmpty()) {
                JSONObject plain = Account.openLoginBlob(new JSONObject(blob), password);
                if (plain != null) {
                    JSONObject id = plain.optJSONObject("identity");
                    if (id != null && accountId.equals(id.optString("accountId", accountId))) {
                        slog("本机登录密文验证成功（无需网络）");
                        return plain;
                    }
                }
            }
        } catch (Throwable t) { slog("本机登录验证未通过：" + t); }
        return null;
    }

    void loginWithAccount(String type, String accountId, String password) {
        long lockoutUntil = store.settings().optLong("loginLockoutUntil", 0);
        if (System.currentTimeMillis() < lockoutUntil) {
            toast("尝试次数太多，请 " + ((lockoutUntil - System.currentTimeMillis()) / 1000 + 1) + " 秒后再试");
            return;
        }
        AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("正在登录")
                .setMessage("先在本机验证；本机没有时再连中继（最多约 15 秒）。网络慢时请开 VPN 后重试。")
                .setCancelable(true)
                .show();
        slog("开始登录 " + type);
        new Thread(() -> {
            JSONObject plain = tryLocalLogin(type, accountId, password);
            try {
                if (plain == null) {
                    // 1) Nostr: author derived from account+password
                    String hash = Account.accountHash(type, accountId);
                    String author = Nostr.pubkeyHexFromSeed(Account.loginSeed(type, accountId, password));
                    String content = Nostr.fetch(Nostr.DEFAULT_RELAYS, author, 30078, "xl-login-" + hash, 6000);
                    if (content != null) plain = Account.openLoginBlob(new JSONObject(content), password);
                }
                // 2) ntfy fallback (parallel, capped)
                if (plain == null) {
                    String blobStr = fetchFromRelays(Account.loginTopic(type, accountId), "xl-account");
                    if (blobStr != null) plain = Account.openLoginBlob(new JSONObject(blobStr), password);
                }
            } catch (Throwable t) { slog("登录拉取失败：" + t); }
            final JSONObject result = plain;
            ui.post(() -> {
                try { progress.dismiss(); } catch (Exception ignored) {}
                if (result == null) {
                    int fails = store.settings().optInt("loginFails", 0) + 1;
                    try {
                        store.settings().put("loginFails", fails);
                        long lock = Account.lockoutMillis(fails);
                        if (lock > 0) store.settings().put("loginLockoutUntil", System.currentTimeMillis() + lock);
                    } catch (Exception ignored) {}
                    store.save();
                    slog("登录失败：本机与中继都未验证通过");
                    toast("登录失败：账号不存在、密码不对，或中继连不上（开 VPN 再试）。没有服务器能帮你重置，可用恢复码找回。");
                    return;
                }
                try {
                    store.settings().put("loginFails", 0);
                    store.settings().put("loginLockoutUntil", 0);
                    JSONObject identity = result.optJSONObject("identity");
                    store.root.put("identity", identity);
                    store.saveSync();
                    unlocked = true;
                    toast("登录成功，欢迎回来 " + myName());
                    showMain();
                    maybeOfferBioUnlock();
                    slog("登录成功，已进入聊天列表");
                    ui.postDelayed(() -> {
                        try { ensureBuiltInChats(); } catch (Throwable ignored) {}
                        try { vaultSaveAccountPassword(type, accountId, password, null); }
                        catch (Throwable ignored) {}
                        try { startTransports(); } catch (Throwable t) { slog("传输启动失败：" + t); }
                    }, 300);
                } catch (Exception e) {
                    toast("登录失败：" + e.getMessage());
                }
            });
        }).start();
    }

    void promptForgotPassword() {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        box.addView(tv("没有服务器能帮你重置密码。用注册时保存的恢复码（或密保答案）验证是你本人，然后设置新密码。重置后会生成新的恢复码，旧的作废。", 13, MUTED, false));
        box.addView(spacer(8));
        EditText account = glassInput("账号（手机号/邮箱/用户名）", false);
        box.addView(account);
        box.addView(spacer(8));
        EditText code = glassInput("恢复码（或密保答案）", false);
        code.setMinLines(2);
        box.addView(code);
        box.addView(spacer(8));
        EditText newPass = glassInput("新密码（至少 8 位）", true);
        box.addView(newPass);
        new AlertDialog.Builder(this)
                .setTitle("找回密码")
                .setView(box)
                .setPositiveButton("验证并重置", (d, w) -> {
                    String raw = account.getText().toString().trim();
                    String type = raw.contains("@") ? "email"
                            : raw.replaceAll("[^0-9+]", "").length() >= 11 ? "phone" : "username";
                    String accountId = Account.normalize(type, raw);
                    String secret = code.getText().toString().trim();
                    String password = newPass.getText().toString();
                    if (password.length() < 8) { toast("新密码至少 8 位"); return; }
                    if (secret.isEmpty()) { toast("请输入恢复码或密保答案"); return; }
                    resetPasswordWithRecovery(type, accountId, secret, password);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void resetPasswordWithRecovery(String type, String accountId, String secret, String newPassword) {
        toast("正在验证恢复码…");
        new Thread(() -> {
            JSONObject plain = null;
            try {
                String hash = Account.accountHash(type, accountId);
                // Try recovery code first (Nostr + ntfy)
                String author = Nostr.pubkeyHexFromSeed(Account.recoverySeed(type, accountId, secret));
                String content = Nostr.fetch(Nostr.DEFAULT_RELAYS, author, 30078, "xl-recovery-" + hash, 8000);
                if (content != null) plain = Account.openRecoveryBlob(new JSONObject(content), secret);
                if (plain == null) {
                    String blobStr = fetchFromRelays(Account.recoveryTopic(type, accountId), "xl-recovery");
                    if (blobStr != null) plain = Account.openRecoveryBlob(new JSONObject(blobStr), secret);
                }
                // Then security answer
                if (plain == null) {
                    String sAuthor = Nostr.pubkeyHexFromSeed(Account.securitySeed(type, accountId, secret));
                    String sContent = Nostr.fetch(Nostr.DEFAULT_RELAYS, sAuthor, 30078, "xl-security-" + hash, 8000);
                    if (sContent != null) plain = Account.openSecurityBlob(new JSONObject(sContent), secret);
                }
                if (plain == null) {
                    String blobStr = fetchFromRelays(
                            "xl-sec-" + hash.substring(0, 40), "xl-security");
                    if (blobStr != null) plain = Account.openSecurityBlob(new JSONObject(blobStr), secret);
                }
            } catch (Exception ignored) {}
            final JSONObject result = plain;
            ui.post(() -> {
                if (result == null) {
                    toast("找回失败：恢复码/密保答案不对，或账号不存在。两者都丢了的话，账号无法找回。");
                    return;
                }
                try {
                    JSONObject identity = result.optJSONObject("identity");
                    store.root.put("identity", identity);
                    store.save();
                    unlocked = true;
                    ensureBuiltInChats();
                    startTransports();
                    RelayService.start(this);
        republishDiscoveryCard(false);
                    // New recovery code every reset; old one invalidated by republishing.
                    String newRecovery = Account.generateRecoveryCode();
                    boolean discoverable = store.settings().optBoolean("discoverable", true);
                    vaultSaveAccountPassword(type, accountId, newPassword, newRecovery);
                    publishAccountBlobs(type, accountId, newPassword, newRecovery, null, null, discoverable);
                    toast("密码已重置");
                    showMain();
                    showRecoveryCodeDialog(newRecovery, true, null);
                } catch (Exception e) {
                    toast("重置失败：" + e.getMessage());
                }
            });
        }).start();
    }

    /** Force-save recovery code dialog: save to vault + copy + confirm. */
    void showRecoveryCodeDialog(String code, boolean forceSave, Runnable after) {
        LinearLayout box = col();
        pad(box, 22, 10, 22, 4);
        box.addView(tv("这是你的恢复码。忘记密码时，用它可以找回账号并设置新密码。每次重置后都会生成新的恢复码，旧的作废。", 13.5f, MUTED, false));
        box.addView(spacer(10));
        TextView codeTv = tv(code, 17, GOLD_LIGHT, true);
        codeTv.setGravity(Gravity.CENTER);
        codeTv.setTextIsSelectable(true);
        codeTv.setBackground(glassDrawable(18));
        pad(codeTv, 14, 14, 14, 14);
        box.addView(codeTv);
        box.addView(spacer(10));
        box.addView(tv("已自动存入本机加密密码库。也请抄下来或截图存到安全的地方，并导出密码库备份——手机丢了、恢复码也丢了，账号就找不回来了。", 12.5f, MUTED, false));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("保存你的恢复码")
                .setView(box)
                .setCancelable(!forceSave)
                .setPositiveButton("我已保存好", (d, w) -> { if (after != null) after.run(); })
                .setNeutralButton("复制恢复码", null)
                .create();
        dialog.setOnShowListener(d -> {
            Button copy = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            copy.setOnClickListener(v -> copyText("雄聊恢复码", code));
        });
        dialog.show();
    }


    void promptRestoreIdentity() {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText code = new EditText(this);
        code.setHint("粘贴 XLID1. 开头的身份备份码");
        code.setMinLines(3);
        box.addView(code);
        EditText pass = new EditText(this);
        pass.setHint("备份密码");
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(pass);
        new AlertDialog.Builder(this)
                .setTitle("恢复身份")
                .setView(box)
                .setPositiveButton("恢复", (d, w) -> {
                    try {
                        String c = code.getText().toString().trim();
                        if (!c.startsWith("XLID1.")) throw new Exception("备份码格式不对");
                        byte[] key = java.security.MessageDigest.getInstance("SHA-256")
                                .digest(pass.getText().toString().getBytes(StandardCharsets.UTF_8));
                        byte[] plain = Crypto.aesDecrypt(key, Crypto.unb64url(c.substring(6)));
                        JSONObject id = new JSONObject(new String(plain, StandardCharsets.UTF_8));
                        if (id.optString("pub", "").isEmpty() || id.optString("priv", "").isEmpty()) {
                            throw new Exception("备份内容不完整");
                        }
                        store.root.put("identity", id);
                        store.save();
                        unlocked = true;
                        ensureBuiltInChats();
                        startTransports();
                        toast("身份已恢复");
                        showMain();
                    } catch (Exception e) {
                        toast("恢复失败，检查备份码和密码");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void showLock() {
        LinearLayout root = col();
        root.setBackground(backdropDrawable());
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        pad(root, 32, 80, 32, 32);
        root.addView(avatar("雄", 72));
        root.addView(spacer(16));
        TextView t = tv("雄聊已锁定", 22, GOLD_LIGHT, true);
        t.setGravity(Gravity.CENTER);
        root.addView(t);
        root.addView(spacer(8));
        TextView s = tv("输入应用锁 PIN 解锁", 14, MUTED, false);
        s.setGravity(Gravity.CENTER);
        root.addView(s);
        root.addView(spacer(24));
        EditText pin = new EditText(this);
        pin.setHint("PIN");
        pin.setGravity(Gravity.CENTER);
        pin.setTextColor(TEXT);
        pin.setHintTextColor(MUTED);
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setBackground(roundedStroke(BG2, CARD2, 14));
        pad(pin, 16, 14, 16, 14);
        root.addView(pin);
        root.addView(spacer(16));
        Button unlock = goldBtn("解锁");
        unlock.setOnClickListener(v -> {
            String hash = Crypto.sha256Hex("xl-pin:" + pin.getText().toString());
            String duressHash = store.settings().optString("duressPinHash", "");
            if (!duressHash.isEmpty() && hash.equals(duressHash)) {
                // Duress PIN: decoy empty profile, real data hidden.
                decoyMode = true;
                unlocked = true;
                showMain();
            } else if (hash.equals(store.settings().optString("pinHash"))) {
                decoyMode = false;
                unlocked = true;
                startTransports();
                showMain();
            } else {
                toast("PIN 不对");
            }
        });
        root.addView(unlock);
        setScreen(root);
    }

    // ---------- main shell ----------

    void refresh() {
        if (!store.hasIdentity()) { showOnboarding(); return; }
        if (currentChatId != null && store.findChat(currentChatId) != null) {
            showChat(currentChatId);
        } else {
            currentChatId = null;
            showMain();
        }
    }

    void showMain() {
        try { showMainInner(); }
        catch (Throwable t) {
            slog("聊天列表打开失败：" + t);
            toast("聊天列表打开失败，已记录日志");
            showBootScreen("聊天列表打开失败：" + t + "\n请截图启动日志发给作者，或点重试。");
        }
    }

    String relayStatusLabel() {
        if (!store.settings().optBoolean("relayEnabled", true)) return "中继已关";
        long okAt = RelayService.lastRelayOkAt;
        long failAt = RelayService.lastRelayFailAt;
        if (okAt > 0 && okAt >= failAt) return "中继已连接";
        if (failAt > 0 && System.currentTimeMillis() - failAt < 120000) return "中继连接中";
        return "中继待连接";
    }

    int relayStatusColor() {
        String label = relayStatusLabel();
        if ("中继已连接".equals(label)) return GREEN;
        if ("中继连接中".equals(label)) return GOLD;
        return MUTED;
    }

    /** Relay connection status: dot + plain-Chinese state, tap for detail. */
    View relayStatusPill() {
        LinearLayout pill = row();
        pill.setBackground(glassDrawable(14));
        pad(pill, 9, 4, 9, 4);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(10), 0, 0, 0);
        pill.setLayoutParams(lp);
        boolean showAlways = store.settings().optBoolean("showRelayStatus", false);
        // User request: no relay pill in the header at all by default,
        // in ANY state (connected / connecting / disconnected / off).
        // Status lives in Settings; only the opt-in 显示中继状态
        // toggle (default off) brings the header pill back.
        if (!showAlways) pill.setVisibility(View.GONE);
        int dotColor = relayStatusColor();
        String label = relayStatusLabel();
        TextView dot = tv("●", 9, dotColor, false);
        pill.addView(dot);
        TextView t = tv(" " + label, 11.5f, MUTED, false);
        pill.addView(t);
        pill.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("中继连接状态")
                .setMessage(label + "。\n\n消息加密后经公共中继离线送达，中继只存密文。"
                        + "同一 Wi-Fi 可直连，不走中继。"
                        + "\n\n如果一直连不上：多半是当前网络挡住了海外中继，"
                        + "开 VPN 后会稳很多；也可以在设置里测速、换中继。")
                .setPositiveButton("去测速/换中继", (d, w) -> promptRelays())
                .setNegativeButton("知道了", null).show());
        return pill;
    }

    void showMainInner() {
        currentChatId = null;
        // Vertical LinearLayout shell: top bar, weighted content, bottom
        // nav stacked in flow. No overlay/FrameLayout anchoring, so the
        // header physically cannot float over scrolling content (the
        // FrameLayout shell rendered the header mid-screen on device).
        LinearLayout root = col();
        root.setBackground(backdropDrawable());
        LinearLayout topBar = col();
        topBar.setBackgroundColor(Color.argb(246, 9, 18, 38));
        topBar.setElevation(dp(8));
        topBar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Header
        LinearLayout header = row();
        pad(header, 20, 12, 16, 10);
        TextView title = tv("雄聊", 24, GOLD_LIGHT, true);
        header.addView(title);
        TextView badge = tv("  v0.1", 11, MUTED, false);
        header.addView(badge);
        header.addView(relayStatusPill());
        View flex = new View(this);
        flex.setLayoutParams(lpWeight());
        header.addView(flex);
        View me = avatarView(myName(), 38, myAvatarMediaId());
        LiquidGlass.pressAnim(me);
        me.setOnClickListener(v -> { currentTab = "settings"; showMain(); });
        header.addView(me);
        header.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(62)));
        topBar.addView(header);

        // Search
        if ("chats".equals(currentTab) || "contacts".equals(currentTab) || "channels".equals(currentTab)) {
            LinearLayout searchBox = row();
            pad(searchBox, 16, 0, 16, 12);
            EditText search = new EditText(this);
            search.setHint("搜索聊天、联系人、消息");
            search.setHintTextColor(MUTED);
            search.setTextColor(TEXT);
            search.setText(searchQuery);
            search.setSingleLine(true);
            search.setBackground(glassDrawable(22));
            pad(search, 16, 9, 16, 9);
            search.setLayoutParams(lpWeight());
            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void afterTextChanged(Editable e) {
                    String q = e.toString();
                    if (!q.equals(searchQuery)) {
                        searchQuery = q;
                        // Rebuild list only, keep keyboard focus by delaying
                        ui.postDelayed(() -> {
                            if (currentChatId == null) showMainKeepSearch();
                        }, 450);
                    }
                }
            });
            searchBox.addView(search);
            searchBox.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
            topBar.addView(searchBox);
        }

        // Content takes all remaining height between top bar and nav.
        FrameLayout content = new FrameLayout(this);
        content.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        View page;
        switch (currentTab) {
            case "contacts": page = buildContactsPage(); break;
            case "moments": page = buildMomentsPage(); break;
            case "channels": page = buildChannelsPage(); break;
            case "settings": page = buildSettingsPage(); break;
            default: page = buildChatsPage(); break;
        }
        page.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(page);
        root.addView(topBar);
        root.addView(content);

        // Bottom nav
        LinearLayout nav = row();
        nav.setBackground(glassDrawable(26)); nav.setElevation(dp(10));
        pad(nav, 8, 6, 8, 8);
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        navLp.setMargins(dp(14), dp(6), dp(14), dp(12));
        nav.setLayoutParams(navLp);
        String[][] tabs = {
                {"chats", "0", "聊天"},
                {"contacts", "1", "联系人"},
                {"moments", "2", "动态"},
                {"channels", "3", "频道"},
                {"settings", "4", "设置"}
        };
        for (String[] tab : tabs) {
            LinearLayout item = col();
            item.setGravity(Gravity.CENTER);
            item.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            pad(item, 4, 6, 4, 4);
            boolean active = tab[0].equals(currentTab);
            if (active) item.setBackground(glassDrawable(16));
            LiquidGlass.IconView icon = new LiquidGlass.IconView(this,
                    Integer.parseInt(tab[1]), active ? GOLD_LIGHT : MUTED);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(25), dp(25));
            ilp.gravity = Gravity.CENTER_HORIZONTAL;
            icon.setLayoutParams(ilp);
            TextView label = tv(tab[2], 12, active ? GOLD_LIGHT : MUTED, active);
            label.setGravity(Gravity.CENTER);
            item.addView(icon);
            item.addView(label);
            final String key = tab[0];
            LiquidGlass.pressAnim(item);
            item.setOnClickListener(v -> { currentTab = key; showMain(); });
            nav.addView(item);
        }
        root.addView(nav);
        setScreen(root);
    }

    void showMainKeepSearch() {
        // Simple rebuild; search text is restored from searchQuery.
        showMain();
    }

    List<JSONObject> sortedChats(String filterType) {
        List<JSONObject> list = new ArrayList<>();
        JSONArray a = store.chats();
        for (int i = 0; i < a.length(); i++) {
            JSONObject c = a.optJSONObject(i);
            if (c == null) continue;
            String type = c.optString("type");
            if ("channels".equals(filterType) && !"channel".equals(type)) continue;
            if ("chats".equals(filterType) && "channel".equals(type)) continue;
            if (decoyMode && !"saved".equals(type) && !"bot".equals(type)) continue;
            if (c.optBoolean("hidden") && !hiddenUnlocked) continue;
            if (!searchQuery.trim().isEmpty()) {
                String q = searchQuery.trim().toLowerCase(Locale.ROOT);
                boolean hit = c.optString("title").toLowerCase(Locale.ROOT).contains(q)
                        || lastMessageText(c.optString("id")).toLowerCase(Locale.ROOT).contains(q);
                if (!hit) continue;
            }
            list.add(c);
        }
        Collections.sort(list, (x, y) -> {
            boolean px = x.optBoolean("pinned"), py = y.optBoolean("pinned");
            if (px != py) return px ? -1 : 1;
            boolean ax = x.optBoolean("archived"), ay = y.optBoolean("archived");
            if (ax != ay) return ax ? 1 : -1;
            return Long.compare(y.optLong("lastTs"), x.optLong("lastTs"));
        });
        return list;
    }

    JSONObject lastMessage(String chatId) {
        JSONArray a = store.messages();
        JSONObject best = null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject m = a.optJSONObject(i);
            if (m != null && chatId.equals(m.optString("chatId"))) {
                if (best == null || m.optLong("ts") >= best.optLong("ts")) best = m;
            }
        }
        return best;
    }

    String lastMessageText(String chatId) {
        JSONObject m = lastMessage(chatId);
        if (m == null) return "";
        switch (m.optString("kind")) {
            case "image": return "[图片]";
            case "video": return "[视频] " + m.optString("fileName");
            case "file": return "[文件] " + m.optString("fileName");
            case "voice": return "[语音] " + m.optInt("durationSec") + "\"";
            case "sticker": return m.optString("body");
            case "poll": return "[投票] " + m.optString("body");
            default: return m.optString("body");
        }
    }

    int unreadCount(String chatId) {
        JSONObject chat = store.findChat(chatId);
        if (chat != null && chat.optBoolean("manualUnread")) return Math.max(1, countUnread(chatId));
        return countUnread(chatId);
    }
    int countUnread(String chatId) {
        int n = 0;
        JSONArray a = store.messages();
        for (int i = 0; i < a.length(); i++) {
            JSONObject m = a.optJSONObject(i);
            if (m != null && chatId.equals(m.optString("chatId"))
                    && !m.optBoolean("mine") && !m.optBoolean("read")) n++;
        }
        return n;
    }

    View buildChatsPage() {
        return buildChatList("chats", true);
    }

    View buildChannelsPage() {
        return buildChatList("channels", false);
    }

    View buildChatList(String filter, boolean showFab) {
        FrameLayout frame = new FrameLayout(this);
        frame.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout list = col();
        pad(list, 12, 4, 12, 90);
        scroll.addView(list);
        frame.addView(scroll);

        if ("chats".equals(filter)) {
            HorizontalScrollView chipScroll = new HorizontalScrollView(this);
            LinearLayout chips = row();
            String[][] folders = {{"all","全部"},{"dm","私聊"},{"group","群聊"},{"channel","频道"},{"archived","归档"}};
            for (String[] f : folders) {
                boolean active = f[0].equals(folderFilter);
                Button chip = btn(f[1], active ? GOLD : CARD, active ? Color.parseColor("#1A1405") : TEXT);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.setMargins(0, 0, dp(8), 0);
                chip.setLayoutParams(clp);
                final String key = f[0];
                chip.setOnClickListener(v -> { folderFilter = key; showMain(); });
                chips.addView(chip);
            }
            chipScroll.addView(chips);
            list.addView(chipScroll);
            list.addView(spacer(10));
            if (!searchQuery.trim().isEmpty()) {
                String q = searchQuery.trim().toLowerCase(Locale.ROOT);
                java.util.List<JSONObject> hits = new ArrayList<>();
                JSONArray allMsgs = store.messages();
                for (int i = 0; i < allMsgs.length(); i++) {
                    JSONObject m = allMsgs.optJSONObject(i);
                    if (m != null && m.optString("body").toLowerCase(Locale.ROOT).contains(q)) hits.add(m);
                }
                if (!hits.isEmpty()) {
                    list.addView(tv("消息搜索结果（" + hits.size() + "）", 13, GOLD, true));
                    list.addView(spacer(6));
                    int shown = 0;
                    for (int i = hits.size() - 1; i >= 0 && shown < 20; i--, shown++) {
                        JSONObject m = hits.get(i);
                        JSONObject chat = store.findChat(m.optString("chatId"));
                        if (chat == null) continue;
                        LinearLayout hit = col();
                        hit.setBackground(glassDrawable(18));
                        pad(hit, 14, 10, 14, 10);
                        hit.addView(tv(chat.optString("title") + " · " + fmtTime(m.optLong("ts")), 12, GOLD, true));
                        TextView body = tv(m.optString("body"), 14, TEXT, false);
                        body.setSingleLine(true);
                        hit.addView(body);
                        final String cid = chat.optString("id");
                        hit.setOnClickListener(v -> openChat(cid));
                        list.addView(hit);
                        list.addView(spacer(6));
                    }
                    list.addView(spacer(6));
                }
            }
        }
        List<JSONObject> chats = sortedChats(filter);
        if ("chats".equals(filter) && !"all".equals(folderFilter)) {
            java.util.List<JSONObject> filtered = new ArrayList<>();
            for (JSONObject c : chats) {
                if ("archived".equals(folderFilter)) {
                    if (c.optBoolean("archived")) filtered.add(c);
                } else if (folderFilter.equals(c.optString("type"))) {
                    filtered.add(c);
                }
            }
            chats = filtered;
        }
        if (chats.isEmpty()) {
            LinearLayout emptyBox = col();
            emptyBox.setGravity(Gravity.CENTER_HORIZONTAL);
            pad(emptyBox, 24, 44, 24, 24);
            emptyBox.addView(tv("channels".equals(filter) ? "还没有频道" : "还没有聊天",
                    17, TEXT, true));
            emptyBox.addView(spacer(8));
            TextView empty = tv("channels".equals(filter)
                    ? "创建自己的频道，或粘贴邀请码加入别人的频道。"
                    : "加个好友就能开始聊：把你的邀请码发给朋友，或按 @用户名 / 手机号找人。",
                    13.5f, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            emptyBox.addView(empty);
            emptyBox.addView(spacer(16));
            Button act = goldBtn("channels".equals(filter) ? "创建频道" : "添加好友");
            act.setOnClickListener(v -> {
                if ("channels".equals(filter)) promptCreateChannel();
                else { currentTab = "contacts"; showMain(); }
            });
            emptyBox.addView(act);
            if (!"channels".equals(filter)) {
                emptyBox.addView(spacer(10));
                Button act2 = ghostBtn("我的邀请码");
                act2.setOnClickListener(v -> showMyInviteDialog());
                emptyBox.addView(act2);
            }
            list.addView(emptyBox);
        }
        for (JSONObject chat : chats) {
            list.addView(chatRow(chat));
            list.addView(spacer(8));
        }
        if (chatSelectMode) {
            LinearLayout bar = row();
            bar.setBackground(glassDrawable(18));
            pad(bar, 12, 10, 12, 10);
            bar.addView(tv("已选 " + selectedChatIds.size() + " 个聊天", 14, TEXT, true));
            View sp = new View(this); sp.setLayoutParams(lpWeight()); bar.addView(sp);
            Button act = goldBtn("操作");
            act.setOnClickListener(v -> showBulkChatActions());
            bar.addView(act);
            Button cancel = ghostBtn("取消");
            cancel.setOnClickListener(v -> { chatSelectMode=false; selectedChatIds.clear(); showMain(); });
            bar.addView(cancel);
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.gravity = Gravity.BOTTOM; blp.setMargins(dp(12),0,dp(12),dp(12));
            bar.setLayoutParams(blp);
            frame.addView(bar);
        }

        if (showFab || "channels".equals(filter)) {
            Button fab = btn("＋", GOLD, Color.parseColor("#1A1405"));
            fab.setTextSize(22);
            fab.setBackground(rounded(GOLD, 28));
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(56), dp(56));
            flp.gravity = Gravity.BOTTOM | Gravity.END;
            flp.setMargins(0, 0, dp(18), dp(18));
            fab.setLayoutParams(flp);
            fab.setOnClickListener(v -> showNewMenu());
            frame.addView(fab);
        }
        return frame;
    }

    View chatRow(JSONObject chat) {
        LinearLayout card = row();
        boolean selected = chatSelectMode && selectedChatIds.contains(chat.optString("id"));
        card.setBackground(rounded(selected ? CARD2 : chat.optBoolean("archived") ? BG2 : CARD, 16));
        pad(card, 14, 12, 14, 12);
        if (chatSelectMode) {
            TextView check = tv(selected ? "☑" : "☐", 22, selected ? GOLD : MUTED, true);
            pad(check, 0, 0, 10, 0);
            card.addView(check);
        }
        String title = chat.optString("title", "聊天");
        String type = chat.optString("type");
        String icon = "channel".equals(type) ? "频" : "group".equals(type) ? "群"
                : "bot".equals(type) ? "助" : "saved".equals(type) ? "藏" : null;
        if (icon != null) {
            TextView av = tv(icon, 19, GOLD_LIGHT, true);
            av.setGravity(Gravity.CENTER);
            av.setBackground(rounded(BG2, 24));
            av.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
            card.addView(av);
        } else {
            card.addView(avatar(title, 48));
        }
        LinearLayout mid = col();
        mid.setLayoutParams(lpWeight());
        pad(mid, 12, 0, 8, 0);
        LinearLayout titleRow = row();
        TextView t = tv(title, 16.5f, TEXT, true);
        t.setSingleLine(true);
        titleRow.addView(t);
        if (chat.optBoolean("pinned")) titleRow.addView(tv("  置顶", 11, GOLD, false));
        if (chat.optBoolean("muted")) titleRow.addView(tv("  静音", 11, MUTED, false));
        if (chat.optLong("disappearSec") > 0) titleRow.addView(tv("  阅后即焚", 11, GOLD, false));
        mid.addView(titleRow);
        String last = lastMessageText(chat.optString("id"));
        TextView preview = tv(last.isEmpty() ? chatSubtitle(chat) : last, 13.5f, MUTED, false);
        preview.setSingleLine(true);
        mid.addView(preview);
        card.addView(mid);

        LinearLayout right = col();
        right.setGravity(Gravity.END);
        JSONObject lm = lastMessage(chat.optString("id"));
        TextView time = tv(lm == null ? "" : fmtTime(lm.optLong("ts")), 11.5f, MUTED, false);
        right.addView(time);
        int unread = unreadCount(chat.optString("id"));
        if (unread > 0 && !chat.optBoolean("muted")) {
            TextView badge = tv(String.valueOf(unread), 11, Color.parseColor("#1A1405"), true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(rounded(GOLD, 10));
            pad(badge, 7, 1, 7, 1);
            right.addView(badge);
        }
        card.addView(right);

        final String chatId = chat.optString("id");
        LiquidGlass.pressAnim(card);
        card.setClickable(true);
        card.setLongClickable(true);
        View.OnClickListener rowClick = v -> {
            if (chatSelectMode) {
                if (!selectedChatIds.remove(chatId)) selectedChatIds.add(chatId);
                showMain();
            } else openChat(chatId);
        };
        View.OnLongClickListener rowLong = v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            showChatOptions(chat);
            return true;
        };
        card.setOnClickListener(rowClick);
        card.setOnLongClickListener(rowLong);
        attachRowTouchRecursive(card, rowClick, rowLong);
        return card;
    }

    String chatSubtitle(JSONObject chat) {
        switch (chat.optString("type")) {
            case "saved": return "保存给自己的内容";
            case "bot": return "发送 /help 查看命令";
            case "group": return chat.optJSONArray("members") == null ? "群聊"
                    : chat.optJSONArray("members").length() + " 位成员 · 端到端加密";
            case "channel": return "频道 · 端到端加密";
            default: return "端到端加密";
        }
    }

    void openChat(String chatId) {
        currentChatId = chatId;
        replyToId = null;
        editingId = null;
        emojiOpen = false;
        draft = store.findChat(chatId) == null ? "" : store.findChat(chatId).optString("draft", "");
        // mark read
        JSONArray a = store.messages();
        boolean changed = false;
        for (int i = 0; i < a.length(); i++) {
            JSONObject m = a.optJSONObject(i);
            if (m != null && chatId.equals(m.optString("chatId")) && !m.optBoolean("read")) {
                try { m.put("read", true); } catch (Exception ignored) {}
                changed = true;
            }
        }
        if (changed) store.save();
        showChat(chatId);
    }

    void showNewMenu() {
        String[] items = {"扫一扫加好友", "新建群聊", "新建频道", "添加好友（粘贴邀请码）", "加入群聊/频道（粘贴邀请码）", "我的二维码"};
        new AlertDialog.Builder(this)
                .setTitle("新建")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: startQrScan(); break;
                        case 1: promptCreateGroup(); break;
                        case 2: promptCreateChannel(); break;
                        case 3: promptAddContact(); break;
                        case 4: promptJoinByCode(); break;
                        case 5: showMyInviteDialog(); break;
                    }
                })
                .show();
    }

    // Row children (avatar/title/preview/badge) cover most of the card and
    // consumed touches, so card long-press never fired. Mirror bubble fix:
    // same click+long-click on every descendant.
    void attachRowTouchRecursive(View v, View.OnClickListener click,
                                 View.OnLongClickListener lng) {
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                c.setClickable(true);
                c.setLongClickable(true);
                c.setOnClickListener(click);
                c.setOnLongClickListener(lng);
                attachRowTouchRecursive(c, click, lng);
            }
        }
    }

    void markChatRead(String chatId, boolean read) {
        JSONArray a = store.messages();
        JSONObject lastIncoming = null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject m = a.optJSONObject(i);
            if (m != null && chatId.equals(m.optString("chatId")) && !m.optBoolean("mine")) {
                try { if (read) m.put("read", true); } catch (Exception ignored) {}
                if (lastIncoming == null || m.optLong("ts") >= lastIncoming.optLong("ts")) lastIncoming = m;
            }
        }
        JSONObject chat = store.findChat(chatId);
        try {
            if (chat != null) chat.put("manualUnread", !read);
            if (!read && lastIncoming != null) lastIncoming.put("read", false);
        } catch (Exception ignored) {}
    }

    void showBulkChatActions() {
        if (selectedChatIds.isEmpty()) { toast("先勾选聊天"); return; }
        String[] items = {"标记已读", "标记未读", "静音", "取消静音", "置顶", "取消置顶", "删除选中聊天", "清空选中记录"};
        new AlertDialog.Builder(this).setTitle("已选 " + selectedChatIds.size() + " 个聊天")
            .setItems(items, (d, which) -> {
                java.util.List<String> ids = new ArrayList<>(selectedChatIds);
                for (String id : ids) {
                    JSONObject c = store.findChat(id);
                    if (c == null) continue;
                    try {
                        switch (which) {
                            case 0: markChatRead(id, true); break;
                            case 1: markChatRead(id, false); break;
                            case 2: c.put("muted", true); break;
                            case 3: c.put("muted", false); break;
                            case 4: c.put("pinned", true); break;
                            case 5: c.put("pinned", false); break;
                            case 6: if (!"saved".equals(id) && !"bot".equals(id)) deleteChat(id); break;
                            case 7: clearChatHistory(id); break;
                        }
                    } catch (Exception ignored) {}
                }
                chatSelectMode = false; selectedChatIds.clear();
                store.save(); showMain();
            }).show();
    }

    void showChatOptions(JSONObject chat) {
        String id = chat.optString("id");
        boolean builtin = "saved".equals(id) || "bot".equals(id);
        List<String> items = new ArrayList<>();
        items.add(chat.optBoolean("pinned") ? "取消置顶" : "置顶聊天");
        items.add(chat.optBoolean("muted") ? "取消静音" : "静音");
        items.add(chat.optBoolean("archived") ? "取消归档" : "归档");
        items.add(unreadCount(id) > 0 ? "标记已读" : "标记未读");
        items.add("多选");
        items.add("阅后即焚设置");
        items.add("移动到文件夹");
        items.add("清空聊天记录");
        if (!builtin) items.add("删除聊天");
        new AlertDialog.Builder(this)
                .setTitle(chat.optString("title"))
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    try {
                        String item = items.get(which);
                        if (item.contains("置顶")) chat.put("pinned", !chat.optBoolean("pinned"));
                        else if (item.contains("静音")) chat.put("muted", !chat.optBoolean("muted"));
                        else if (item.contains("归档")) chat.put("archived", !chat.optBoolean("archived"));
                        else if (item.equals("标记已读")) markChatRead(id, true);
                        else if (item.equals("标记未读")) markChatRead(id, false);
                        else if (item.equals("多选")) {
                            chatSelectMode = true; selectedChatIds.clear(); selectedChatIds.add(id);
                            store.save(); showMain(); return;
                        }
                        else if (item.equals("阅后即焚设置")) { promptDisappearing(chat); return; }
                        else if (item.equals("移动到文件夹")) { promptFolder(chat); return; }
                        else if (item.equals("清空聊天记录")) clearChatHistory(id);
                        else if (item.equals("删除聊天")) deleteChat(id);
                    } catch (Exception ignored) {}
                    store.save();
                    refresh();
                })
                .show();
    }

    void promptDisappearing(JSONObject chat) {
        String[] labels = {"关闭", "30 秒", "5 分钟", "1 小时", "1 天", "1 周"};
        long[] secs = {0, 30, 300, 3600, 86400, 604800};
        new AlertDialog.Builder(this)
                .setTitle("阅后即焚（新消息）")
                .setItems(labels, (d, which) -> {
                    try { chat.put("disappearSec", secs[which]); } catch (Exception ignored) {}
                    store.save();
                    toast(secs[which] == 0 ? "已关闭阅后即焚" : "新消息将在 " + labels[which] + " 后消失");
                    refresh();
                })
                .show();
    }

    void clearChatHistory(String chatId) {
        JSONArray a = store.messages();
        for (int i = a.length() - 1; i >= 0; i--) {
            JSONObject m = a.optJSONObject(i);
            if (m != null && chatId.equals(m.optString("chatId"))) a.remove(i);
        }
        store.save();
    }

    void deleteChat(String chatId) {
        clearChatHistory(chatId);
        JSONArray a = store.chats();
        for (int i = a.length() - 1; i >= 0; i--) {
            JSONObject c = a.optJSONObject(i);
            if (c != null && chatId.equals(c.optString("id"))) a.remove(i);
        }
        if (chatId.equals(currentChatId)) currentChatId = null;
        store.save();
    }

    // ---------- chat screen ----------

    List<JSONObject> chatMessages(String chatId) {
        List<JSONObject> list = new ArrayList<>();
        JSONArray a = store.messages();
        for (int i = 0; i < a.length(); i++) {
            JSONObject m = a.optJSONObject(i);
            if (m != null && chatId.equals(m.optString("chatId"))) list.add(m);
        }
        Collections.sort(list, Comparator.comparingLong(m -> m.optLong("ts")));
        return list;
    }

    void showChat(String chatId) {
        JSONObject chat = store.findChat(chatId);
        if (chat == null) { showMain(); return; }
        if (!chat.optString("chatPinHash", "").isEmpty()
                && !chatUnlockedIds.contains(chatId)) {
            Extras.promptChatUnlock(this, chat);
            return;
        }
        currentChatId = chatId;
        if (editingId == null) draft = chat.optString("draft", "");
        LinearLayout root = col();
        root.setBackground(backdropDrawable());

        // Header
        LinearLayout header = row();
        header.setBackground(glassDrawable(0)); header.setElevation(dp(4));
        pad(header, 8, 10, 8, 10);
        Button back = btn("←", BG2, GOLD_LIGHT);
        back.setTextSize(20);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back);
        header.addView(avatarView(chat.optString("title", "聊"), 40, chat.optString("avatarMediaId", "")));
        LinearLayout titleCol = col();
        titleCol.setLayoutParams(lpWeight());
        pad(titleCol, 10, 0, 6, 0);
        TextView t = tv(chat.optString("title", "聊天"), 17, TEXT, true);
        t.setSingleLine(true);
        titleCol.addView(t);
        String sub = chatSubtitle(chat);
        if (chat.optLong("disappearSec") > 0) sub += " · 阅后即焚";
        TextView s = tv(sub, 12, MUTED, false);
        s.setSingleLine(true);
        titleCol.addView(s);
        header.addView(titleCol);
        if (!"saved".equals(chat.optString("type")) && !"bot".equals(chat.optString("type"))) {
            header.addView(iconBtn(LiquidGlass.IconView.PHONE, GOLD_LIGHT,
                    () -> startCall(chat, false)));
            View gap = new View(this);
            gap.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
            header.addView(gap);
            header.addView(iconBtn(LiquidGlass.IconView.VIDEO, GOLD_LIGHT,
                    () -> startCall(chat, true)));
        }
        Button menu = btn("⋮", BG2, GOLD_LIGHT);
        menu.setTextSize(20);
        menu.setOnClickListener(v -> showChatMenu(chat));
        header.addView(menu);
        root.addView(header);
        Extras.applyChatWallpaper(this, chat, root);
        Extras.addAnnouncementBar(this, chat, root);

        // Pinned message bar
        String pinnedId = chat.optString("pinnedMsgId", "");
        if (!pinnedId.isEmpty()) {
            JSONObject pm = store.findMessage(pinnedId);
            if (pm != null) {
                LinearLayout pinBar = row();
                pinBar.setBackground(glassDrawable(0));
                pad(pinBar, 16, 8, 16, 8);
                TextView pt = tv("置顶 · " + lastMessageTextPreview(pm), 13, GOLD_LIGHT, false);
                pt.setSingleLine(true);
                pt.setLayoutParams(lpWeight());
                pinBar.addView(pt);
                TextView close = tv("✕", 14, MUTED, false);
                close.setOnClickListener(v -> {
                    try { chat.put("pinnedMsgId", ""); } catch (Exception ignored) {}
                    store.save();
                    showChat(chatId);
                });
                pinBar.addView(close);
                root.addView(pinBar);
            }
        }

        // Messages
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout msgList = col();
        pad(msgList, 12, 12, 12, 12);
        scroll.addView(msgList);
        List<JSONObject> msgs = chatMessages(chatId);
        if (msgs.isEmpty()) {
            TextView empty = tv("端到端加密聊天。\n消息只在你和对方手机上能解密，中继只存密文。",
                    13.5f, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setBackground(rounded(CARD, 16));
            pad(empty, 18, 14, 18, 14);
            msgList.addView(empty);
        }
        String lastDay = "";
        for (JSONObject m : msgs) {
            String day = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(m.optLong("ts")));
            if (!day.equals(lastDay)) {
                lastDay = day;
                TextView dayTv = tv(day, 11.5f, MUTED, false);
                dayTv.setGravity(Gravity.CENTER);
                pad(dayTv, 0, 8, 0, 8);
                msgList.addView(dayTv);
            }
            if (m.optBoolean("deleted")) continue; // deleted = no trace
            msgList.addView(messageBubble(chat, m));
            msgList.addView(spacer(6));
        }
        root.addView(scroll);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));

        boolean channelReadOnly = "channel".equals(chat.optString("type"))
                && !myPub().equals(chat.optString("ownerPub", myPub()));
        if (channelReadOnly) {
            TextView ro = tv("频道只有创建者可以发言，你可以接收和转发消息", 13, MUTED, false);
            ro.setGravity(Gravity.CENTER);
            ro.setBackground(glassDrawable(0));
            pad(ro, 16, 14, 16, 14);
            root.addView(ro);
            setScreen(root);
            return;
        }

        // Reply / edit bar
        if (replyToId != null || editingId != null) {
            JSONObject target = store.findMessage(replyToId != null ? replyToId : editingId);
            LinearLayout bar = row();
            bar.setBackground(glassDrawable(0));
            pad(bar, 16, 8, 12, 8);
            TextView bt = tv((editingId != null ? "编辑：" : "回复：")
                    + (target == null ? "" : lastMessageTextPreview(target)), 13, GOLD_LIGHT, false);
            bt.setSingleLine(true);
            bt.setLayoutParams(lpWeight());
            bar.addView(bt);
            TextView close = tv("✕", 15, MUTED, false);
            close.setOnClickListener(v -> { replyToId = null; editingId = null; draft = ""; showChat(chatId); });
            bar.addView(close);
            root.addView(bar);
        }

        // Emoji panel
        if (emojiOpen) root.addView(buildEmojiPanel(chat));

        // Input bar
        LinearLayout inputBar = row();
        inputBar.setBackground(glassDrawable(26)); inputBar.setElevation(dp(10));
        pad(inputBar, 8, 8, 8, 8);
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.setMargins(dp(12), dp(4), dp(12), dp(12));
        inputBar.setLayoutParams(inputLp);
        Button emojiBtn = btn("表情", BG2, TEXT);
        emojiBtn.setTextSize(13);
        emojiBtn.setPadding(dp(8), dp(10), dp(8), dp(10));
        emojiBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT));
        emojiBtn.setOnClickListener(v -> { emojiOpen = !emojiOpen; showChat(chatId); });
        inputBar.addView(emojiBtn);
        Button attachBtn = btn("＋", BG2, TEXT);
        attachBtn.setTextSize(18);
        attachBtn.setPadding(dp(6), dp(8), dp(6), dp(8));
        attachBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.WRAP_CONTENT));
        attachBtn.setOnClickListener(v -> showAttachMenu(chat));
        inputBar.addView(attachBtn);

        EditText input = new EditText(this);
        input.setFocusable(true);
        input.setFocusableInTouchMode(true);
        input.setClickable(true);
        input.setLongClickable(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION);
        input.setHint(editingId != null ? "编辑消息" : "消息，点这里打字");
        input.setHintTextColor(MUTED);
        input.setTextColor(TEXT);
        input.setText(draft);
        input.setSelection(draft.length());
        input.setMaxLines(5);
        input.setBackground(glassDrawable(24));
        pad(input, 16, 10, 16, 10);
        input.setLayoutParams(lpWeight());
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable e) {
                draft = e.toString();
                try { chat.put("draft", draft); } catch (Exception ignored) {}
                // no disk write per keystroke: draft persists on send/pause
            }
        });
        if (voiceMode) {
            Button hold = btn("按住 说话", GOLD, Color.parseColor("#1A1405"));
            hold.setTextSize(16);
            hold.setPadding(dp(16), dp(12), dp(16), dp(12));
            hold.setLayoutParams(lpWeight());
            hold.setOnTouchListener((v, ev) -> {
                switch (ev.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        hold.setText("松开 发送 · 上滑取消");
                        startHoldRecord(chat, hold);
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE:
                        if (recordOverlayText != null) {
                            boolean cancel = ev.getY() < -dp(60);
                            recordOverlayText.setText(cancel
                                    ? "松开手指，取消发送"
                                    : "正在录音 " + ((System.currentTimeMillis() - recordStart) / 1000)
                                            + " 秒\n上滑取消，松开发送");
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL:
                        hold.setText("按住 说话");
                        finishHoldRecord(chat, ev.getY() < -dp(60)
                                || ev.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL);
                        return true;
                }
                return false;
            });
            inputBar.addView(hold);
        } else {
            inputBar.addView(input);
        }

        Button micBtn = btn(voiceMode ? "键盘" : "语音", BG2, TEXT);
        micBtn.setTextSize(13);
        micBtn.setPadding(dp(8), dp(10), dp(8), dp(10));
        micBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT));
        micBtn.setOnClickListener(v -> { voiceMode = !voiceMode; showChat(chatId); });
        inputBar.addView(micBtn);

        Button sendBtn = btn("发送", GOLD, Color.parseColor("#1A1405"));
        sendBtn.setTextSize(14);
        sendBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        sendBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(58), ViewGroup.LayoutParams.WRAP_CONTENT));
        sendBtn.setBackground(rounded(GOLD, 22));
        sendBtn.setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            if (text.isEmpty()) { toast("先输入内容"); return; }
            draft = "";
            try { chat.put("draft", ""); } catch (Exception ignored) {}
            if (editingId != null) {
                editMessage(chat, editingId, text);
                editingId = null;
            } else {
                sendText(chat, text, replyToId);
                replyToId = null;
            }
            emojiOpen = false;
            showChat(chatId);
        });
        if (!voiceMode) inputBar.addView(sendBtn);
        root.addView(inputBar);
        setScreen(root);
    }

    String lastMessageTextPreview(JSONObject m) {
        switch (m.optString("kind")) {
            case "image": return "[图片]";
            case "video": return "[视频] " + m.optString("fileName");
            case "file": return "[文件] " + m.optString("fileName");
            case "voice": return "[语音]";
            case "poll": return "[投票] " + m.optString("body");
            case "location": return "[位置] " + m.optString("address");
            case "contact": return "[名片] " + m.optString("cardName");
            default: return m.optString("body");
        }
    }

    View messageBubble(JSONObject chat, JSONObject m) {
        boolean mine = m.optBoolean("mine");
        boolean sticker = "sticker".equals(m.optString("kind"));
        LinearLayout wrap = col();
        wrap.setGravity(mine ? Gravity.END : Gravity.START);
        LinearLayout bubble = col();
        if (!sticker) {
            float r = dp(19);
            float[] radii = mine
                    ? new float[]{r, r, r, r, dp(5), dp(5), r, r}
                    : new float[]{r, r, r, r, r, r, dp(5), dp(5)};
            Drawable bg = mine
                    ? new LiquidGlass.GlassDrawable(radii,
                            Color.argb(235, 84, 168, 255), Color.argb(242, 29, 111, 209),
                            Color.argb(248, 18, 78, 158),
                            Color.argb(120, 255, 255, 255), 0.9f)
                    : new LiquidGlass.GlassDrawable(radii,
                            Color.argb(205, 66, 112, 190), Color.argb(226, 29, 58, 115),
                            Color.argb(240, 18, 40, 86),
                            Color.argb(52, 255, 255, 255), 0.5f);
            bubble.setBackground(bg);
            bubble.setElevation(dp(4));
            pad(bubble, 13, 9, 13, 8);
        } else {
            pad(bubble, 6, 2, 6, 2);
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMargins(mine ? dp(56) : 0, 0, mine ? 0 : dp(56), 0);
        bubble.setLayoutParams(blp);

        if (!mine && ("group".equals(chat.optString("type")) || "channel".equals(chat.optString("type")))) {
            TextView sender = tv(m.optString("senderName", "成员"), 12.5f, GOLD_LIGHT, true);
            bubble.addView(sender);
        }
        String replyTo = m.optString("replyTo", "");
        if (!replyTo.isEmpty()) {
            JSONObject rm = store.findMessage(replyTo);
            if (rm != null) {
                TextView rt = tv("↩ " + lastMessageTextPreview(rm), 12.5f,
                        mine ? GOLD_LIGHT : MUTED, false);
                rt.setSingleLine(true);
                rt.setBackground(rounded(Color.argb(60, 0, 0, 0), 8));
                pad(rt, 8, 4, 8, 4);
                bubble.addView(rt);
                bubble.addView(spacer(4));
            }
        }
        {
            switch (m.optString("kind")) {
                case "image": {
                    if (m.optBoolean("viewOnce") && !mine) {
                        Button vo = btn("🔒 阅后即焚照片 · 点按查看（仅一次）", CARD2, TEXT);
                        vo.setOnClickListener(v -> Extras.openViewOnce(this, chat, m));
                        bubble.addView(vo);
                        break;
                    }
                    byte[] bytes = store.getMedia(m.optString("mediaId"));
                    if (bytes != null) {
                        Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        if (bmp != null) {
                            ImageView iv = new ImageView(this);
                            iv.setImageBitmap(bmp);
                            iv.setAdjustViewBounds(true);
                            iv.setMaxWidth(dp(240));
                            iv.setLayoutParams(new LinearLayout.LayoutParams(dp(240),
                                    ViewGroup.LayoutParams.WRAP_CONTENT));
                            iv.setOnClickListener(v -> openMedia(m));
                            bubble.addView(iv);
                        }
                    } else {
                        bubble.addView(tv("🖼 图片（未下载）", 14, TEXT, false));
                    }
                    if (!m.optString("body").isEmpty()) bubble.addView(tv(m.optString("body"), 15, TEXT, false));
                    break;
                }
                case "video": {
                    if (m.optBoolean("viewOnce") && !mine) {
                        Button vo = btn("🔒 阅后即焚视频 · 点按查看（仅一次）", CARD2, TEXT);
                        vo.setOnClickListener(v -> Extras.openViewOnce(this, chat, m));
                        bubble.addView(vo);
                        break;
                    }
                    byte[] thumb = store.getMedia(m.optString("thumbMediaId"));
                    if (thumb != null) {
                        Bitmap tb = BitmapFactory.decodeByteArray(thumb, 0, thumb.length);
                        if (tb != null) {
                            ImageView iv = new ImageView(this);
                            iv.setImageBitmap(tb);
                            iv.setAdjustViewBounds(true);
                            iv.setLayoutParams(new LinearLayout.LayoutParams(dp(240),
                                    ViewGroup.LayoutParams.WRAP_CONTENT));
                            iv.setOnClickListener(v -> playVideo(m));
                            bubble.addView(iv);
                        }
                    }
                    int dur = m.optInt("durationSec");
                    TextView vt = tv("▶ 视频" + (dur > 0 ? " " + (dur / 60) + ":" + String.format(Locale.US, "%02d", dur % 60) : "")
                            + " · " + fmtSize(m.optLong("fileSize"))
                            + (m.optString("progress").isEmpty() ? "\n点按播放" : ""), 14.5f, TEXT, false);
                    vt.setOnClickListener(v -> playVideo(m));
                    bubble.addView(vt);
                    if (mine && m.optBoolean("chunkedFile")
                            && ("failed".equals(m.optString("status"))
                                || m.optInt("sentChunks") < m.optInt("totalChunks"))) {
                        Button resume = btn("▶ 继续发送（断点续传）", GOLD, Color.parseColor("#1A1405"));
                        resume.setOnClickListener(v -> dispatch(chat, m));
                        bubble.addView(spacer(6));
                        bubble.addView(resume);
                    }
                    break;
                }
                case "file": {
                    TextView ft = tv("📄 " + m.optString("fileName") + "\n" + fmtSize(m.optLong("fileSize")),
                            14.5f, TEXT, false);
                    ft.setOnClickListener(v -> openMedia(m));
                    bubble.addView(ft);
                    if (mine && m.optBoolean("chunkedFile")
                            && ("failed".equals(m.optString("status"))
                                || m.optInt("sentChunks") < m.optInt("totalChunks"))) {
                        Button resume = btn("▶ 继续发送（断点续传）", GOLD, Color.parseColor("#1A1405"));
                        resume.setOnClickListener(v -> dispatch(chat, m));
                        bubble.addView(spacer(6));
                        bubble.addView(resume);
                    }
                    break;
                }
                case "voice": {
                    Button play = btn("▶ 语音 " + m.optInt("durationSec") + "\""
                            + (!mine && !m.optBoolean("voicePlayed") ? "  ●未听" : ""),
                            mine ? BUBBLE_ME2 : CARD2, TEXT);
                    play.setOnClickListener(v -> playVoice(m, play));
                    bubble.addView(play);
                    break;
                }
                case "sticker": {
                    TextView st = tv(m.optString("body"), 52, TEXT, false);
                    bubble.addView(st);
                    break;
                }
                case "location": {
                    TextView lt = tv("📍 " + (m.optString("address").isEmpty()
                            ? String.format(Locale.US, "%.6f, %.6f", m.optDouble("lat"), m.optDouble("lng"))
                            : m.optString("address")) + "\n点按在地图打开", 14.5f, TEXT, false);
                    lt.setOnClickListener(v -> {
                        try {
                            Uri geo = Uri.parse("geo:" + m.optDouble("lat") + "," + m.optDouble("lng")
                                    + "?q=" + m.optDouble("lat") + "," + m.optDouble("lng"));
                            startActivity(new Intent(Intent.ACTION_VIEW, geo));
                        } catch (Exception e) { toast("没有地图应用"); }
                    });
                    bubble.addView(lt);
                    break;
                }
                case "contact": {
                    TextView ct = tv("👤 " + m.optString("cardName") + "\n点按添加为好友", 14.5f, TEXT, false);
                    ct.setOnClickListener(v -> {
                        String pub = m.optString("cardPub");
                        if (pub.isEmpty() || pub.equals(myPub())) { toast("这是你自己"); return; }
                        ensureContact(m.optString("cardName", "雄聊用户"), pub);
                        toast("已添加 " + m.optString("cardName"));
                    });
                    bubble.addView(ct);
                    break;
                }
                case "poll": {
                    bubble.addView(tv("📊 " + m.optString("body"), 15.5f, TEXT, true));
                    JSONArray options = m.optJSONArray("pollOptions");
                    JSONObject votes = m.optJSONObject("votes");
                    if (options != null) {
                        for (int i = 0; i < options.length(); i++) {
                            final int idx = i;
                            int count = votes == null ? 0 : votes.optInt(String.valueOf(i), 0);
                            Button opt = btn(options.optString(i) + "  ·  " + count + " 票",
                                    mine ? BUBBLE_ME2 : CARD2, TEXT);
                            opt.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                            opt.setOnClickListener(v -> votePoll(chat, m, idx));
                            bubble.addView(spacer(5));
                            bubble.addView(opt);
                        }
                    }
                    break;
                }
                default: {
                    TextView body = tv(m.optString("body"), 15.5f, TEXT, false);
                    // NOT selectable: selectable TextView swallows long-press, bubble menu never opens.
                    // Text selection is available via long-press menu -> 选择文字.
                    TgFeatures.applyFormatting(this, body, m);
                    if (chat.optBoolean("linkPreview", true)) Extras.linkify(this, body, body.getText().toString());
                    bubble.addView(body);
                }
            }
        }
        // reactions
        JSONObject reactions = m.optJSONObject("reactions");
        if (reactions != null && reactions.length() > 0) {
            StringBuilder sb = new StringBuilder();
            java.util.Iterator<String> keys = reactions.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (sb.length() > 0) sb.append("  ");
                sb.append(k).append(" ").append(reactions.optInt(k));
            }
            bubble.addView(tv(sb.toString(), 13, GOLD_LIGHT, false));
        }
        // meta line
        String meta = fmtTime(m.optLong("ts"));
        if (m.optBoolean("edited")) meta += " · 已编辑";
        if (!m.optString("effect").isEmpty()) meta = m.optString("effect") + " · " + meta;
        if (m.optLong("expiresAt") > 0) meta += " · ⏳";
        if (!m.optString("progress").isEmpty()) meta += " · " + m.optString("progress");
        if (mine) {
            String status = m.optString("status", "sent");
            meta += "  " + ("sending".equals(status) ? "🕐"
                    : "scheduled".equals(status) ? "⏰定时"
                    : "failed".equals(status) ? "⚠️" : "✓");
        }
        TextView metaTv = tv(meta, 11, mine ? GOLD_LIGHT : MUTED, false);
        metaTv.setGravity(Gravity.END);
        bubble.addView(metaTv);

        bubble.setClickable(true);
        bubble.setLongClickable(true);
        View.OnLongClickListener msgLong = v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            showMessageMenu(chat, m);
            return true;
        };
        bubble.setOnLongClickListener(msgLong);
        attachLongClickRecursive(bubble, msgLong);
        wrap.addView(bubble);
        return wrap;
    }

    // Children (text/image/buttons) otherwise consume the touch and the bubble
    // long-press never fires. Attach the same long-click to every descendant;
    // their click listeners still work for tap.
    void attachLongClickRecursive(View v, View.OnLongClickListener l) {
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                c.setLongClickable(true);
                c.setOnLongClickListener(l);
                attachLongClickRecursive(c, l);
            }
        }
    }

    View buildEmojiPanel(JSONObject chat) {
        String[] emojis = {"😀","😂","🥰","😎","🤔","😴","😭","😡","👍","👎","❤️","🔥",
                "🎉","👏","🙏","💯","🐻","🦁","🌙","⭐","🍵","🎵","⚽","🚀",
                "😅","🤣","😊","🙂","😉","😍","🤩","😘","🥺","😱","🤯","🥳",
                "👌","✌️","🤝","💪","🙌","👀","💡","📌","✅","❌","⚠️","🔒"};
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(glassDrawable(24));
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(190)));
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(8);
        pad(grid, 10, 8, 10, 8);
        for (String e : emojis) {
            TextView t = tv(e, 26, TEXT, false);
            t.setGravity(Gravity.CENTER);
            pad(t, 4, 8, 4, 8);
            t.setOnClickListener(v -> {
                draft = draft + e;
                showChat(chat.optString("id"));
            });
            t.setOnLongClickListener(v -> {
                sendSticker(chat, e);
                emojiOpen = false;
                showChat(chat.optString("id"));
                return true;
            });
            grid.addView(t);
        }
        Button stickerBtn = goldBtn("表情包（自己添加 / 发送）");
        stickerBtn.setOnClickListener(v -> Extras.showStickers(this, chat));
        LinearLayout box0 = col();
        box0.addView(stickerBtn);
        TextView hint = tv("点按插入表情，长按作为贴纸发送", 11.5f, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        LinearLayout box = col();
        box.addView(box0);
        box.addView(grid);
        box.addView(hint);
        scroll.addView(box);
        return scroll;
    }

    void startCall(JSONObject chat, boolean video) {
        String type = chat.optString("type");
        if ("dm".equals(type)) {
            String peerPub = chat.optString("peerPub");
            if (CallManager.isBusy()) { toast("正在通话中"); return; }
            startActivity(CallManager.outgoingIntent(this, peerPub, chat.optString("title"), video));
            return;
        }
        if ("group".equals(type) || "channel".equals(type)) {
            JSONArray members = chat.optJSONArray("members");
            java.util.List<String> pubs = new ArrayList<>();
            java.util.List<String> names = new ArrayList<>();
            if (members != null) {
                for (int i = 0; i < members.length(); i++) {
                    String pub = members.optString(i);
                    if (pub.isEmpty() || pub.equals(myPub())) continue;
                    JSONObject c = store.findContact(pub);
                    pubs.add(pub);
                    names.add(c == null ? "成员 " + Crypto.fingerprint(pub).substring(0, 8)
                            : c.optString("name"));
                }
            }
            if (pubs.isEmpty()) { toast("群里还没有其他成员"); return; }
            new AlertDialog.Builder(this)
                    .setTitle(video ? "选择视频通话成员" : "选择语音通话成员")
                    .setMessage("当前版本支持一对一通话，群通话请先选择一位成员。")
                    .setItems(names.toArray(new String[0]), (d, which) -> {
                        if (CallManager.isBusy()) { toast("正在通话中"); return; }
                        startActivity(CallManager.outgoingIntent(
                                this, pubs.get(which), names.get(which), video));
                    })
                    .show();
            return;
        }
        toast("这个聊天不支持通话");
    }

    void showChatMenu(JSONObject chat) {
        String type = chat.optString("type");
        List<String> items = new ArrayList<>();
        items.add("聊天信息");
        if ("group".equals(type) || "channel".equals(type)) items.add("设置群/频道头像");
        if ("group".equals(type) || "channel".equals(type)) items.add("成员管理");
        items.add("阅后即焚设置");
        items.add(chat.optBoolean("pinned") ? "取消置顶" : "置顶聊天");
        items.add(chat.optBoolean("muted") ? "取消静音" : "静音");
        items.add("导出加密消息包");
        items.add("导入加密消息包");
        items.add("局域网直连发送（输入对方 IP）");
        items.add("清空聊天记录");
        Extras.addChatMenuItems(this, chat, items);
        if (!"saved".equals(type) && !"bot".equals(type)) items.add("删除聊天");
        new AlertDialog.Builder(this)
                .setTitle(chat.optString("title"))
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    String item = items.get(which);
                    try {
                        switch (item) {
                            case "聊天信息": showChatInfo(chat); break;
                            case "设置群/频道头像": promptAvatar(chat); break;
                            case "成员管理": promptGroupMembers(chat); break;
                            case "阅后即焚设置": promptDisappearing(chat); break;
                            case "置顶聊天": case "取消置顶":
                                chat.put("pinned", !chat.optBoolean("pinned")); store.save(); refresh(); break;
                            case "静音": case "取消静音":
                                chat.put("muted", !chat.optBoolean("muted")); store.save(); refresh(); break;
                            case "导出加密消息包": exportChatBundle(chat); break;
                            case "导入加密消息包": promptImportBundle(); break;
                            case "局域网直连发送（输入对方 IP）": promptLanSend(chat); break;
                            case "清空聊天记录": clearChatHistory(chat.optString("id")); refresh(); break;
                            case "删除聊天": deleteChat(chat.optString("id")); showMain(); break;
                            default: Extras.handleChatMenu(this, chat, item); break;
                        }
                    } catch (Exception ignored) {}
                })
                .show();
    }

    void showChatInfo(JSONObject chat) {
        StringBuilder sb = new StringBuilder();
        sb.append("类型：").append(chatSubtitle(chat)).append("\n");
        if ("dm".equals(chat.optString("type"))) {
            sb.append("对方指纹：\n").append(Crypto.fingerprint(chat.optString("peerPub"))).append("\n\n");
            sb.append("请当面或通过可信渠道核对指纹，确认没有被冒充。");
        } else if ("group".equals(chat.optString("type")) || "channel".equals(chat.optString("type"))) {
            JSONArray members = chat.optJSONArray("members");
            sb.append("成员数：").append(members == null ? 0 : members.length()).append("\n");
            sb.append("邀请码可以分享给想加入的人，拿到邀请码的人能读这个")
                    .append("channel".equals(chat.optString("type")) ? "频道" : "群聊")
                    .append("之后的消息，请谨慎分享。");
        } else {
            sb.append("本地聊天，内容只存在这台手机上。");
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(chat.optString("title"))
                .setMessage(sb.toString())
                .setPositiveButton("关闭", null);
        if ("group".equals(chat.optString("type")) || "channel".equals(chat.optString("type"))) {
            b.setNeutralButton("成员管理", (d, w) -> promptGroupMembers(chat));
        }
        b.show();
    }

    String groupInviteCode(JSONObject chat) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", chat.optString("id"));
            o.put("title", chat.optString("title"));
            o.put("type", chat.optString("type"));
            o.put("key", chat.optString("groupKey"));
            o.put("ownerPub", chat.optString("ownerPub", myPub()));
            o.put("ownerName", myName());
            o.put("inviteId", chat.optString("inviteId", ""));
            o.put("inviteExpiresAt", chat.optLong("inviteExpiresAt", 0));
            o.put("inviteMaxUses", chat.optInt("inviteMaxUses", 0));
            o.put("joinApproval", chat.optBoolean("joinApproval"));
            String prefix = "channel".equals(chat.optString("type")) ? "XLCH1." : "XLGR1.";
            return prefix + Crypto.b64url(o.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return "";
        }
    }

    // ---------- messaging engine ----------

    JSONObject newMessage(JSONObject chat, String kind, String body, boolean mine) {
        JSONObject m = new JSONObject();
        try {
            m.put("id", Store.newId());
            m.put("chatId", chat.optString("id"));
            m.put("kind", kind);
            m.put("body", body == null ? "" : body);
            m.put("mine", mine);
            m.put("senderName", mine ? myName() : chat.optString("title"));
            if (mine) m.put("senderPub", myPub());
            m.put("ts", System.currentTimeMillis());
            m.put("read", mine);
            m.put("status", mine ? "sending" : "received");
            long disappear = chat.optLong("disappearSec");
            if (disappear > 0) m.put("expiresAt", System.currentTimeMillis() + disappear * 1000);
        } catch (Exception ignored) {}
        return m;
    }

    void addMessage(JSONObject chat, JSONObject m) {
        store.messages().put(m);
        try {
            chat.put("lastTs", m.optLong("ts"));
        } catch (Exception ignored) {}
        store.save();
    }

    void sendText(JSONObject chat, String text, String replyTo) {
        if (!Extras.checkSlowMode(this, chat)) return;
        JSONObject m = newMessage(chat, "text", text, true);
        Extras.decorateOutgoing(this, chat, m);
        try {
            if (replyTo != null) m.put("replyTo", replyTo);
        } catch (Exception ignored) {}
        addMessage(chat, m);
        dispatch(chat, m);
        if ("bot".equals(chat.optString("type"))) botReply(text);
    }

    void sendSticker(JSONObject chat, String emoji) {
        JSONObject m = newMessage(chat, "sticker", emoji, true);
        addMessage(chat, m);
        dispatch(chat, m);
    }

    JSONObject payloadFor(JSONObject chat, JSONObject m) {
        JSONObject p = new JSONObject();
        try {
            p.put("type", "msg");
            p.put("id", m.optString("id"));
            p.put("chatType", chat.optString("type"));
            p.put("chatId", chat.optString("id"));
            p.put("chatTitle", chat.optString("title"));
            p.put("kind", m.optString("kind"));
            p.put("body", m.optString("body"));
            p.put("ts", m.optLong("ts"));
            p.put("replyTo", m.optString("replyTo", ""));
            p.put("fileName", m.optString("fileName", ""));
            p.put("fileSize", m.optLong("fileSize"));
            p.put("durationSec", m.optInt("durationSec"));
            p.put("lat", m.optDouble("lat", 0));
            p.put("lng", m.optDouble("lng", 0));
            p.put("address", m.optString("address", ""));
            p.put("cardName", m.optString("cardName", ""));
            p.put("cardPub", m.optString("cardPub", ""));
            if (m.has("pollOptions")) p.put("pollOptions", m.optJSONArray("pollOptions"));
            if (m.optBoolean("viewOnce")) p.put("viewOnce", true);
            if (m.optBoolean("silent")) p.put("silent", true);
            if (!m.optString("effect").isEmpty()) p.put("effect", m.optString("effect"));
            if (m.has("quizAnswer")) { p.put("quizAnswer", m.optInt("quizAnswer")); p.put("quizExplain", m.optString("quizExplain","")); }
            if (!m.optString("topic").isEmpty()) p.put("topic", m.optString("topic"));
            if (!m.optString("threadId").isEmpty()) p.put("threadId", m.optString("threadId"));
            if (m.optLong("liveUntil") > 0) p.put("liveUntil", m.optLong("liveUntil"));
            if (m.optBoolean("anon")) p.put("anon", true);
            long disappear = chat.optLong("disappearSec");
            if (disappear > 0) p.put("disappearSec", disappear);
            // Inline media up to ~256KB so relays can carry it.
            String mediaId = m.optString("mediaId", "");
            if (!mediaId.isEmpty()) {
                byte[] bytes = store.getMedia(mediaId);
                if (bytes != null && bytes.length <= 200 * 1024) {
                    p.put("mediaB64", Crypto.b64(bytes));
                } else if (bytes != null) {
                    p.put("mediaTooLarge", true);
                }
            }
        } catch (Exception ignored) {}
        return p;
    }

    /** Encrypt and deliver a message via relay + LAN. Updates status.
     *  Media over ~200KB is sent as encrypted file-chunk payloads
     *  (~1MB raw per chunk) so files up to 20MB work over the relay. */
    void dispatch(JSONObject chat, JSONObject m) {
        String type = chat.optString("type");
        if ("saved".equals(type) || "bot".equals(type)) {
            setStatus(m, "sent");
            return;
        }
        if (m.optLong("scheduledAt", 0) > System.currentTimeMillis()) {
            setStatus(m, "scheduled");
            return;
        }
        if (m.optBoolean("chunkedFile")) {
            dispatchLargeFile(chat, m);
            return;
        }
        new Thread(() -> {
            boolean ok = false;
            try {
                java.util.List<JSONObject> payloads = new ArrayList<>();
                JSONObject payload = payloadFor(chat, m);
                String mediaId = m.optString("mediaId", "");
                byte[] mediaBytes = mediaId.isEmpty() ? null : store.getMedia(mediaId);
                if (mediaBytes != null && mediaBytes.length > 200 * 1024) {
                    payload.remove("mediaB64");
                    payload.put("mediaChunked", true);
                    payload.put("mediaSize", mediaBytes.length);
                    payloads.add(payload);
                    int chunkSize = 1024 * 1024;
                    int total = (mediaBytes.length + chunkSize - 1) / chunkSize;
                    for (int i = 0; i < total; i++) {
                        int from = i * chunkSize;
                        int to = Math.min(mediaBytes.length, from + chunkSize);
                        JSONObject chunk = new JSONObject();
                        chunk.put("type", "file-chunk");
                        chunk.put("msgId", m.optString("id"));
                        chunk.put("chatId", chat.optString("id"));
                        chunk.put("chatType", type);
                        chunk.put("index", i);
                        chunk.put("total", total);
                        chunk.put("dataB64", Crypto.b64(
                                java.util.Arrays.copyOfRange(mediaBytes, from, to)));
                        payloads.add(chunk);
                        final int done = i + 1;
                        ui.post(() -> {
                            try { m.put("progress", done + "/" + total); } catch (Exception ignored) {}
                            store.save();
                            if (chat.optString("id").equals(currentChatId)) showChat(currentChatId);
                        });
                    }
                } else {
                    payloads.add(payload);
                }
                for (JSONObject p : payloads) {
                    if (sendPayloadToChat(chat, p)) ok = true;
                }
            } catch (Exception ignored) {}
            final boolean delivered = ok;
            ui.post(() -> {
                try { m.remove("progress"); } catch (Exception ignored) {}
                setStatus(m, delivered ? "sent" : "failed");
                if (chat.optString("id").equals(currentChatId)) showChat(currentChatId);
            });
        }).start();
    }

    boolean sendPayloadToChat(JSONObject chat, JSONObject payload) {
        String type = chat.optString("type");
        boolean ok = false;
        try {
            if ("dm".equals(type)) {
                String peerPub = chat.optString("peerPub");
                String bundle = Crypto.encryptTo(myPriv(), myPub(), myName(), peerPub, payload);
                ok = deliverBundle(bundle, peerPub);
            } else if ("group".equals(type) || "channel".equals(type)) {
                byte[] key = Crypto.unb64(chat.optString("groupKey"));
                String bundle = Crypto.encryptGroup(key, myPub(), myName(),
                        chat.optString("id"), payload, myPriv());
                JSONArray members = chat.optJSONArray("members");
                if (members != null) {
                    for (int i = 0; i < members.length(); i++) {
                        String memberPub = members.optString(i);
                        if (memberPub.isEmpty() || memberPub.equals(myPub())) continue;
                        if (deliverBundle(bundle, memberPub)) ok = true;
                    }
                }
                if (members == null || members.length() <= 1) ok = true;
            }
        } catch (Exception ignored) {}
        return ok;
    }

    void dispatchScheduled() {
        try {
            JSONArray scheduled = store.scheduled();
            long now = System.currentTimeMillis();
            for (int i = scheduled.length() - 1; i >= 0; i--) {
                JSONObject item = scheduled.optJSONObject(i);
                if (item == null) continue;
                if (item.optLong("at") <= now) {
                    scheduled.remove(i);
                    JSONObject chat = store.findChat(item.optString("chatId"));
                    JSONObject m = store.findMessage(item.optString("msgId"));
                    if (chat != null && m != null) {
                        try {
                            m.put("scheduledAt", 0);
                            m.put("status", "sending");
                        } catch (Exception ignored) {}
                        store.save();
                        dispatch(chat, m);
                    }
                }
            }
            store.save();
        } catch (Exception ignored) {}
    }

    boolean deliverBundle(String bundle, String recipientPub) {
        boolean ok = false;
        JSONObject contact = store.findContact(recipientPub);
        if (store.settings().optBoolean("lanEnabled", true) && contact != null) {
            String ip = contact.optString("lanIp", "");
            if (!ip.isEmpty() && Net.lanSend(ip, bundle)) ok = true;
        }
        if (store.settings().optBoolean("relayEnabled", true)) {
            JSONArray relays = store.settings().optJSONArray("relays");
            if (relays != null) {
                for (int i = 0; i < relays.length(); i++) {
                    String relay = relays.optString(i).trim();
                    if (relay.isEmpty()) continue;
                    if (Net.relayPublishLong(relay, Net.topicFor(recipientPub), bundle)) {
                        ok = true;
                        break;
                    }
                }
            }
        }
        return ok;
    }

    void setStatus(JSONObject m, String status) {
        try { m.put("status", status); } catch (Exception ignored) {}
        store.save();
    }

    void editMessage(JSONObject chat, String msgId, String newText) {
        JSONObject m = store.findMessage(msgId);
        if (m == null) return;
        try {
            m.put("body", newText);
            m.put("edited", true);
        } catch (Exception ignored) {}
        store.save();
        sendControl(chat, "edit", msgId, newText);
    }

    void sendControl(JSONObject chat, String controlType, String targetId, String value) {
        String type = chat.optString("type");
        if ("saved".equals(type) || "bot".equals(type)) return;
        new Thread(() -> {
            try {
                JSONObject p = new JSONObject();
                p.put("type", controlType);
                p.put("targetId", targetId);
                p.put("value", value);
                p.put("chatId", chat.optString("id"));
                p.put("chatType", type);
                p.put("ts", System.currentTimeMillis());
                if ("dm".equals(type)) {
                    String peerPub = chat.optString("peerPub");
                    deliverBundle(Crypto.encryptTo(myPriv(), myPub(), myName(), peerPub, p), peerPub);
                } else {
                    byte[] key = Crypto.unb64(chat.optString("groupKey"));
                    String bundle = Crypto.encryptGroup(key, myPub(), myName(),
                            chat.optString("id"), p, myPriv());
                    JSONArray members = chat.optJSONArray("members");
                    if (members != null) {
                        for (int i = 0; i < members.length(); i++) {
                            String mp = members.optString(i);
                            if (!mp.isEmpty() && !mp.equals(myPub())) deliverBundle(bundle, mp);
                        }
                    }
                }
            } catch (Exception ignored) {}
        }).start();
    }

    void votePoll(JSONObject chat, JSONObject m, int idx) {
        try {
            JSONObject votes = m.optJSONObject("votes");
            if (votes == null) { votes = new JSONObject(); m.put("votes", votes); }
            String k = String.valueOf(idx);
            votes.put(k, votes.optInt(k, 0) + 1);
            store.save();
            sendControl(chat, "vote", m.optString("id"), k);
            if (m.has("quizAnswer")) toast(idx == m.optInt("quizAnswer") ? "答对了！" + m.optString("quizExplain") : "答错了，正确答案是第 " + (m.optInt("quizAnswer")+1) + " 个。" + m.optString("quizExplain"));
            showChat(chat.optString("id"));
        } catch (Exception ignored) {}
    }

    void botReply(String text) {
        if (Extras.botCommand(this, text)) return;
        String reply;
        String cmd = text.trim().toLowerCase(Locale.ROOT);
        if (cmd.startsWith("/help") || cmd.equals("帮助")) {
            reply = "我是雄聊小助手，只在你的手机本地运行，不联网。\n\n可用命令：\n/help 查看帮助\n/id 查看我的身份指纹\n/invite 查看我的邀请码\n/relay 查看中继状态\n/privacy 隐私说明\n/call 通话说明\n/vault 密码库说明\n/time 当前时间";
        } else if (cmd.startsWith("/id")) {
            reply = "你的身份指纹：\n" + Crypto.fingerprint(myPub()) + "\n昵称：" + myName();
        } else if (cmd.startsWith("/invite")) {
            reply = "你的邀请码（发给朋友添加你）：\n" + inviteCode();
        } else if (cmd.startsWith("/relay")) {
            reply = "雄聊本身不需要 VPN。默认多个公共中继自动切换，设置→中继服务器列表可测速和添加自定义中继；同一 Wi-Fi 直连不经过中继。如果你的网络挡住所有公共中继，离线送达会失败，需换中继或换网络。\n\n中继：" + (store.settings().optBoolean("relayEnabled", true) ? "已启用" : "已关闭")
                    + "\n" + store.settings().optJSONArray("relays")
                    + "\n局域网直连：" + (store.settings().optBoolean("lanEnabled", true) ? "已启用" : "已关闭")
                    + "\n本机局域网 IP：" + Net.localIp();
        } else if (cmd.startsWith("/privacy")) {
            reply = "隐私模型：\n· 可用手机号/邮箱/用户名+密码注册（无验证码），也可免注册\n· 消息和通话端到端加密，中继只存密文\n· 已读、正在输入、在线状态、最后上线默认全部关闭\n· 本地数据和密码库用 Android Keystore 加密\n· 没有广告和追踪代码";
        } else if (cmd.startsWith("/call")) {
            reply = "语音/视频通话：在私聊右上角点右上角电话或视频图标即可。通话走 WebRTC 端到端加密，信令经加密中继。同一 Wi-Fi 最稳；移动数据下靠 STUN/TURN 穿透，个别网络可能接不通。";
        } else if (cmd.startsWith("/vault")) {
            reply = "密码库在设置页：注册密码和恢复码会自动存入，指纹/面容或 PIN 解锁，可导出加密备份。密码只存在你手机上，别人打不开，你也打不开别人的。";
        } else if (cmd.startsWith("/time")) {
            reply = "现在是 " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        } else {
            reply = "收到。你可以发送 /help 查看我能做什么。提醒：我是本地机器人，你发的消息不会离开这台手机。";
        }
        JSONObject chat = store.findChat("bot");
        JSONObject m = newMessage(chat, "text", reply, false);
        try { m.put("senderName", "雄聊小助手"); m.put("read", true); } catch (Exception ignored) {}
        ui.postDelayed(() -> {
            addMessage(chat, m);
            if ("bot".equals(currentChatId)) showChat("bot");
        }, 350);
    }

    // ---------- incoming bundles ----------

    void startTransports() {
        if (transportsStarted || store == null || !store.hasIdentity()) return;
        transportsStarted = true;
        // Never block entry/login on transports: start after UI settles.
        ui.postDelayed(() -> {
            try { startTransportsInner(); }
            catch (Throwable t) { slog("传输启动失败：" + t); }
        }, 400);
    }

    void startTransportsInner() {
        if (store.settings().optBoolean("lanEnabled", true)) {
            Net.startLanServer((bundle, source) -> ui.post(() -> processBundle(bundle, source)));
            Net.startDiscoveryListener(myPub(), (name, pub, ip) -> ui.post(() -> {
                discovered.put(pub, new String[]{name, ip});
                JSONObject c = store.findContact(pub);
                if (c != null && c.optString("lanIp", "").isEmpty()) {
                    try { c.put("lanIp", ip); } catch (Exception ignored) {}
                    store.save();
                }
            }));
            Net.discoveryBroadcast(myName(), myPub());
        }
        RelayService.start(this);
        republishDiscoveryCard(false);
        FileTransfer.startP2pServer(this, new FileTransfer.IncomingHandler() {
            @Override public void onIncomingFile(String senderPub, String senderName,
                                                 JSONObject header, File assembled) {
                ui.post(() -> {
                    try {
                        ensureContact(senderName, senderPub);
                        JSONObject chat = createDmChat(senderPub, senderName);
                        if (store.findMessage(header.optString("msgId")) == null) {
                            JSONObject m = new JSONObject();
                            m.put("id", header.optString("msgId"));
                            m.put("chatId", chat.optString("id"));
                            m.put("kind", header.optString("msgKind", "file"));
                            m.put("body", "");
                            m.put("mine", false);
                            m.put("senderName", senderName);
                            m.put("senderPub", senderPub);
                            m.put("ts", header.optLong("ts", System.currentTimeMillis()));
                            m.put("read", chat.optString("id").equals(currentChatId));
                            m.put("status", "received");
                            m.put("fileName", header.optString("fileName"));
                            m.put("fileSize", header.optLong("fileSize"));
                            m.put("chunkedFile", true);
                            m.put("totalChunks", header.optInt("total"));
                            m.put("sha256", header.optString("sha256"));
                            addMessage(chat, m);
                        }
                        if (!RelayService.appInForeground) {
                            postNotification(senderName, "[文件] " + header.optString("fileName"), header.optString("msgId"));
                        } else {
                            toast(senderName + " 直连发来文件：" + header.optString("fileName"));
                        }
                        refresh();
                    } catch (Exception ignored) {}
                });
            }
            @Override public void onProgress(String msgId, int done, int total) {
                ui.post(() -> {
                    JSONObject m = store.findMessage(msgId);
                    if (m != null) {
                        try { m.put("progress", "直连接收中 " + done + "/" + total); }
                        catch (Exception ignored) {}
                        store.save();
                        if (m.optString("chatId").equals(currentChatId)) showChat(currentChatId);
                    }
                });
            }
        });
        // Relay polling fallback (service streams in realtime; this is a
        // low-frequency safety net, dedupe makes overlaps harmless)
        new Thread(() -> {
            while (true) {
                try {
                    if (store.hasIdentity() && store.settings().optBoolean("relayEnabled", true)) {
                        JSONArray relays = store.settings().optJSONArray("relays");
                        long since = store.root.optLong("relaySince", 0);
                        long newest = since;
                        if (relays != null) {
                            for (int i = 0; i < relays.length(); i++) {
                                String relay = relays.optString(i).trim();
                                if (relay.isEmpty()) continue;
                                long n = Net.relayPoll(relay, Net.topicFor(myPub()), since,
                                        (bundle, source) -> ui.post(() -> processBundle(bundle, source)));
                                if (n > newest) newest = n;
                            }
                        }
                        if (newest > since) {
                            try { store.root.put("relaySince", newest); } catch (Exception ignored) {}
                            store.save();
                        }
                    }
                    Thread.sleep(60000);
                } catch (Exception ignored) {
                    try { Thread.sleep(60000); } catch (Exception ignored2) {}
                }
            }
        }).start();
    }

    void processBundle(String bundleJson, String source) {
        try {
            String hash = Crypto.sha256Hex(bundleJson);
            JSONArray seen = store.root.optJSONArray("seenBundles");
            if (seen == null) { seen = new JSONArray(); store.root.put("seenBundles", seen); }
            for (int i = 0; i < seen.length(); i++) {
                if (hash.equals(seen.optString(i))) return;
            }
            seen.put(hash);
            while (seen.length() > 500) seen.remove(0);
            store.save();

            JSONObject bundle = new JSONObject(bundleJson);
            String kind = bundle.optString("kind");
            JSONObject payload = null;
            JSONObject groupChat = null;
            if ("dm".equals(kind)) {
                payload = Crypto.decryptDm(myPriv(), bundle);
                if (payload != null && myPub().equals(payload.optString("_senderPub"))) return;
            } else if ("group".equals(kind)) {
                groupChat = store.findChat(bundle.optString("gid"));
                if (groupChat == null) return;
                payload = Crypto.decryptGroup(Crypto.unb64(groupChat.optString("groupKey")), bundle);
            }
            if (payload == null) return;
            try { payload.put("_bundleTs", bundle.optLong("ts", System.currentTimeMillis())); }
            catch (Exception ignored) {}
            String senderPub = payload.optString("_senderPub", bundle.optString("from"));
            String senderName = payload.optString("_senderName", bundle.optString("name", "雄聊用户"));
            applyPayload(payload, senderPub, senderName, groupChat);
        } catch (Exception ignored) {}
    }

    void applyPayload(JSONObject p, String senderPub, String senderName, JSONObject groupChat) {
        try {
            String type = p.optString("type");
            if ("friend-request".equals(type)) {
                if (store.findContact(senderPub) == null) {
                    JSONArray reqs = store.root.optJSONArray("friendRequests");
                    if (reqs == null) { reqs = new JSONArray(); store.root.put("friendRequests", reqs); }
                    boolean exists = false;
                    for (int i = 0; i < reqs.length(); i++) {
                        JSONObject r = reqs.optJSONObject(i);
                        if (r != null && senderPub.equals(r.optString("pub"))) exists = true;
                    }
                    if (!exists) {
                        JSONObject r = new JSONObject();
                        r.put("pub", senderPub);
                        r.put("name", senderName);
                        if (!p.optString("avatarB64").isEmpty())
                            r.put("avatarB64", p.optString("avatarB64"));
                        r.put("ts", System.currentTimeMillis());
                        reqs.put(r);
                        store.save();
                    }
                    if (!RelayService.appInForeground) {
                        postNotification("好友请求", senderName + " 想添加你为好友");
                    } else {
                        toast(senderName + " 发来好友请求，去联系人页处理");
                    }
                    refresh();
                }
                return;
            }
            if ("group-invite".equals(type) || "channel-invite".equals(type)) {
                String gid = p.optString("chatId");
                if (store.findChat(gid) == null) {
                    JSONObject chat = new JSONObject();
                    chat.put("id", gid);
                    chat.put("type", "channel-invite".equals(type) ? "channel" : "group");
                    chat.put("title", p.optString("chatTitle"));
                    chat.put("groupKey", p.optString("groupKey"));
                    chat.put("members", p.optJSONArray("members"));
                    chat.put("ownerPub", p.optString("ownerPub"));
                    chat.put("lastTs", System.currentTimeMillis());
                    store.chats().put(chat);
                    store.save();
                    toast("已加入：" + p.optString("chatTitle"));
                }
                refresh();
                return;
            }

            if (type.startsWith("call-")) {
                handleCallPayload(p, senderPub, senderName);
                return;
            }
            if ("moment".equals(type)) {
                if (findMoment(p.optString("momentId")) == null) {
                    JSONObject moment = new JSONObject();
                    moment.put("id", p.optString("momentId"));
                    moment.put("authorPub", senderPub);
                    moment.put("authorName", senderName);
                    moment.put("body", p.optString("body"));
                    moment.put("ts", p.optLong("ts", System.currentTimeMillis()));
                    moment.put("likes", new JSONArray());
                    moment.put("comments", new JSONArray());
                    String mb64 = p.optString("mediaB64", "");
                    if (!mb64.isEmpty()) moment.put("mediaId", store.putMedia(Crypto.unb64(mb64)));
                    store.moments().put(moment);
                    store.save();
                    if (!RelayService.appInForeground) {
                        postNotification(senderName + " 发布了动态", p.optString("body"));
                    }
                    refresh();
                }
                return;
            }
            if ("moment-like".equals(type)) {
                JSONObject moment = findMoment(p.optString("momentId"));
                if (moment != null) {
                    JSONArray likes = moment.optJSONArray("likes");
                    if (likes == null) { likes = new JSONArray(); moment.put("likes", likes); }
                    boolean exists = false;
                    for (int i = 0; i < likes.length(); i++) {
                        if (senderPub.equals(likes.optString(i))) exists = true;
                    }
                    if (!exists) likes.put(senderPub);
                    store.save();
                    refresh();
                }
                return;
            }
            if ("moment-comment".equals(type)) {
                JSONObject moment = findMoment(p.optString("momentId"));
                if (moment != null) {
                    JSONArray comments = moment.optJSONArray("comments");
                    if (comments == null) { comments = new JSONArray(); moment.put("comments", comments); }
                    JSONObject c = new JSONObject();
                    c.put("name", senderName);
                    c.put("pub", senderPub);
                    c.put("body", p.optString("body"));
                    c.put("ts", System.currentTimeMillis());
                    comments.put(c);
                    store.save();
                    refresh();
                }
                return;
            }
            if ("group-rekey".equals(type)) {
                JSONObject gc = store.findChat(p.optString("chatId"));
                if (gc != null) {
                    gc.put("groupKey", p.optString("groupKey"));
                    gc.put("members", p.optJSONArray("members"));
                    store.save();
                    toast("群密钥已更新：" + gc.optString("title"));
                    refresh();
                }
                return;
            }
            if ("file-meta".equals(type)) {
                JSONObject fc = groupChat;
                if (fc == null) {
                    fc = store.dmChatFor(senderPub);
                    if (fc == null) {
                        ensureContact(senderName, senderPub);
                        fc = createDmChat(senderPub, senderName);
                    }
                }
                if (store.findMessage(p.optString("msgId")) == null) {
                    JSONObject fm = new JSONObject();
                    fm.put("id", p.optString("msgId"));
                    fm.put("chatId", fc.optString("id"));
                    fm.put("kind", p.optString("kind", "file"));
                    fm.put("body", "");
                    fm.put("mine", false);
                    fm.put("senderName", senderName);
                    fm.put("senderPub", senderPub);
                    fm.put("ts", p.optLong("ts", System.currentTimeMillis()));
                    fm.put("read", fc.optString("id").equals(currentChatId));
                    fm.put("status", "received");
                    fm.put("durationSec", p.optInt("durationSec"));
                    if (p.optBoolean("viewOnce")) fm.put("viewOnce", true);
                    String thumbB64 = p.optString("thumbB64", "");
                    if (!thumbB64.isEmpty()) fm.put("thumbMediaId", store.putMedia(Crypto.unb64(thumbB64)));
                    fm.put("fileName", p.optString("fileName"));
                    fm.put("fileSize", p.optLong("fileSize"));
                    fm.put("chunkedFile", true);
                    fm.put("totalChunks", p.optInt("total"));
                    fm.put("sha256", p.optString("sha256"));
                    fm.put("progress", "接收中 0/" + p.optInt("total"));
                    addMessage(fc, fm);
                    if (!RelayService.appInForeground && !fc.optBoolean("muted")) {
                        postNotification(senderName, ("video".equals(p.optString("kind")) ? "[视频] " : "[文件] ") + p.optString("fileName"), p.optString("msgId"));
                    }
                }
                refresh();
                return;
            }
            if ("file-chunk2".equals(type)) {
                handleLargeChunk(p, senderPub);
                return;
            }
            if ("file-ack".equals(type)) {
                JSONObject fm = store.findMessage(p.optString("msgId"));
                if (fm != null) {
                    fm.put("ackBitmap", p.optString("bitmap"));
                    fm.put("ackReceived", p.optInt("received"));
                    if (p.optInt("received") >= fm.optInt("totalChunks")
                            && fm.optInt("totalChunks") > 0) {
                        fm.put("status", "sent");
                        fm.remove("progress");
                    }
                    store.save();
                    refresh();
                }
                return;
            }
            if ("file-chunk".equals(type)) {
                handleFileChunk(p);
                return;
            }

            JSONObject chat = groupChat;
            if (chat == null) {
                chat = store.dmChatFor(senderPub);
                if (chat == null) {
                    ensureContact(senderName, senderPub);
                    chat = createDmChat(senderPub, senderName);
                }
            }

            if (Extras.handlePayload(this, p, senderPub, senderName, groupChat)) {
                return;
            }
            if ("edit".equals(type)) {
                JSONObject m = store.findMessage(p.optString("targetId"));
                if (m != null && !m.optBoolean("mine")) {
                    m.put("body", p.optString("value"));
                    m.put("edited", true);
                    store.save();
                    refresh();
                }
                return;
            }
            if ("delete".equals(type)) {
                // Delete-for-everyone: no time limit, no trace left.
                // Authorized: the message's own sender, or group/channel
                // owner/admin deleting a member's message.
                JSONObject m = store.findMessage(p.optString("targetId"));
                if (m != null) {
                    boolean bySender = senderPub.equals(m.optString("senderPub"))
                            || (!m.optBoolean("mine") && m.optString("senderPub").isEmpty());
                    boolean byAdmin = groupChat != null
                            && (senderPub.equals(groupChat.optString("ownerPub"))
                                || jsonArrayContains(groupChat.optJSONArray("admins"), senderPub));
                    if (bySender || byAdmin) {
                        deleteMessageNoTrace(m);
                        refresh();
                    }
                }
                return;
            }
            if ("reaction".equals(type)) {
                JSONObject m = store.findMessage(p.optString("targetId"));
                if (m != null) {
                    addReaction(m, p.optString("value"));
                    store.save();
                    refresh();
                }
                return;
            }
            if ("vote".equals(type)) {
                JSONObject m = store.findMessage(p.optString("targetId"));
                if (m != null) {
                    JSONObject votes = m.optJSONObject("votes");
                    if (votes == null) { votes = new JSONObject(); m.put("votes", votes); }
                    String k = p.optString("value");
                    votes.put(k, votes.optInt(k, 0) + 1);
                    store.save();
                    refresh();
                }
                return;
            }
            if (!"msg".equals(type)) return;
            if (store.findMessage(p.optString("id")) != null) return;

            ensureContact(senderName, senderPub);
            JSONObject m = new JSONObject();
            m.put("id", p.optString("id", Store.newId()));
            m.put("chatId", chat.optString("id"));
            m.put("kind", p.optString("kind", "text"));
            m.put("body", p.optString("body"));
            m.put("mine", false);
            m.put("senderName", senderName);
            m.put("senderPub", senderPub);
            m.put("ts", p.optLong("ts", System.currentTimeMillis()));
            m.put("read", chat.optString("id").equals(currentChatId));
            m.put("status", "received");
            m.put("replyTo", p.optString("replyTo", ""));
            m.put("fileName", p.optString("fileName", ""));
            m.put("fileSize", p.optLong("fileSize"));
            m.put("durationSec", p.optInt("durationSec"));
            if (p.has("pollOptions")) m.put("pollOptions", p.optJSONArray("pollOptions"));
            if (!p.optString("effect").isEmpty()) m.put("effect", p.optString("effect"));
            if (p.has("quizAnswer")) { m.put("quizAnswer", p.optInt("quizAnswer")); m.put("quizExplain", p.optString("quizExplain","")); }
            long disappear = p.optLong("disappearSec", chat.optLong("disappearSec"));
            if (disappear > 0) m.put("expiresAt", System.currentTimeMillis() + disappear * 1000);
            m.put("lat", p.optDouble("lat", 0));
            m.put("lng", p.optDouble("lng", 0));
            m.put("address", p.optString("address", ""));
            m.put("cardName", p.optString("cardName", ""));
            m.put("cardPub", p.optString("cardPub", ""));
            if (p.optBoolean("viewOnce")) m.put("viewOnce", true);
            if (!p.optString("topic").isEmpty()) m.put("topic", p.optString("topic"));
            if (!p.optString("threadId").isEmpty()) m.put("threadId", p.optString("threadId"));
            if (p.optLong("liveUntil") > 0) m.put("liveUntil", p.optLong("liveUntil"));
            if (p.optBoolean("anon")) { m.put("anon", true); m.put("senderName", "频道"); }
            String mediaB64 = p.optString("mediaB64", "");
            if (!mediaB64.isEmpty()) {
                m.put("mediaId", store.putMedia(Crypto.unb64(mediaB64)));
            } else if (p.optBoolean("mediaChunked")) {
                m.put("progress", "接收中…");
            } else if (p.optBoolean("mediaTooLarge")) {
                m.put("body", (m.optString("body") + "\n（文件较大，正在分片传输或请用加密包发送）").trim());
            }
            addMessage(chat, m);
            Extras.maybeAutoReply(this, chat, m);
            if (!p.optBoolean("silent") && !chat.optBoolean("muted") && !chat.optString("id").equals(currentChatId)) {
                if (RelayService.appInForeground) {
                    toast(senderName + " 发来新消息");
                } else {
                    postNotification(senderName, lastMessageTextPreview(m), m.optString("id"));
                }
            }
            refresh();
        } catch (Exception ignored) {}
    }

    void addReaction(JSONObject m, String emoji) {
        try {
            JSONObject r = m.optJSONObject("reactions");
            if (r == null) { r = new JSONObject(); m.put("reactions", r); }
            r.put(emoji, r.optInt(emoji, 0) + 1);
        } catch (Exception ignored) {}
    }

    JSONObject ensureContact(String name, String pub) {
        JSONObject c = store.findContact(pub);
        if (c == null) {
            c = new JSONObject();
            try {
                c.put("name", name);
                c.put("pub", pub);
                c.put("addedAt", System.currentTimeMillis());
            } catch (Exception ignored) {}
            store.contacts().put(c);
            store.save();
        }
        return c;
    }

    JSONObject createDmChat(String peerPub, String title) {
        JSONObject chat = store.dmChatFor(peerPub);
        if (chat != null) return chat;
        chat = new JSONObject();
        try {
            chat.put("id", Store.newId());
            chat.put("type", "dm");
            chat.put("title", title);
            chat.put("peerPub", peerPub);
            chat.put("lastTs", System.currentTimeMillis());
        } catch (Exception ignored) {}
        store.chats().put(chat);
        store.save();
        return chat;
    }

    // ---------- contacts page ----------

    View buildContactsPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout list = col();
        pad(list, 16, 14, 16, 24);
        scroll.addView(list);

        LinearLayout actions = row();
        Button myInvite = goldBtn("我的邀请码");
        myInvite.setLayoutParams(lpWeight());
        myInvite.setOnClickListener(v -> showMyInviteDialog());
        actions.addView(myInvite);
        actions.addView(spacer(0));
        LinearLayout actions2 = row();
        Button add = ghostBtn("添加好友");
        LinearLayout.LayoutParams alp = lpWeight();
        alp.setMargins(dp(10), 0, 0, 0);
        add.setLayoutParams(alp);
        add.setOnClickListener(v -> promptAddContact());
        actions.addView(add);
        list.addView(actions);
        list.addView(spacer(10));
        Button searchAccount = ghostBtn("按手机号 / 邮箱 / 用户名找人");
        searchAccount.setOnClickListener(v -> promptSearchAccount());
        list.addView(searchAccount);
        list.addView(spacer(8));
        Button republish = ghostBtn("重新发布我的名片（让别人能按手机号找到我）");
        republish.setOnClickListener(v -> republishDiscoveryCard(true));
        list.addView(republish);
        list.addView(spacer(12));
        JSONArray freqs = store.root.optJSONArray("friendRequests");
        if (freqs != null && freqs.length() > 0) {
            list.addView(tv("好友请求", 15, GOLD, true));
            list.addView(spacer(6));
            for (int i = 0; i < freqs.length(); i++) {
                JSONObject r = freqs.optJSONObject(i);
                if (r == null) continue;
                LinearLayout card = row();
                card.setBackground(rounded(CARD, 16));
                pad(card, 14, 10, 14, 10);
                card.addView(avatar(r.optString("name"), 42));
                LinearLayout mid = col();
                mid.setLayoutParams(lpWeight());
                pad(mid, 12, 0, 8, 0);
                mid.addView(tv(r.optString("name"), 15.5f, TEXT, true));
                mid.addView(tv("想添加你为好友", 12.5f, MUTED, false));
                card.addView(mid);
                final JSONObject req = r;
                Button accept = goldBtn("接受");
                accept.setOnClickListener(v -> {
                    ensureContact(req.optString("name"), req.optString("pub"));
                    sendFriendRequest(req.optString("pub"), req.optString("name"));
                    JSONArray arr = store.root.optJSONArray("friendRequests");
                    if (arr != null) {
                        for (int j = arr.length() - 1; j >= 0; j--) {
                            JSONObject x = arr.optJSONObject(j);
                            if (x != null && req.optString("pub").equals(x.optString("pub"))) arr.remove(j);
                        }
                    }
                    store.save();
                    toast("已添加 " + req.optString("name"));
                    JSONObject chat = createDmChat(req.optString("pub"), req.optString("name"));
                    openChat(chat.optString("id"));
                });
                card.addView(accept);
                list.addView(card);
                list.addView(spacer(8));
            }
            list.addView(spacer(6));
        }

        if (!discovered.isEmpty()) {
            list.addView(tv("局域网发现的雄聊用户", 13, GOLD, true));
            list.addView(spacer(6));
            for (Map.Entry<String, String[]> e : discovered.entrySet()) {
                if (store.findContact(e.getKey()) != null) continue;
                LinearLayout card = row();
                card.setBackground(rounded(CARD, 16));
                pad(card, 14, 10, 14, 10);
                card.addView(avatar(e.getValue()[0], 42));
                LinearLayout mid = col();
                mid.setLayoutParams(lpWeight());
                pad(mid, 12, 0, 8, 0);
                mid.addView(tv(e.getValue()[0], 15.5f, TEXT, true));
                mid.addView(tv("局域网 " + e.getValue()[1], 12.5f, MUTED, false));
                card.addView(mid);
                Button addBtn = goldBtn("添加");
                final String pub = e.getKey();
                final String name = e.getValue()[0];
                final String ip = e.getValue()[1];
                addBtn.setOnClickListener(v -> {
                    JSONObject c = ensureContact(name, pub);
                    try { c.put("lanIp", ip); } catch (Exception ignored) {}
                    store.save();
                    toast("已添加 " + name);
                    showMain();
                });
                card.addView(addBtn);
                list.addView(card);
                list.addView(spacer(8));
            }
            list.addView(spacer(6));
        }

        JSONArray contacts = store.contacts();
        if (contacts.length() == 0) {
            LinearLayout emptyBox = col();
            emptyBox.setGravity(Gravity.CENTER_HORIZONTAL);
            pad(emptyBox, 24, 36, 24, 24);
            emptyBox.addView(tv("还没有联系人", 17, TEXT, true));
            emptyBox.addView(spacer(8));
            TextView empty = tv("把你的邀请码发给朋友，或粘贴朋友的邀请码添加。不需要手机号，对方也不用注册。",
                    13.5f, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            emptyBox.addView(empty);
            emptyBox.addView(spacer(16));
            Button act = goldBtn("复制我的邀请码");
            act.setOnClickListener(v -> showMyInviteDialog());
            emptyBox.addView(act);
            emptyBox.addView(spacer(10));
            Button act2 = ghostBtn("粘贴邀请码添加");
            act2.setOnClickListener(v -> promptAddContact());
            emptyBox.addView(act2);
            list.addView(emptyBox);
        }
        for (int i = 0; i < contacts.length(); i++) {
            JSONObject c = contacts.optJSONObject(i);
            if (c == null) continue;
            if (!searchQuery.trim().isEmpty()
                    && !c.optString("name").toLowerCase(Locale.ROOT)
                            .contains(searchQuery.trim().toLowerCase(Locale.ROOT))) continue;
            LinearLayout card = row();
            card.setBackground(rounded(CARD, 16));
            pad(card, 14, 11, 14, 11);
            card.addView(avatarView(c.optString("name"), 46, c.optString("avatarMediaId", "")));
            LinearLayout mid = col();
            mid.setLayoutParams(lpWeight());
            pad(mid, 12, 0, 8, 0);
            mid.addView(tv(c.optString("name"), 16, TEXT, true));
            mid.addView(tv(Crypto.fingerprint(c.optString("pub")), 11.5f, MUTED, false));
            card.addView(mid);
            TextView arrow = tv("›", 22, MUTED, false);
            card.addView(arrow);
            final JSONObject contact = c;
            card.setClickable(true); card.setLongClickable(true);
            View.OnClickListener cClick = v -> {
                JSONObject chat = createDmChat(contact.optString("pub"), contact.optString("name"));
                openChat(chat.optString("id"));
            };
            View.OnLongClickListener cLong = v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                showContactMenu(contact); return true;
            };
            card.setOnClickListener(cClick);
            card.setOnLongClickListener(cLong);
            attachRowTouchRecursive(card, cClick, cLong);
            list.addView(card);
            list.addView(spacer(8));
        }
        return scroll;
    }

    void showContactMenu(JSONObject contact) {
        String[] items = {"发消息", "语音通话", "视频通话", "查看指纹", "设置局域网 IP", "重命名", "删除联系人"};
        new AlertDialog.Builder(this)
                .setTitle(contact.optString("name"))
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: {
                            JSONObject chat = createDmChat(contact.optString("pub"), contact.optString("name"));
                            openChat(chat.optString("id"));
                            break;
                        }
                        case 1: {
                            JSONObject chat = createDmChat(contact.optString("pub"), contact.optString("name"));
                            startCall(chat, false);
                            break;
                        }
                        case 2: {
                            JSONObject chat = createDmChat(contact.optString("pub"), contact.optString("name"));
                            startCall(chat, true);
                            break;
                        }
                        case 3:
                            new AlertDialog.Builder(this)
                                    .setTitle("身份指纹")
                                    .setMessage(contact.optString("name") + "\n\n"
                                            + Crypto.fingerprint(contact.optString("pub"))
                                            + "\n\n请当面或通过可信渠道核对，防止冒充。")
                                    .setPositiveButton("关闭", null)
                                    .show();
                            break;
                        case 4: promptLanIp(contact); break;
                        case 5: promptRenameContact(contact); break;
                        case 6: {
                            JSONArray a = store.contacts();
                            for (int i = a.length() - 1; i >= 0; i--) {
                                JSONObject c = a.optJSONObject(i);
                                if (c != null && contact.optString("pub").equals(c.optString("pub"))) a.remove(i);
                            }
                            store.save();
                            showMain();
                            break;
                        }
                    }
                })
                .show();
    }

    void promptLanIp(JSONObject contact) {
        EditText input = new EditText(this);
        input.setHint("例如 192.168.1.23");
        input.setText(contact.optString("lanIp", ""));
        new AlertDialog.Builder(this)
                .setTitle("局域网 IP")
                .setMessage("同一 Wi-Fi 下可以直接点对点发送，不经过中继。对方可以在设置里看到自己的局域网 IP。")
                .setView(input)
                .setPositiveButton("保存", (d, w) -> {
                    try { contact.put("lanIp", input.getText().toString().trim()); } catch (Exception ignored) {}
                    store.save();
                    toast("已保存");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void promptRenameContact(JSONObject contact) {
        EditText input = new EditText(this);
        input.setText(contact.optString("name"));
        new AlertDialog.Builder(this)
                .setTitle("重命名")
                .setView(input)
                .setPositiveButton("保存", (d, w) -> {
                    try { contact.put("name", input.getText().toString().trim()); } catch (Exception ignored) {}
                    JSONObject chat = store.dmChatFor(contact.optString("pub"));
                    if (chat != null) {
                        try { chat.put("title", input.getText().toString().trim()); } catch (Exception ignored) {}
                    }
                    store.save();
                    refresh();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void showMyInviteDialog() {
        String code = inviteCode();
        LinearLayout box = col();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        pad(box, 24, 12, 24, 4);
        Bitmap qr = qrBitmap("xiongliao://invite?code=" + Uri.encode(code), 640);
        if (qr != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(qr);
            iv.setBackground(rounded(Color.WHITE, 16));
            pad(iv, 12, 12, 12, 12);
            iv.setLayoutParams(new LinearLayout.LayoutParams(dp(220), dp(220)));
            box.addView(iv);
            box.addView(spacer(12));
        }
        TextView fp = tv("我的指纹\n" + Crypto.fingerprint(myPub()), 13, MUTED, false);
        fp.setGravity(Gravity.CENTER);
        box.addView(fp);
        box.addView(spacer(10));
        TextView codeTv = tv(code, 11, TEXT, false);
        codeTv.setTextIsSelectable(true);
        codeTv.setBackground(rounded(BG2, 12));
        pad(codeTv, 12, 10, 12, 10);
        box.addView(codeTv);
        box.addView(spacer(10));
        Button saveQr = ghostBtn("保存二维码到相册");
        saveQr.setOnClickListener(v -> saveQrToGallery(qr));
        box.addView(saveQr);
        Button shareQr = ghostBtn("分享二维码图片");
        shareQr.setOnClickListener(v -> shareQrImage(qr));
        box.addView(shareQr);
        new AlertDialog.Builder(this)
                .setTitle("我的二维码 · " + myName())
                .setView(box)
                .setPositiveButton("复制邀请码", (d, w) -> copyText("雄聊邀请码", code))
                .setNeutralButton("分享", (d, w) -> shareText("加我雄聊好友，邀请码：\n" + code))
                .setNegativeButton("关闭", null)
                .show();
    }

    void startQrScan() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            new AlertDialog.Builder(this)
                    .setTitle("允许使用相机？")
                    .setMessage("雄聊需要相机权限才能扫一扫加好友。不允许也可以粘贴邀请码添加。")
                    .setPositiveButton("允许", (d, w) ->
                            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA_PERM))
                    .setNeutralButton("粘贴邀请码", (d, w) -> promptAddContact())
                    .setNegativeButton("暂不", null).show();
            return;
        }
        try {
            startActivityForResult(new Intent(this, QrScanActivity.class), REQ_QR_SCAN);
        } catch (Exception e) {
            toast("相机打不开，改用粘贴邀请码");
            promptAddContact();
        }
    }

    void handleScannedText(String text) {
        QrParse.Result r = QrParse.parse(text);
        switch (r.kind) {
            case QrParse.INVITE: {
                String name = "";
                try {
                    JSONObject o = new JSONObject(new String(
                            Crypto.unb64url(r.value.substring(4)), StandardCharsets.UTF_8));
                    name = o.optString("name", "雄聊用户");
                } catch (Exception ignored) {}
                String fname = name;
                new AlertDialog.Builder(this).setTitle("添加好友")
                        .setMessage("扫到好友邀请码" + (fname.isEmpty() ? "" : "：" + fname)
                                + "\n确认添加并发送好友请求？")
                        .setPositiveButton("添加", (d, w) -> addContactByCode(r.value))
                        .setNegativeButton("取消", null).show();
                break;
            }
            case QrParse.HANDLE: Extras.searchHandle(this, r.value); break;
            case QrParse.GROUP: case QrParse.CHANNEL: joinByCode(r.value); break;
            default:
                new AlertDialog.Builder(this).setTitle("没认出来")
                        .setMessage("这个二维码不是雄聊好友/群/频道码。\n\n内容：" + text)
                        .setPositiveButton("粘贴邀请码添加", (d, w) -> promptAddContact())
                        .setNegativeButton("关闭", null).show();
        }
    }

    void saveQrToGallery(Bitmap qr) {
        if (qr == null) { toast("二维码生成失败"); return; }
        try {
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, "xiongliao-qr-" + System.currentTimeMillis() + ".png");
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            if (android.os.Build.VERSION.SDK_INT >= 29)
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/雄聊");
            Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("no uri");
            try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
                qr.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            toast("二维码已保存到相册");
        } catch (Exception e) { toast("保存失败"); }
    }

    void shareQrImage(Bitmap qr) {
        if (qr == null) { toast("二维码生成失败"); return; }
        try {
            File f = new File(getCacheDir(), "share/xiongliao-qr.png");
            f.getParentFile().mkdirs();
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                qr.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            Uri uri = Uri.parse("content://com.xiongliao.app.share/" + f.getName());
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("image/png");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "分享我的雄聊二维码"));
        } catch (Exception e) { toast("分享失败"); }
    }

    void pickStickerFromAlbum() {
        try {
            Intent i = new Intent(Intent.ACTION_PICK,
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
            startActivityForResult(i, REQ_STICKER_PICK);
        } catch (Exception e) { toast("打不开相册"); }
    }

    void takeStickerPhoto() {
        try {
            startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_STICKER_CAMERA);
        } catch (Exception e) { toast("打不开相机"); }
    }

    void saveCustomSticker(Bitmap bmp) {
        if (bmp == null) { toast("没拿到图片"); return; }
        // center square crop, max 512
        int side = Math.min(bmp.getWidth(), bmp.getHeight());
        Bitmap cropped = Bitmap.createBitmap(bmp,
                (bmp.getWidth() - side) / 2, (bmp.getHeight() - side) / 2, side, side);
        if (side > 512) cropped = Bitmap.createScaledBitmap(cropped, 512, 512, true);
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(cropped);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(200), dp(200)));
        LinearLayout box = col();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        pad(box, 20, 12, 20, 4);
        box.addView(iv);
        EditText pack = glassInput("表情包名字（例如 大雄专属）", false);
        box.addView(spacer(8));
        box.addView(pack);
        Bitmap fc = cropped;
        new AlertDialog.Builder(this).setTitle("添加为表情（已裁成正方形）")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    try {
                        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        fc.compress(Bitmap.CompressFormat.JPEG, 88, out);
                        JSONObject st = new JSONObject();
                        st.put("id", java.util.UUID.randomUUID().toString());
                        st.put("mediaId", store.putMedia(out.toByteArray()));
                        String name = pack.getText().toString().trim();
                        st.put("pack", name.isEmpty() ? "我的表情" : name);
                        st.put("fav", false);
                        Extras.customStickers(this).put(st);
                        store.save();
                        toast("表情已添加，在表情包里发送");
                    } catch (Exception e) { toast("保存失败"); }
                })
                .setNegativeButton("取消", null).show();
    }

    void promptAddContact() {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText input = new EditText(this);
        input.setHint("粘贴 XL1. 开头的邀请码");
        input.setMinLines(3);
        String clip = clipboardText();
        if (clip.startsWith("XL1.")) input.setText(clip);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("添加好友")
                .setView(box)
                .setPositiveButton("添加", (d, w) -> handleScannedText(input.getText().toString().trim()))
                .setNeutralButton("扫一扫", (d, w) -> startQrScan())
                .setNegativeButton("取消", null)
                .show();
    }

    void addContactByCode(String code) {
        try {
            if (code.contains("code=")) {
                code = Uri.decode(code.substring(code.indexOf("code=") + 5));
            }
            if (!code.startsWith("XL1.")) throw new Exception("邀请码格式不对");
            JSONObject o = new JSONObject(new String(Crypto.unb64url(code.substring(4)), StandardCharsets.UTF_8));
            String pub = o.optString("pub");
            String name = o.optString("name", "雄聊用户");
            if (pub.isEmpty() || pub.equals(myPub())) throw new Exception("这是你自己的邀请码");
            Crypto.pubFromB64(pub); // validate
            ensureContact(name, pub);
            sendFriendRequest(pub, name);
            JSONObject chat = createDmChat(pub, name);
            toast("已添加 " + name + "，好友请求已发出");
            openChat(chat.optString("id"));
        } catch (Exception e) {
            toast("添加失败：" + e.getMessage());
        }
    }

    void handleInviteIntent(Intent intent) {
        try {
            if (intent == null || intent.getData() == null) return;
            if (store.hasIdentity() && Extras.handleDeepLink(this, intent.getData())) {
                return;
            }
            String code = intent.getData().getQueryParameter("code");
            if (code != null && store.hasIdentity()) {
                ui.post(() -> addContactByCode(code));
            }
        } catch (Exception ignored) {}
    }

    void promptJoinByCode() {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText input = new EditText(this);
        input.setHint("粘贴 XLGR1. 群聊或 XLCH1. 频道邀请码");
        input.setMinLines(3);
        String clip = clipboardText();
        if (clip.startsWith("XLGR1.") || clip.startsWith("XLCH1.")) input.setText(clip);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("加入群聊 / 频道")
                .setView(box)
                .setPositiveButton("加入", (d, w) -> joinByCode(input.getText().toString().trim()))
                .setNegativeButton("取消", null)
                .show();
    }

    void joinByCode(String code) {
        try {
            boolean channel = code.startsWith("XLCH1.");
            if (!channel && !code.startsWith("XLGR1.")) throw new Exception("邀请码格式不对");
            JSONObject o = new JSONObject(new String(
                    Crypto.unb64url(code.substring(6)), StandardCharsets.UTF_8));
            String id = o.optString("id");
            if (store.findChat(id) != null) {
                openChat(id);
                return;
            }
            long inviteExp = o.optLong("inviteExpiresAt", 0);
            if (inviteExp > 0 && System.currentTimeMillis() > inviteExp) {
                toast("邀请链接已过期，请向管理员要新的");
                return;
            }
            if (o.optBoolean("joinApproval")
                    && !o.optString("ownerPub").equals(myPub())) {
                JSONObject req = new JSONObject();
                req.put("type", "join-request");
                req.put("chatId", id);
                req.put("chatTitle", o.optString("title"));
                req.put("chatType", channel ? "channel" : "group");
                req.put("inviteId", o.optString("inviteId", ""));
                Extras.sendToMember(this, o.optString("ownerPub"), req);
                toast("已发送加入申请，等管理员批准");
                return;
            }
            JSONObject chat = new JSONObject();
            chat.put("id", id);
            chat.put("type", channel ? "channel" : "group");
            chat.put("title", o.optString("title"));
            chat.put("groupKey", o.optString("key"));
            chat.put("ownerPub", o.optString("ownerPub"));
            JSONArray members = new JSONArray();
            members.put(o.optString("ownerPub"));
            members.put(myPub());
            chat.put("members", members);
            chat.put("lastTs", System.currentTimeMillis());
            store.chats().put(chat);
            store.save();
            try {
                JSONObject notify = new JSONObject();
                notify.put("type", "join-notify");
                notify.put("chatId", id);
                notify.put("inviteId", o.optString("inviteId", ""));
                if (!o.optString("ownerPub").equals(myPub())) {
                    Extras.sendToMember(this, o.optString("ownerPub"), notify);
                }
            } catch (Exception ignored) {}
            toast("已加入 " + o.optString("title"));
            openChat(id);
        } catch (Exception e) {
            toast("加入失败：" + e.getMessage());
        }
    }

    void promptCreateGroup() { promptCreateGroupOrChannel(false); }
    void promptCreateChannel() { promptCreateGroupOrChannel(true); }

    void promptCreateGroupOrChannel(boolean channel) {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText name = new EditText(this);
        name.setHint(channel ? "频道名称" : "群聊名称");
        box.addView(name);
        List<CheckBox> checks = new ArrayList<>();
        List<JSONObject> picked = new ArrayList<>();
        if (!channel) {
            box.addView(tv("选择成员（之后也能用邀请码加入）", 13, MUTED, false));
            JSONArray contacts = store.contacts();
            for (int i = 0; i < contacts.length(); i++) {
                JSONObject c = contacts.optJSONObject(i);
                if (c == null) continue;
                CheckBox cb = new CheckBox(this);
                cb.setText(c.optString("name"));
                cb.setTextColor(TEXT);
                checks.add(cb);
                picked.add(c);
                box.addView(cb);
            }
            if (contacts.length() == 0) {
                box.addView(tv("还没有联系人，可以先建群，再分享邀请码。", 13, MUTED, false));
            }
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle(channel ? "新建频道" : "新建群聊")
                .setView(scroll)
                .setPositiveButton("创建", (d, w) -> {
                    String title = name.getText().toString().trim();
                    if (title.isEmpty()) title = channel ? "我的频道" : "新群聊";
                    try {
                        JSONObject chat = new JSONObject();
                        chat.put("id", Store.newId());
                        chat.put("type", channel ? "channel" : "group");
                        chat.put("title", title);
                        chat.put("groupKey", Crypto.b64(Crypto.newGroupKey()));
                        chat.put("ownerPub", myPub());
                        JSONArray members = new JSONArray();
                        members.put(myPub());
                        List<String> memberPubs = new ArrayList<>();
                        for (int i = 0; i < checks.size(); i++) {
                            if (checks.get(i).isChecked()) {
                                String pub = picked.get(i).optString("pub");
                                members.put(pub);
                                memberPubs.add(pub);
                            }
                        }
                        chat.put("members", members);
                        chat.put("lastTs", System.currentTimeMillis());
                        store.chats().put(chat);
                        store.save();
                        // Send encrypted invites to picked members
                        for (String pub : memberPubs) {
                            JSONObject p = new JSONObject();
                            p.put("type", channel ? "channel-invite" : "group-invite");
                            p.put("chatId", chat.optString("id"));
                            p.put("chatTitle", title);
                            p.put("groupKey", chat.optString("groupKey"));
                            p.put("members", members);
                            p.put("ownerPub", myPub());
                            new Thread(() -> {
                                try {
                                    deliverBundle(Crypto.encryptTo(myPriv(), myPub(), myName(), pub, p), pub);
                                } catch (Exception ignored) {}
                            }).start();
                        }
                        openChat(chat.optString("id"));
                    } catch (Exception e) {
                        toast("创建失败");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- settings page ----------

    View settingRow(String title, String subtitle, View right, View.OnClickListener click) {
        LinearLayout card = row();
        card.setBackground(rounded(CARD, 18));
        card.setElevation(dp(2));
        pad(card, 18, 15, 16, 15);
        LinearLayout mid = col();
        mid.setLayoutParams(lpWeight());
        mid.addView(tv(title, 16, TEXT, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            mid.addView(tv(subtitle, 12.5f, MUTED, false));
        }
        card.addView(mid);
        if (right != null) card.addView(right);
        if (click != null) { LiquidGlass.pressAnim(card); card.setOnClickListener(click); }
        return card;
    }

    Switch toggle(String key, boolean def) {
        Switch sw = new Switch(this);
        sw.setChecked(store.settings().optBoolean(key, def));
        sw.setOnCheckedChangeListener((button, checked) -> {
            try { store.settings().put(key, checked); } catch (Exception ignored) {}
            store.save();
            if ("showRelayStatus".equals(key)) {
                showMain(); // rebuild header pill; currentTab is preserved
            }
            if ("screenshotProtection".equals(key)) {
                try { store.settings().put("screenshotChoiceV5", true); } catch (Exception ignored) {}
                store.save();
                applyScreenshotSetting();
            }
        });
        return sw;
    }

    View buildSettingsPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout list = col();
        pad(list, 12, 4, 12, 24);
        scroll.addView(list);

        LinearLayout profile = row();
        profile.setBackground(rounded(CARD, 20));
        profile.setElevation(dp(3));
        pad(profile, 18, 16, 18, 16);
        View myAv = avatarView(myName(), 54, myAvatarMediaId());
        myAv.setOnClickListener(v -> promptAvatar(null));
        profile.addView(myAv);
        LinearLayout pmid = col();
        pmid.setLayoutParams(lpWeight());
        pad(pmid, 14, 0, 8, 0);
        pmid.addView(tv(myName(), 18, TEXT, true));
        pmid.addView(tv(Crypto.fingerprint(myPub()), 11.5f, MUTED, false));
        JSONObject idObj = store.identity();
        String acct = idObj == null ? "" : idObj.optString("accountId", "");
        String handle = idObj == null ? "" : idObj.optString("handle", "");
        if (!handle.isEmpty()) pmid.addView(tv("@" + handle, 13, GOLD_LIGHT, true));
        pmid.addView(tv(acct.isEmpty() ? "免注册密钥身份 · 可绑定账号"
                : "账号：" + acct + " · 已绑定 · 自签名", 12, GOLD, false));
        profile.addView(pmid);
        profile.setOnClickListener(v -> promptRenameMe());
        list.addView(profile);
        list.addView(spacer(14));

        list.addView(settingRow("设置头像", "从相册或拍照，好友也能看到", tv("›", 20, MUTED, false),
                v -> promptAvatar(null)));
        list.addView(spacer(14));
        list.addView(tv("身份", 13, GOLD, true));
        list.addView(spacer(6));
        list.addView(settingRow("我的邀请码", "二维码和邀请码，朋友扫码添加你", tv("›", 20, MUTED, false),
                v -> showMyInviteDialog()));
        list.addView(spacer(8));
        list.addView(settingRow("导出身份备份码", "用密码加密的备份，换手机恢复身份", tv("›", 20, MUTED, false),
                v -> promptExportIdentity()));
        list.addView(spacer(8));
        String myHandle = store.identity() == null ? "" : store.identity().optString("handle", "");
        list.addView(settingRow("我的 @用户名",
                myHandle.isEmpty() ? "认领一个，别人搜 @用户名就能加你" : "@" + myHandle + " · https://xl.xingqiba888.top/@" + myHandle,
                tv("›", 20, MUTED, false), v -> Extras.showMyHandle(this)));
        list.addView(spacer(14));

        list.addView(tv("账号与密码库", 13, GOLD, true));
        list.addView(spacer(6));
        list.addView(settingRow("密码库", "账号密码和恢复码都在这里，指纹/PIN 解锁",
                tv("›", 20, MUTED, false), v -> showVault()));
        list.addView(spacer(8));
        list.addView(settingRow("绑定/更换账号", "手机号、邮箱或用户名 + 密码，无验证码",
                tv("›", 20, MUTED, false), v -> promptBindAccount()));
        list.addView(spacer(8));
        list.addView(settingRow("修改账号密码", "改后自动更新密码库和登录密文",
                tv("›", 20, MUTED, false), v -> promptChangePassword()));
        list.addView(spacer(8));
        list.addView(settingRow("重新生成恢复码", "旧恢复码作废，新恢复码存入密码库",
                tv("›", 20, MUTED, false), v -> promptRegenerateRecovery()));
        list.addView(spacer(8));
        list.addView(settingRow("允许通过账号找到我", "关闭后别人搜你的手机号/邮箱找不到你",
                toggleDiscoverable(), null));
        list.addView(spacer(8));
        list.addView(settingRow("退出登录", "保留本机数据和密码库，可用账号密码重新登录",
                tv("›", 20, MUTED, false), v -> promptLogout()));
        list.addView(spacer(8));
        list.addView(settingRow("指纹 / 手机密码登录",
                bioUnlockEnabled() ? "已开启：打开雄聊用指纹或锁屏密码解锁"
                        : "用手机指纹、面容或锁屏密码解锁，不用输账号密码",
                toggleBioUnlock(), null));
        list.addView(spacer(14));

        list.addView(tv("隐私（默认最严）", 13, GOLD, true));
        list.addView(spacer(6));
        list.addView(settingRow("防截屏", "默认关，方便截图反馈问题；需要时再打开", toggle("screenshotProtection", false), null));
        list.addView(spacer(8));
        list.addView(settingRow("已读回执", "关闭时对方不知道你读了没有", toggle("readReceipts", false), null));
        list.addView(spacer(8));
        list.addView(settingRow("正在输入提示", "关闭时不发送输入状态", toggle("typing", false), null));
        list.addView(spacer(8));
        list.addView(settingRow("在线状态", "关闭时不暴露是否在线", toggle("onlineStatus", false), null));
        list.addView(spacer(8));
        list.addView(settingRow("最后上线时间", "关闭时不暴露最后上线", toggle("lastSeen", false), null));
        list.addView(spacer(8));
        list.addView(settingRow("应用锁 PIN",
                store.settings().optString("pinHash", "").isEmpty() ? "未设置" : "已设置，点击修改或关闭",
                tv("›", 20, MUTED, false), v -> promptPin()));
        list.addView(spacer(14));

        list.addView(tv("传输", 13, GOLD, true));
        list.addView(spacer(6));
        list.addView(settingRow("公共加密中继", "离线送达，中继只存密文", toggle("relayEnabled", true), null));
        list.addView(spacer(8));
        list.addView(settingRow("中继状态", "当前：" + relayStatusLabel() + "（点开看说明/测速）", tv("›", 20, MUTED, false),
                v -> promptRelays()));
        list.addView(spacer(8));
        list.addView(settingRow("显示中继状态", "默认关：顶栏完全不显示中继状态，打开才在顶栏显示", toggle("showRelayStatus", false), null));
        list.addView(spacer(8));
        list.addView(settingRow("局域网直连", "同一 Wi-Fi 点对点发送和发现", toggle("lanEnabled", true), null));
        list.addView(spacer(8));
        list.addView(settingRow("中继服务器列表", "可编辑，支持多个公共中继", tv("›", 20, MUTED, false),
                v -> promptRelays()));
        list.addView(spacer(8));
        list.addView(settingRow("立即收取中继消息", "本机局域网 IP：" + Net.localIp(), tv("›", 20, MUTED, false),
                v -> pollRelayNow()));
        list.addView(spacer(14));

        list.addView(tv("数据", 13, GOLD, true));
        list.addView(spacer(6));
        list.addView(settingRow("导入加密消息包", "粘贴朋友发来的加密包", tv("›", 20, MUTED, false),
                v -> promptImportBundle()));
        list.addView(spacer(8));
        list.addView(settingRow("导出全部数据备份", "加密备份文件，换手机恢复", tv("›", 20, MUTED, false),
                v -> promptBackupPassword("export-all")));
        list.addView(spacer(8));
        list.addView(settingRow("导入全部数据备份", "从加密备份文件恢复", tv("›", 20, MUTED, false),
                v -> promptBackupPassword("import-all")));
        list.addView(spacer(8));
        list.addView(settingRow("多设备同步上传", "加密同步聊天/联系人/动态/密码库", tv("›", 20, MUTED, false),
                v -> promptSync(true)));
        list.addView(spacer(8));
        list.addView(settingRow("多设备同步下载", "从另一台手机同步过来", tv("›", 20, MUTED, false),
                v -> promptSync(false)));
        list.addView(spacer(14));

        list.addView(tv("外观（液态玻璃）", 13, GOLD, true));
        list.addView(spacer(6));
        list.addView(settingRow("主题色", "金 / 蓝 / 绿 / 紫 / 粉", tv("›", 20, MUTED, false),
                v -> promptAccent()));
        list.addView(spacer(8));
        list.addView(settingRow("字体大小", "小 / 标准 / 大 / 特大", tv("›", 20, MUTED, false),
                v -> promptFontScale()));
        list.addView(spacer(8));
        LinearLayout wipe = row();
        wipe.setBackground(rounded(Color.parseColor("#3A1420"), 16));
        pad(wipe, 16, 13, 16, 13);
        LinearLayout wmid = col();
        wmid.setLayoutParams(lpWeight());
        wmid.addView(tv("紧急销毁", 15.5f, DANGER, true));
        wmid.addView(tv("删除全部聊天、联系人和身份密钥，不可恢复", 12.5f, MUTED, false));
        wipe.addView(wmid);
        wipe.setOnClickListener(v -> promptPanicWipe());
        list.addView(wipe);
        list.addView(spacer(14));

        list.addView(tv("更多功能", 13, GOLD, true));
        list.addView(spacer(6));
        Extras.addSettingsRows(this, list);
        list.addView(spacer(14));

        list.addView(tv("关于", 13, GOLD, true));
        list.addView(spacer(6));
        list.addView(settingRow("关于雄聊 v0.1", "功能、隐私模型和已知限制", tv("›", 20, MUTED, false),
                v -> showAbout()));
        return scroll;
    }

    void promptRenameMe() {
        EditText input = new EditText(this);
        input.setText(myName());
        new AlertDialog.Builder(this)
                .setTitle("我的昵称")
                .setView(input)
                .setPositiveButton("保存", (d, w) -> {
                    try { store.identity().put("name", input.getText().toString().trim()); }
                    catch (Exception ignored) {}
                    store.save();
                    showMain();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void promptExportIdentity() {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        box.addView(tv("设置一个备份密码。备份码和密码要分开保管，拿到两者的人能冒充你。", 13, MUTED, false));
        EditText pass = new EditText(this);
        pass.setHint("备份密码");
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(pass);
        new AlertDialog.Builder(this)
                .setTitle("导出身份备份码")
                .setView(box)
                .setPositiveButton("生成", (d, w) -> {
                    try {
                        String pw = pass.getText().toString();
                        if (pw.length() < 6) { toast("密码至少 6 位"); return; }
                        byte[] key = java.security.MessageDigest.getInstance("SHA-256")
                                .digest(pw.getBytes(StandardCharsets.UTF_8));
                        byte[] blob = Crypto.aesEncrypt(key,
                                store.identity().toString().getBytes(StandardCharsets.UTF_8));
                        String code = "XLID1." + Crypto.b64url(blob);
                        new AlertDialog.Builder(this)
                                .setTitle("身份备份码")
                                .setMessage(code)
                                .setPositiveButton("复制", (dd, ww) -> copyText("身份备份码", code))
                                .setNegativeButton("关闭", null)
                                .show();
                    } catch (Exception e) {
                        toast("生成失败");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void promptPin() {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText pin = new EditText(this);
        pin.setHint("新 PIN（留空关闭应用锁）");
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(pin);
        new AlertDialog.Builder(this)
                .setTitle("应用锁 PIN")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    String p = pin.getText().toString().trim();
                    try {
                        store.settings().put("pinHash", p.isEmpty() ? "" : Crypto.sha256Hex("xl-pin:" + p));
                    } catch (Exception ignored) {}
                    store.save();
                    toast(p.isEmpty() ? "应用锁已关闭" : "应用锁已设置");
                    showMain();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void promptRelays() {
        currentChatId = null;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(backdropDrawable());
        LinearLayout root = col();
        pad(root, 16, 20, 16, 28);
        scroll.addView(root);
        LinearLayout header = row();
        Button back = btn("←", CARD, GOLD_LIGHT);
        back.setOnClickListener(v -> { currentTab = "settings"; showMain(); });
        header.addView(back);
        TextView t = tv("  中继服务器", 21, GOLD_LIGHT, true);
        t.setLayoutParams(lpWeight());
        header.addView(t);
        root.addView(header);
        root.addView(spacer(10));
        LinearLayout info = col();
        info.setBackground(glassDrawable(22));
        pad(info, 16, 13, 16, 13);
        info.addView(tv("需要翻墙吗？", 15.5f, GOLD_LIGHT, true));
        info.addView(spacer(4));
        info.addView(tv("雄聊本身不需要 VPN。消息加密后暂存在公共中继邮箱里，默认有多个不同国家/服务商的中继自动切换，一个连不上会自动用下一个。同一 Wi-Fi 下的局域网直连和直连传文件完全不经过中继。\n\n实话实说：如果你的网络把所有公共中继都挡住了，离线送达和通话信令会失败，直到换一个能连通的中继或换网络。我们不能保证每个网络都能连通海外公共中继。你可以在下面测速，添加自己信任的兼容中继（ntfy 协议的公共或自建中继都可以）。",
                13.5f, TEXT, false));
        root.addView(info);
        root.addView(spacer(12));

        JSONArray relays = store.settings().optJSONArray("relays");
        if (relays == null) relays = new JSONArray();
        final JSONArray relayList = relays;
        java.util.List<TextView> statusViews = new ArrayList<>();
        for (int i = 0; i < relayList.length(); i++) {
            String relay = relayList.optString(i);
            LinearLayout card = row();
            card.setBackground(glassDrawable(20));
            card.setElevation(dp(6));
            pad(card, 14, 11, 14, 11);
            LinearLayout mid = col();
            mid.setLayoutParams(lpWeight());
            mid.addView(tv(relay, 14.5f, TEXT, true));
            TextView status = tv("未测试", 12.5f, MUTED, false);
            mid.addView(status);
            statusViews.add(status);
            card.addView(mid);
            Button remove = btn("删除", Color.parseColor("#3A1420"), DANGER);
            final int idx = i;
            remove.setOnClickListener(v -> {
                relayList.remove(idx);
                store.save();
                promptRelays();
            });
            card.addView(remove);
            root.addView(card);
            root.addView(spacer(8));
        }

        Button test = goldBtn("⚡ 全部测速（可用状态）");
        test.setOnClickListener(v -> {
            toast("正在测速…");
            new Thread(() -> {
                for (int i = 0; i < relayList.length(); i++) {
                    String relay = relayList.optString(i);
                    long ms = Net.relayHealthMs(relay);
                    final int idx = i;
                    ui.post(() -> {
                        if (idx < statusViews.size()) {
                            TextView sv = statusViews.get(idx);
                            if (ms >= 0) {
                                sv.setText("✅ 可用 · " + ms + " ms");
                                sv.setTextColor(GREEN);
                            } else {
                                sv.setText("❌ 连不上（可能被网络阻挡）");
                                sv.setTextColor(DANGER);
                            }
                        }
                    });
                }
                ui.post(() -> toast("测速完成"));
            }).start();
        });
        root.addView(test);
        root.addView(spacer(10));

        LinearLayout addBox = col();
        addBox.setBackground(glassDrawable(22));
        pad(addBox, 16, 13, 16, 13);
        addBox.addView(tv("添加自定义中继", 15, TEXT, true));
        addBox.addView(spacer(6));
        EditText input = glassInput("https://你的中继地址", false);
        addBox.addView(input);
        addBox.addView(spacer(8));
        Button add = ghostBtn("添加中继");
        add.setOnClickListener(v -> {
            String url = input.getText().toString().trim();
            if (!url.startsWith("https://") && !url.startsWith("http://")) {
                toast("地址要以 https:// 开头");
                return;
            }
            relayList.put(url);
            store.save();
            toast("中继已添加");
            promptRelays();
        });
        addBox.addView(add);
        root.addView(addBox);
        root.addView(spacer(10));
        Button restore = ghostBtn("恢复默认中继列表");
        restore.setOnClickListener(v -> {
            try { store.settings().put("relays", Store.defaultRelays()); } catch (Exception ignored) {}
            store.save();
            toast("已恢复默认中继");
            promptRelays();
        });
        root.addView(restore);
        setScreen(scroll);
    }

    void pollRelayNow() {
        toast("正在收取…");
        new Thread(() -> {
            JSONArray relays = store.settings().optJSONArray("relays");
            long since = store.root.optLong("relaySince", 0);
            long newest = since;
            if (relays != null) {
                for (int i = 0; i < relays.length(); i++) {
                    long n = Net.relayPoll(relays.optString(i).trim(), Net.topicFor(myPub()), since,
                            (bundle, source) -> ui.post(() -> processBundle(bundle, source)));
                    if (n > newest) newest = n;
                }
            }
            if (newest > since) {
                try { store.root.put("relaySince", newest); } catch (Exception ignored) {}
                store.save();
            }
            ui.post(() -> toast("收取完成"));
        }).start();
    }

    void promptPanicWipe() {
        new AlertDialog.Builder(this)
                .setTitle("紧急销毁")
                .setMessage("这会删除全部聊天、联系人、媒体和身份密钥，且不可恢复。确定吗？")
                .setPositiveButton("确定销毁", (d, w) ->
                        new AlertDialog.Builder(this)
                                .setTitle("再次确认")
                                .setMessage("真的要销毁吗？销毁后你会变成一个全新的身份。")
                                .setPositiveButton("销毁", (dd, ww) -> {
                                    store.wipeAll();
                                    ensureBuiltInChats();
                                    unlocked = false;
                                    currentChatId = null;
                                    toast("已销毁全部数据");
                                    showOnboarding();
                                })
                                .setNegativeButton("取消", null)
                                .show())
                .setNegativeButton("取消", null)
                .show();
    }

    void showAbout() {
        LinearLayout box = col();
        pad(box, 4, 4, 4, 4);
        box.addView(authorCard());
        box.addView(spacer(12));
        box.addView(tv("去中心化、超级隐私的通讯软件。可用手机号/邮箱/用户名+密码注册（没有验证码），也可以免注册。没有自己的服务器。\n\n"
                + "· 账号：密码在手机上加密身份，中继只存密文；恢复码可找回并重设密码\n"
                + "· 密码库：指纹/PIN 解锁，只存在你手机上，可导出加密备份\n"
                + "· 通话：WebRTC 语音/视频，端到端加密\n"
                + "· 消息：私聊、群聊、频道、动态、投票、位置、名片、定时发送\n"
                + "· 传输：公共加密中继（离线送达）+ Nostr 持久化 + 局域网直连\n"
                + "· 大文件：离线中继分片最高 2GB，同 Wi-Fi 直连多 GB\n"
                + "· 删除：撤回/对所有人删除无时间限制，删后不留痕；对方已截图或保存到应用外的副本删不掉\n"
                + "· 没有广告、追踪和第三方分析代码\n\n"
                + "已知限制：手机号/邮箱绑定是自签名（没有短信/邮件验证服务）；"
                + "密码和恢复码都丢了账号无法找回；移动数据下通话靠 STUN/TURN 穿透，个别网络可能接不通；"
                + "群通话当前为一对一；当前为 debug 签名。\n\n"
                + "权限说明（只在用到时申请，不允许也能聊天）：\n"
                + "· 相册（照片和视频）：在相册里选照片/视频发送；也可用免权限的系统选择器\n"
                + "· 相机/录音：视频通话、语音通话和语音消息\n"
                + "· 通知：后台新消息和来电提醒\n"
                + "· 定位：发送位置时\n"
                + "· 生物识别：解锁密码库\n"
                + "· 蓝牙：通话时连接蓝牙耳机\n"
                + "· 前台服务：后台保持中继连接收消息/来电", 13.5f, TEXT, false));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("关于雄聊")
                .setView(scroll)
                .setPositiveButton("关闭", null)
                .show();
    }

    // ---------- attach / media ----------


    // ---------- delete (no time limit, no trace) ----------

    boolean jsonArrayContains(JSONArray a, String v) {
        if (a == null || v == null) return false;
        for (int i = 0; i < a.length(); i++) if (v.equals(a.optString(i))) return true;
        return false;
    }

    /** Remove a message completely: no placeholder, no trace. Chat-list
     *  preview/unread/search are computed from remaining messages;
     *  quoted replies to it simply show nothing; its notification is
     *  cancelled. Works for messages of any age. */
    void deleteMessageNoTrace(JSONObject m) {
        if (m == null) return;
        String id = m.optString("id");
        String chatId = m.optString("chatId");
        JSONArray a = store.messages();
        for (int i = a.length() - 1; i >= 0; i--) {
            JSONObject x = a.optJSONObject(i);
            if (x != null && id.equals(x.optString("id"))) a.remove(i);
        }
        JSONObject chat = store.findChat(chatId);
        if (chat != null) {
            try {
                if (id.equals(chat.optString("pinnedMsgId"))) chat.put("pinnedMsgId", "");
                long last = 0;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject x = a.optJSONObject(i);
                    if (x != null && chatId.equals(x.optString("chatId"))
                            && !x.optBoolean("deleted")) {
                        last = Math.max(last, x.optLong("ts"));
                    }
                }
                chat.put("lastTs", last);
            } catch (Exception ignored) {}
        }
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(id.hashCode());
        } catch (Exception ignored) {}
        store.save();
    }

    // ---------- album permissions & picker ----------

    String[] albumPermissions() {
        if (Build.VERSION.SDK_INT >= 34) {
            return new String[]{Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED};
        }
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO};
        }
        return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    boolean hasAlbumPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            boolean img = checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES)
                    == PackageManager.PERMISSION_GRANTED;
            boolean vid = checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO)
                    == PackageManager.PERMISSION_GRANTED;
            boolean partial = Build.VERSION.SDK_INT >= 34
                    && checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                    == PackageManager.PERMISSION_GRANTED;
            return (img && vid) || partial;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    void openAlbum(JSONObject chat) {
        pendingAttachChatId = chat.optString("id");
        if (hasAlbumPermission()) {
            showAlbumPicker(chat);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("允许访问相册？")
                .setMessage("雄聊需要相册权限，才能在这里显示你手机里的照片和视频，点选后发送给对方。\n\n不允许也没关系：可以用系统相册选择（免权限），或者继续打字聊天。")
                .setPositiveButton("允许", (d, w) ->
                        requestPermissions(albumPermissions(), REQ_ALBUM_PERM))
                .setNeutralButton("系统选择（免权限）", (d, w) -> pickSystemMedia())
                .setNegativeButton("取消", null)
                .show();
    }

    boolean hasImagePermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            boolean img = checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES)
                    == PackageManager.PERMISSION_GRANTED;
            boolean partial = Build.VERSION.SDK_INT >= 34
                    && checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                    == PackageManager.PERMISSION_GRANTED;
            return img || partial;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Add a custom wallpaper from the album. scope = "global" or chat id. */
    void openWallpaperAlbum(String scope) {
        pendingWallpaperScope = scope;
        if (hasImagePermission()) {
            showAlbumPicker(null, scope);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("允许访问相册？")
                .setMessage("雄聊需要相册权限，才能在这里显示你手机里的照片，选一张做聊天壁纸。\n\n选好的照片只存在你手机里（加密保存），不会发给任何人。不允许也没关系，可以用系统相册选择（免权限）。")
                .setPositiveButton("允许", (d, w) ->
                        requestPermissions(albumPermissions(), REQ_ALBUM_PERM))
                .setNeutralButton("系统选择（免权限）", (d, w) -> pickWallpaperSystem())
                .setNegativeButton("取消", (d, w) -> pendingWallpaperScope = null)
                .show();
    }

    /** System photo picker for wallpaper: no permission needed. */
    void pickWallpaperSystem() {
        Intent i;
        if (Build.VERSION.SDK_INT >= 33) {
            i = new Intent(MediaStore.ACTION_PICK_IMAGES);
            i.setType("image/*");
        } else {
            i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
        }
        startActivityForResult(i, REQ_WALLPAPER_SYSTEM);
    }

    void showAlbumDenied(JSONObject chat) {
        new AlertDialog.Builder(this)
                .setTitle("没有相册权限")
                .setMessage("你刚才没有允许相册权限，所以这里看不到照片和视频。\n\n你可以去系统设置里打开，或者用系统相册选择（免权限）。不打开也能正常聊天。")
                .setPositiveButton("去系统设置打开", (d, w) -> {
                    try {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(i);
                    } catch (Exception ignored) {}
                })
                .setNeutralButton("系统选择（免权限）", (d, w) -> pickSystemMedia())
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA_PERM) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) startQrScan();
            else toast("没有相机权限，可以粘贴邀请码加好友");
            return;
        }
        if (requestCode == REQ_ALBUM_PERM) {
            if (pendingWallpaperScope != null) {
                String scope = pendingWallpaperScope;
                if (hasImagePermission()) {
                    showAlbumPicker(null, scope);
                } else {
                    new AlertDialog.Builder(this)
                            .setTitle("没有相册权限")
                            .setMessage("你刚才没有允许相册权限，所以这里看不到照片。\n\n你可以去系统设置里打开，或者用系统相册选择（免权限）选壁纸。")
                            .setPositiveButton("去系统设置打开", (d, w) -> {
                                try {
                                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:" + getPackageName())));
                                } catch (Exception ignored) {}
                            })
                            .setNeutralButton("系统选择（免权限）", (d, w) -> pickWallpaperSystem())
                            .setNegativeButton("取消", (d, w) -> pendingWallpaperScope = null)
                            .show();
                }
                return;
            }
            String chatId = pendingAttachChatId != null ? pendingAttachChatId : currentChatId;
            JSONObject chat = store.findChat(chatId);
            if (chat == null) return;
            if (hasAlbumPermission()) showAlbumPicker(chat);
            else showAlbumDenied(chat);
        } else if (requestCode == REQ_AUDIO_PERM) {
            boolean ok = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            toast(ok ? "已允许录音，再点一次麦克风开始录" : "没有录音权限，发不了语音消息，打字聊天不受影响");
        } else if (requestCode == REQ_LOCATION_PERM) {
            boolean ok = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            toast(ok ? "已允许定位，再点一次发送位置" : "没有定位权限，可以手动输入地点");
        } else if (requestCode == REQ_NOTIF_PERM) {
            boolean ok = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (!ok) toast("没有通知权限，后台不会提醒新消息和来电");
        }
    }

    /** System picker: no permission needed, multi-select photos/videos. */
    void pickSystemMedia() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, REQ_SYSTEM_MEDIA);
    }

    java.util.List<JSONObject> loadAlbumItems() {
        java.util.List<JSONObject> items = new ArrayList<>();
        String[] proj = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_ADDED};
        queryAlbum(items, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, false);
        String[] vproj = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_ADDED, MediaStore.Video.Media.DURATION};
        queryAlbum(items, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, vproj, true);
        Collections.sort(items, (x, y) -> Long.compare(y.optLong("date"), x.optLong("date")));
        if (items.size() > 300) items = new ArrayList<>(items.subList(0, 300));
        return items;
    }

    void queryAlbum(java.util.List<JSONObject> items, Uri base, String[] proj, boolean video) {
        try (Cursor c = getContentResolver().query(base, proj, null, null,
                MediaStore.MediaColumns.DATE_ADDED + " DESC LIMIT 300")) {
            if (c == null) return;
            while (c.moveToNext()) {
                try {
                    JSONObject o = new JSONObject();
                    long id = c.getLong(0);
                    o.put("uri", ContentUris.withAppendedId(base, id).toString());
                    o.put("name", c.isNull(1) ? (video ? "video.mp4" : "image.jpg") : c.getString(1));
                    o.put("mime", c.isNull(2) ? (video ? "video/mp4" : "image/jpeg") : c.getString(2));
                    o.put("size", c.isNull(3) ? 0 : c.getLong(3));
                    o.put("date", c.isNull(4) ? 0 : c.getLong(4));
                    o.put("video", video);
                    if (video && c.getColumnCount() > 5 && !c.isNull(5)) {
                        o.put("durationSec", (int) (c.getLong(5) / 1000));
                    }
                    items.add(o);
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    void showAlbumPicker(JSONObject chat) { showAlbumPicker(chat, null); }

    void showAlbumPicker(JSONObject chat, String wallpaperScope) {
        boolean wallpaperMode = wallpaperScope != null;
        toast("正在读取相册…");
        new Thread(() -> {
            java.util.List<JSONObject> loaded = loadAlbumItems();
            if (wallpaperMode) {
                java.util.List<JSONObject> imgs = new ArrayList<>();
                for (JSONObject it : loaded) if (!it.optBoolean("video")) imgs.add(it);
                loaded = imgs;
            }
            final java.util.List<JSONObject> items = loaded;
            ui.post(() -> {
                if (items.isEmpty()) {
                    new AlertDialog.Builder(this)
                            .setTitle("相册是空的")
                            .setMessage("没有找到照片或视频。也可以用系统相册选择（免权限）。")
                            .setPositiveButton("系统选择", (d, w) -> pickSystemMedia())
                            .setNegativeButton("取消", null)
                            .show();
                    return;
                }
                java.util.Set<Integer> selected = new java.util.HashSet<>();
                LinearLayout root = col();
                pad(root, 12, 8, 12, 8);
                TextView hint = tv(wallpaperMode ? "点选一张照片做壁纸" : "点选照片/视频，可多选", 13, MUTED, false);
                root.addView(hint);
                ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
                GridLayout grid = new GridLayout(this);
                grid.setColumnCount(3);
                int cell = (getResources().getDisplayMetrics().widthPixels - dp(48)) / 3;
                TextView countTv = tv("已选 0", 14, TEXT, true);
                for (int idx = 0; idx < items.size(); idx++) {
                    final int index = idx;
                    JSONObject item = items.get(idx);
                    FrameLayout frame = new FrameLayout(this);
                    ImageView iv = new ImageView(this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.setBackground(rounded(CARD, 10));
                    frame.addView(iv, new FrameLayout.LayoutParams(cell, cell));
                    TextView badge = tv("", 12, TEXT, true);
                    badge.setGravity(Gravity.CENTER);
                    badge.setBackground(rounded(GOLD, 12));
                    badge.setTextColor(Color.parseColor("#1A1405"));
                    badge.setVisibility(View.GONE);
                    FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(26), dp(26));
                    blp.gravity = Gravity.TOP | Gravity.END;
                    blp.setMargins(0, dp(4), dp(4), 0);
                    frame.addView(badge, blp);
                    if (item.optBoolean("video")) {
                        int dur = item.optInt("durationSec");
                        TextView tag = tv("▶ " + (dur / 60) + ":" + String.format(Locale.US, "%02d", dur % 60),
                                11.5f, TEXT, true);
                        tag.setBackground(rounded(Color.argb(160, 0, 0, 0), 8));
                        pad(tag, 6, 2, 6, 2);
                        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        tlp.gravity = Gravity.BOTTOM | Gravity.START;
                        tlp.setMargins(dp(4), 0, 0, dp(4));
                        frame.addView(tag, tlp);
                    }
                    GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                    glp.width = cell;
                    glp.height = cell;
                    glp.setMargins(dp(2), dp(2), dp(2), dp(2));
                    frame.setLayoutParams(glp);
                    frame.setOnClickListener(v -> {
                        if (wallpaperMode) {
                            selected.clear();
                            selected.add(index);
                            countTv.setText("已选 1");
                            return;
                        }
                        if (selected.contains(index)) {
                            selected.remove(index);
                            badge.setVisibility(View.GONE);
                            frame.setAlpha(1f);
                        } else {
                            selected.add(index);
                            badge.setText(String.valueOf(selected.size()));
                            badge.setVisibility(View.VISIBLE);
                            frame.setAlpha(0.75f);
                        }
                        countTv.setText("已选 " + selected.size());
                    });
                    grid.addView(frame);
                    loadAlbumThumb(Uri.parse(item.optString("uri")), iv);
                }
                scroll.addView(grid);
                root.addView(scroll, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(430)));
                LinearLayout bar = new LinearLayout(this);
                bar.setOrientation(LinearLayout.HORIZONTAL);
                bar.setGravity(Gravity.CENTER_VERTICAL);
                pad(bar, 4, 8, 4, 4);
                bar.addView(countTv);
                View spring = new View(this);
                bar.addView(spring, new LinearLayout.LayoutParams(0, 1, 1f));
                AlertDialog[] holder = new AlertDialog[1];
                Button sysBtn = ghostBtn("系统选择");
                sysBtn.setOnClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    if (wallpaperMode) pickWallpaperSystem(); else pickSystemMedia();
                });
                bar.addView(sysBtn);
                Button sendBtn = goldBtn(wallpaperMode ? "用这张" : "发送");
                sendBtn.setOnClickListener(v -> {
                    if (selected.isEmpty()) { toast(wallpaperMode ? "先点选一张照片" : "先点选照片或视频"); return; }
                    if (wallpaperMode) {
                        JSONObject item = items.get(selected.iterator().next());
                        if (holder[0] != null) holder[0].dismiss();
                        Extras.onWallpaperPicked(this, wallpaperScope,
                                Uri.parse(item.optString("uri")), item.optString("name"));
                        return;
                    }
                    java.util.List<JSONObject> picked = new ArrayList<>();
                    java.util.List<Integer> order = new ArrayList<>(selected);
                    Collections.sort(order);
                    for (int i : order) picked.add(items.get(i));
                    if (holder[0] != null) holder[0].dismiss();
                    for (JSONObject item : picked) {
                        sendPickedUri(chat, Uri.parse(item.optString("uri")));
                    }
                    showChat(chat.optString("id"));
                });
                bar.addView(sendBtn);
                root.addView(bar);
                holder[0] = new AlertDialog.Builder(this)
                        .setTitle(wallpaperMode ? "选择壁纸照片" : "相册")
                        .setView(root)
                        .setNegativeButton("取消", null)
                        .show();
            });
        }).start();
    }

    void loadAlbumThumb(Uri uri, ImageView iv) {
        new Thread(() -> {
            Bitmap bmp = null;
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    bmp = getContentResolver().loadThumbnail(uri, new Size(240, 240), null);
                }
            } catch (Exception ignored) {}
            if (bmp == null) {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = 8;
                    bmp = BitmapFactory.decodeStream(in, null, opts);
                } catch (Exception ignored) {}
            }
            if (bmp == null) {
                MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                try {
                    mmr.setDataSource(this, uri);
                    bmp = mmr.getFrameAtTime(0);
                } catch (Exception ignored) {} finally {
                    try { mmr.release(); } catch (Exception ignored) {}
                }
            }
            if (bmp != null) {
                final Bitmap fb = bmp;
                ui.post(() -> iv.setImageBitmap(fb));
            }
        }).start();
    }

    /** Send one picked photo/video/file URI (album or system picker). */
    void sendPickedUri(JSONObject chat, Uri uri) {
        new Thread(() -> {
            try {
                String mime = getContentResolver().getType(uri);
                String name = queryFileName(uri);
                if (mime == null) mime = guessMime(name);
                if (mime.startsWith("video/")) {
                    sendVideoUriSync(chat, uri, name);
                    return;
                }
                if (mime.startsWith("image/")) {
                    byte[] bytes;
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        bytes = compressImage(out.toByteArray());
                    }
                    final byte[] fb = bytes;
                    ui.post(() -> {
                        JSONObject m = newMessage(chat, "image", "", true);
                        try {
                            if (pendingViewOnce) { m.put("viewOnce", true); pendingViewOnce = false; }
                            m.put("mediaId", store.putMedia(fb));
                            m.put("fileName", name);
                            m.put("fileSize", fb.length);
                        } catch (Exception ignored) {}
                        addMessage(chat, m);
                        dispatch(chat, m);
                        refresh();
                    });
                    return;
                }
                // Other files: chunked large-file path.
                String msgId = Store.newId();
                JSONObject manifest;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    manifest = FileTransfer.ingest(this, msgId, in, null);
                }
                if (manifest == null) { ui.post(() -> toast("读取文件失败")); return; }
                final JSONObject fManifest = manifest;
                ui.post(() -> {
                    JSONObject m = newMessage(chat, "file", "", true);
                    try {
                        m.put("id", msgId);
                        m.put("fileName", name);
                        m.put("fileSize", fManifest.optLong("size"));
                        m.put("chunkedFile", true);
                        m.put("totalChunks", fManifest.optInt("total"));
                        m.put("sha256", fManifest.optString("sha256"));
                        m.put("sentChunks", 0);
                    } catch (Exception ignored) {}
                    addMessage(chat, m);
                    dispatch(chat, m);
                    refresh();
                });
            } catch (Exception e) {
                ui.post(() -> toast("发送失败：" + e.getMessage()));
            }
        }).start();
    }

    /** Video: thumbnail + chunked encrypted transfer (relay resumable,
     *  LAN direct multi-GB), in-chat playback. Runs on a worker thread. */
    void sendVideoUriSync(JSONObject chat, Uri uri, String name) {
        try {
            int durationSec = 0;
            byte[] thumb = null;
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try {
                mmr.setDataSource(this, uri);
                String d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (d != null) durationSec = (int) (Long.parseLong(d) / 1000);
                Bitmap frame = mmr.getFrameAtTime(0);
                if (frame != null) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    frame.compress(Bitmap.CompressFormat.JPEG, 65, out);
                    thumb = compressImage(out.toByteArray());
                }
            } catch (Exception ignored) {} finally {
                try { mmr.release(); } catch (Exception ignored) {}
            }
            String msgId = Store.newId();
            JSONObject manifest;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                manifest = FileTransfer.ingest(this, msgId, in, null);
            }
            if (manifest == null) { ui.post(() -> toast("读取视频失败")); return; }
            final JSONObject fManifest = manifest;
            final byte[] fThumb = thumb;
            final int fDur = durationSec;
            ui.post(() -> {
                JSONObject m = newMessage(chat, "video", "", true);
                try {
                    if (pendingViewOnce) { m.put("viewOnce", true); pendingViewOnce = false; }
                    m.put("id", msgId);
                    m.put("fileName", name);
                    m.put("fileSize", fManifest.optLong("size"));
                    m.put("durationSec", fDur);
                    m.put("chunkedFile", true);
                    m.put("totalChunks", fManifest.optInt("total"));
                    m.put("sha256", fManifest.optString("sha256"));
                    m.put("sentChunks", 0);
                    if (fThumb != null) m.put("thumbMediaId", store.putMedia(fThumb));
                } catch (Exception ignored) {}
                addMessage(chat, m);
                if (fManifest.optLong("size") > 100L * 1024 * 1024) {
                    toast("大视频：同一 Wi-Fi 直连最快；中继模式可能很慢");
                }
                dispatch(chat, m);
                refresh();
            });
        } catch (Exception e) {
            ui.post(() -> toast("发送视频失败：" + e.getMessage()));
        }
    }

    void playVideo(JSONObject m) {
        new Thread(() -> {
            File f = null;
            if (m.optBoolean("chunkedFile")) {
                f = FileTransfer.assemble(this, m.optString("id"),
                        m.optInt("totalChunks"), m.optString("fileName"), m.optString("sha256"));
                if (f == null) {
                    int received = FileTransfer.countChunks(this, m.optString("id"), m.optInt("totalChunks"));
                    ui.post(() -> toast("视频还没收完整（" + received + "/" + m.optInt("totalChunks") + "），等对方续传"));
                    return;
                }
            } else {
                f = store.mediaToCache(m.optString("mediaId"), m.optString("fileName", "video.mp4"));
            }
            if (f == null) { ui.post(() -> toast("视频不存在")); return; }
            final File videoFile = f;
            ui.post(() -> {
                LinearLayout box = col();
                VideoView vv = new VideoView(this);
                vv.setVideoPath(videoFile.getAbsolutePath());
                MediaController mc = new MediaController(this);
                mc.setAnchorView(vv);
                vv.setMediaController(mc);
                box.addView(vv, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(320)));
                AlertDialog dlg = new AlertDialog.Builder(this)
                        .setTitle(m.optString("fileName", "视频"))
                        .setView(box)
                        .setPositiveButton("关闭", (d, w) -> vv.stopPlayback())
                        .setOnDismissListener(d -> vv.stopPlayback())
                        .show();
                vv.setOnPreparedListener(mp -> vv.start());
                vv.setOnErrorListener((mp, what, extra) -> {
                    toast("这个视频格式手机播不了，可用文件方式打开");
                    return true;
                });
            });
        }).start();
    }

    void showAttachMenu(JSONObject chat) {
        String[] items = {"相册（照片和视频）", "系统相册选择（免权限）", "阅后即焚照片/视频（看一次）", "文件（大文件分片/直连传输）", "发起投票", "发送位置", "实时位置共享", "发送联系人名片", "定时发送文字", "贴纸包", "发送我的邀请码", "拍一拍", "群接龙", "静默发送（不提醒对方）", "语音输入（说话转文字）", "发起测验", "剧透消息", "格式消息", "消息特效"};
        new AlertDialog.Builder(this)
                .setTitle("发送")
                .setItems(items, (d, which) -> {
                    pendingAttachChatId = chat.optString("id");
                    switch (which) {
                        case 0: pendingViewOnce = false; openAlbum(chat); break;
                        case 1: pendingViewOnce = false; pickSystemMedia(); break;
                        case 2: pendingViewOnce = true; openAlbum(chat); break;
                        case 3: pickFile(false); break;
                        case 4: promptPoll(chat); break;
                        case 5: sendLocation(chat); break;
                        case 6: Extras.startLiveLocation(this, chat); break;
                        case 7: promptSendContactCard(chat); break;
                        case 8: promptScheduled(chat); break;
                        case 9: Extras.showStickers(this, chat); break;
                        case 10: sendText(chat, "加我雄聊好友，邀请码：\n" + inviteCode(), null); refresh(); break;
                        case 11: Extras.patPat(this, chat); break;
                        case 12: Extras.startChain(this, chat); break;
                        case 13: Extras.promptSilentSend(this, chat); break;
                        case 14: Extras.voiceInput(this, chat); break;
                        case 15: TgFeatures.promptQuiz(this, chat); break;
                        case 16: TgFeatures.promptSpoiler(this, chat); break;
                        case 17: TgFeatures.promptFormat(this, chat); break;
                        case 18: TgFeatures.promptEffect(this, chat); break;
                    }
                })
                .show();
    }

    void pickFile(boolean image) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(image ? "image/*" : "*/*");
        startActivityForResult(i, image ? REQ_IMAGE : REQ_FILE);
    }

    void promptPoll(JSONObject chat) {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText q = new EditText(this);
        q.setHint("投票问题");
        box.addView(q);
        EditText opts = new EditText(this);
        opts.setHint("选项，每行一个");
        opts.setMinLines(3);
        box.addView(opts);
        new AlertDialog.Builder(this)
                .setTitle("发起投票")
                .setView(box)
                .setPositiveButton("发送", (d, w) -> {
                    String question = q.getText().toString().trim();
                    JSONArray options = new JSONArray();
                    for (String line : opts.getText().toString().split("\n")) {
                        if (!line.trim().isEmpty()) options.put(line.trim());
                    }
                    if (question.isEmpty() || options.length() < 2) {
                        toast("问题和至少两个选项不能为空");
                        return;
                    }
                    JSONObject m = newMessage(chat, "poll", question, true);
                    try {
                        m.put("pollOptions", options);
                        m.put("votes", new JSONObject());
                    } catch (Exception ignored) {}
                    addMessage(chat, m);
                    dispatch(chat, m);
                    refresh();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_QR_SCAN) {
            if (resultCode == RESULT_OK && data != null && data.getStringExtra("qr") != null) {
                handleScannedText(data.getStringExtra("qr"));
            } else if (data != null && data.getStringExtra("error") != null) {
                toast(data.getStringExtra("error"));
                promptAddContact();
            }
            return;
        }
        if (resultCode != RESULT_OK) return;
        if (requestCode == REQ_STICKER_CAMERA) {
            Bitmap bmp = data == null || data.getExtras() == null ? null
                    : (Bitmap) data.getExtras().get("data");
            saveCustomSticker(bmp);
            return;
        }
        if (requestCode == REQ_STICKER_PICK) {
            Uri uri = data == null ? null : data.getData();
            if (uri == null) return;
            new Thread(() -> {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    Bitmap bmp = BitmapFactory.decodeStream(in);
                    ui.post(() -> saveCustomSticker(bmp));
                } catch (Exception e) { ui.post(() -> toast("读不到这张图片")); }
            }).start();
            return;
        }
        if (requestCode == REQ_AVATAR_CAMERA) {
            Bitmap bmp = data == null ? null
                    : (Bitmap) data.getExtras().get("data");
            previewAndSaveAvatar(bmp);
            return;
        }
        if (data == null) return;
        if (requestCode == REQ_AVATAR_PICK) {
            Uri uri = data.getData();
            if (uri == null) return;
            new Thread(() -> {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    Bitmap bmp = BitmapFactory.decodeStream(in);
                    ui.post(() -> previewAndSaveAvatar(bmp));
                } catch (Exception e) {
                    ui.post(() -> toast("读不到这张图片"));
                }
            }).start();
            return;
        }
        if (requestCode != REQ_SYSTEM_MEDIA && data.getData() == null) return;
        if (requestCode == REQ_SYSTEM_MEDIA) {
            String chatId2 = pendingAttachChatId != null ? pendingAttachChatId : currentChatId;
            JSONObject chat2 = store.findChat(chatId2);
            if (chat2 == null) return;
            java.util.List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    uris.add(data.getClipData().getItemAt(i).getUri());
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            for (Uri u : uris) sendPickedUri(chat2, u);
            return;
        }
        if (requestCode == REQ_WALLPAPER_SYSTEM) {
            String scope = pendingWallpaperScope != null ? pendingWallpaperScope : "global";
            Uri uri = data.getData();
            if (uri != null) Extras.onWallpaperPicked(this, scope, uri, queryFileName(uri));
            return;
        }
        if (requestCode == REQ_CREATE_DOC) { writeBackupTo(data.getData()); return; }
        if (requestCode == REQ_OPEN_DOC) { readBackupFrom(data.getData()); return; }
        if (requestCode != REQ_FILE && requestCode != REQ_IMAGE) return;
        Uri uri = data.getData();
        String chatId = pendingAttachChatId != null ? pendingAttachChatId : currentChatId;
        JSONObject chat = store.findChat(chatId);
        if (chat == null) return;
        new Thread(() -> {
            try {
                String name = queryFileName(uri);
                if (requestCode == REQ_FILE && !"moment".equals(pendingMomentImageChat)) {
                    // Large-file path: stream into encrypted chunks, never
                    // load the whole file into memory.
                    String msgId = Store.newId();
                    JSONObject manifest;
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        manifest = FileTransfer.ingest(this, msgId, in, null);
                    }
                    if (manifest == null) {
                        ui.post(() -> toast("读取文件失败"));
                        return;
                    }
                    final JSONObject fManifest = manifest;
                    final String fName = name;
                    ui.post(() -> {
                        try {
                            JSONObject m = newMessage(chat, "file", "", true);
                            m.put("id", msgId);
                            m.put("fileName", fName);
                            m.put("fileSize", fManifest.optLong("size"));
                            m.put("chunkedFile", true);
                            m.put("totalChunks", fManifest.optInt("total"));
                            m.put("sha256", fManifest.optString("sha256"));
                            m.put("sentChunks", 0);
                            addMessage(chat, m);
                            if (fManifest.optLong("size") > 100L * 1024 * 1024) {
                                toast("大文件：同一 Wi-Fi 直连最快；中继模式受公共中继限速/保留时间影响，可能很慢");
                            }
                            dispatch(chat, m);
                            refresh();
                        } catch (Exception ignored) {}
                    });
                    return;
                }
                byte[] bytes;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    bytes = out.toByteArray();
                }
                boolean isImage = requestCode == REQ_IMAGE;
                if (isImage) {
                    bytes = compressImage(bytes);
                }
                final byte[] finalBytes = bytes;
                final String finalName = name;
                ui.post(() -> {
                    if ("moment".equals(pendingMomentImageChat)) {
                        pendingMomentImageChat = null;
                        String text = draft;
                        draft = "";
                        postMoment(text, compressImage(finalBytes));
                        return;
                    }
                    if (finalBytes.length > 20 * 1024 * 1024) {
                        toast("图片过大，已压缩处理");
                    }
                    JSONObject m = newMessage(chat, isImage ? "image" : "file", "", true);
                    try {
                        m.put("mediaId", store.putMedia(finalBytes));
                        m.put("fileName", finalName);
                        m.put("fileSize", finalBytes.length);
                    } catch (Exception ignored) {}
                    addMessage(chat, m);
                    dispatch(chat, m);
                    if (finalBytes.length > 200 * 1024) {
                        toast("大文件分片传输中…");
                    }
                    refresh();
                });
            } catch (Exception e) {
                ui.post(() -> toast("读取文件失败"));
            }
        }).start();
    }

    byte[] compressImage(byte[] bytes) {
        try {
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bmp == null) return bytes;
            int max = 1280;
            if (bmp.getWidth() > max || bmp.getHeight() > max) {
                float scale = (float) max / Math.max(bmp.getWidth(), bmp.getHeight());
                bmp = Bitmap.createScaledBitmap(bmp,
                        Math.round(bmp.getWidth() * scale), Math.round(bmp.getHeight() * scale), true);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 72, out);
            return out.toByteArray();
        } catch (Exception e) {
            return bytes;
        }
    }
    /** Wallpaper bytes: keep more detail than chat images (max 1600px). */
    byte[] compressWallpaper(byte[] bytes) {
        try {
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bmp == null) return null;
            int max = 1600;
            if (bmp.getWidth() > max || bmp.getHeight() > max) {
                float scale = (float) max / Math.max(bmp.getWidth(), bmp.getHeight());
                bmp = Bitmap.createScaledBitmap(bmp,
                        Math.round(bmp.getWidth() * scale), Math.round(bmp.getHeight() * scale), true);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 86, out);
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }


    String queryFileName(Uri uri) {
        String name = "file";
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Exception ignored) {}
        return name == null ? "file" : name;
    }

    void openMedia(JSONObject m) {
        if (m.optBoolean("chunkedFile")) {
            File assembled = FileTransfer.assemble(this, m.optString("id"),
                    m.optInt("totalChunks"), m.optString("fileName"), m.optString("sha256"));
            if (assembled == null) {
                int received = FileTransfer.countChunks(this, m.optString("id"), m.optInt("totalChunks"));
                toast("文件还没收完整（" + received + "/" + m.optInt("totalChunks") + "），等对方续传");
                return;
            }
            try {
                File dir = new File(getCacheDir(), "share");
                if (!dir.exists()) dir.mkdirs();
                File target = new File(dir, assembled.getName().replaceFirst("^plain-", ""));
                try (InputStream in = new java.io.FileInputStream(assembled);
                     java.io.OutputStream out = new java.io.FileOutputStream(target)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                Uri uri = Uri.parse("content://com.xiongliao.app.share/" + Uri.encode(target.getName()));
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(uri, guessMime(target.getName()));
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "打开"));
            } catch (Exception e) {
                toast("打开失败：" + e.getMessage());
            }
            return;
        }
        String name = m.optString("fileName", "media");
        if ("image".equals(m.optString("kind")) && !name.contains(".")) name += ".jpg";
        File f = store.mediaToCache(m.optString("mediaId"), name);
        if (f == null) { toast("文件不存在"); return; }
        Uri uri = Uri.parse("content://com.xiongliao.app.share/" + Uri.encode(f.getName()));
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, guessMime(name));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, "打开"));
        } catch (Exception e) {
            toast("没有能打开这个文件的应用");
        }
    }

    String guessMime(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".txt")) return "text/plain";
        return "*/*";
    }

    // ---------- voice messages ----------

    void toggleRecord(JSONObject chat) {
        if (recorder != null) {
            stopRecordAndSend(chat);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            new AlertDialog.Builder(this)
                    .setTitle("允许录音？")
                    .setMessage("雄聊需要录音权限才能发语音消息。不允许也能正常打字聊天。")
                    .setPositiveButton("允许", (d, w) ->
                            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO_PERM))
                    .setNegativeButton("暂不", null)
                    .show();
            return;
        }
        try {
            recordFile = new File(getCacheDir(), "voice-" + System.currentTimeMillis() + ".m4a");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(32000);
            recorder.setAudioSamplingRate(22050);
            recorder.setOutputFile(recordFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recordStart = System.currentTimeMillis();
            toast("正在录音，再点一次麦克风发送");
            showChat(chat.optString("id"));
        } catch (Exception e) {
            recorder = null;
            toast("录音失败");
        }
    }

    void stopRecordAndSend(JSONObject chat) {
        try {
            recorder.stop();
            recorder.release();
        } catch (Exception ignored) {}
        recorder = null;
        int duration = (int) Math.max(1, (System.currentTimeMillis() - recordStart) / 1000);
        try {
            byte[] bytes = Store.readAll(recordFile);
            JSONObject m = newMessage(chat, "voice", "", true);
            m.put("mediaId", store.putMedia(bytes));
            m.put("fileName", "voice.m4a");
            m.put("fileSize", bytes.length);
            m.put("durationSec", duration);
            addMessage(chat, m);
            dispatch(chat, m);
        } catch (Exception e) {
            toast("语音发送失败");
        }
        showChat(chat.optString("id"));
    }

    AlertDialog recordOverlay;
    TextView recordOverlayText;
    Runnable recordTicker;

    void startHoldRecord(JSONObject chat, Button hold) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            new AlertDialog.Builder(this)
                    .setTitle("允许录音？")
                    .setMessage("雄聊需要录音权限才能发语音消息。不允许也能正常打字聊天。")
                    .setPositiveButton("允许", (d, w) ->
                            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO_PERM))
                    .setNegativeButton("暂不", null).show();
            return;
        }
        try {
            recordFile = new File(getCacheDir(), "voice-" + System.currentTimeMillis() + ".m4a");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(32000);
            recorder.setAudioSamplingRate(22050);
            recorder.setOutputFile(recordFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recordStart = System.currentTimeMillis();
            recordOverlayText = tv("正在录音 0 秒\n上滑取消，松开发送", 18, TEXT, true);
            recordOverlayText.setGravity(Gravity.CENTER);
            pad(recordOverlayText, 28, 28, 28, 28);
            recordOverlay = new AlertDialog.Builder(this).setView(recordOverlayText)
                    .setCancelable(false).create();
            recordOverlay.show();
            recordTicker = new Runnable() {
                @Override public void run() {
                    if (recorder == null || recordOverlayText == null) return;
                    long sec = (System.currentTimeMillis() - recordStart) / 1000;
                    if (!recordOverlayText.getText().toString().contains("取消发送")
                            || recordOverlayText.getText().toString().startsWith("正在")) {
                        recordOverlayText.setText("正在录音 " + sec + " 秒\n上滑取消，松开发送");
                    }
                    if (sec >= 60) { finishHoldRecord(chat, false); return; }
                    ui.postDelayed(this, 250);
                }
            };
            ui.postDelayed(recordTicker, 250);
        } catch (Exception e) {
            recorder = null;
            toast("录音失败，请检查麦克风权限");
        }
    }

    void finishHoldRecord(JSONObject chat, boolean cancel) {
        if (recordTicker != null) ui.removeCallbacks(recordTicker);
        if (recordOverlay != null) { recordOverlay.dismiss(); recordOverlay = null; }
        recordOverlayText = null;
        if (recorder == null) return;
        long durMs = System.currentTimeMillis() - recordStart;
        try { recorder.stop(); recorder.release(); } catch (Exception ignored) {}
        recorder = null;
        if (cancel) { toast("已取消"); return; }
        if (durMs < 800) { toast("说话时间太短，按住多说一会儿"); return; }
        try {
            byte[] bytes = Store.readAll(recordFile);
            JSONObject m = newMessage(chat, "voice", "", true);
            m.put("mediaId", store.putMedia(bytes));
            m.put("fileName", "voice.m4a");
            m.put("fileSize", bytes.length);
            m.put("durationSec", (int) Math.max(1, durMs / 1000));
            addMessage(chat, m);
            dispatch(chat, m);
        } catch (Exception e) { toast("语音发送失败"); }
        showChat(chat.optString("id"));
    }

    void playVoice(JSONObject m, Button button) {
        try {
            if (player != null) {
                player.release();
                player = null;
                button.setText("▶ 语音 " + m.optInt("durationSec") + "\"");
                return;
            }
            File f = store.mediaToCache(m.optString("mediaId"), "voice-" + m.optString("id") + ".m4a");
            if (f == null) { toast("语音不存在"); return; }
            player = new MediaPlayer();
            player.setDataSource(f.getAbsolutePath());
            player.prepare();
            player.start();
            try { m.put("voicePlayed", true); store.save(); } catch (Exception ignored) {}
            button.setText("⏹ 播放中…");
            player.setOnCompletionListener(mp -> {
                mp.release();
                player = null;
                button.setText("▶ 语音 " + m.optInt("durationSec") + "\"");
            });
        } catch (Exception e) {
            toast("播放失败");
        }
    }

    // ---------- message menu / bundles ----------

    void showMessageMenu(JSONObject chat, JSONObject m) {
        List<String> items = new ArrayList<>();
        items.add("回复");
        items.add("回应 ❤️");
        items.add("回应 👍");
        items.add("回应 🔥");
        items.add("回应 😂");
        items.add("回应 👍".equals("x") ? "" : "回应 🙏");
        items.add("复制");
        items.add("选择文字");
        items.add("转发");
        items.add("收藏到收藏夹");
        items.add("多选");
        items.add(chat.optString("pinnedMsgId").equals(m.optString("id")) ? "取消置顶消息" : "置顶消息");
        if (m.optBoolean("mine") && "text".equals(m.optString("kind"))) items.add("编辑");
        items.add("导出这条的加密包");
        items.add("翻译");
        items.add("话题回复串");
        if (!m.optString("mediaId").isEmpty()) items.add("保存媒体到相册/文件");
        items.add("分享到外部");
        items.add("查看详情");
        items.add("提醒我（定时转发到收藏夹）");
        if (!m.optBoolean("mine")) items.add("举报 / 拉黑发送者");
        if ("voice".equals(m.optString("kind"))) items.add("语音转文字");
        if ("image".equals(m.optString("kind"))) items.add("图片文字识别（OCR）");
        items.add("删除（仅删除自己这边）");
        if (m.optBoolean("mine")) items.add("撤回（对所有人删除，无时间限制）");
        else if (("group".equals(chat.optString("type")) || "channel".equals(chat.optString("type")))
                && (myPub().equals(chat.optString("ownerPub"))
                    || jsonArrayContains(chat.optJSONArray("admins"), myPub()))) {
            items.add("删除（对所有人，管理员，无时间限制）");
        }
        new AlertDialog.Builder(this)
                .setTitle(lastMessageTextPreview(m))
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    String item = items.get(which);
                    try {
                        switch (item) {
                            case "回复":
                                replyToId = m.optString("id");
                                showChat(chat.optString("id"));
                                break;
                            case "回应 ❤️": react(chat, m, "❤️"); break;
                            case "回应 👍": react(chat, m, "👍"); break;
                            case "回应 🔥": react(chat, m, "🔥"); break;
                            case "回应 😂": react(chat, m, "😂"); break;
                            case "回应 🙏": react(chat, m, "🙏"); break;
                            case "保存媒体到相册/文件": saveMessageMedia(m); break;
                            case "分享到外部":
                                shareText(lastMessageTextPreview(m));
                                break;
                            case "查看详情": {
                                StringBuilder sb = new StringBuilder();
                                sb.append("发送时间：").append(new SimpleDateFormat(
                                        "yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                                        .format(new Date(m.optLong("ts")))).append("\n");
                                sb.append("发送者：").append(m.optBoolean("mine") ? "我"
                                        : m.optString("senderName", "对方")).append("\n");
                                sb.append("类型：").append(m.optString("kind", "text")).append("\n");
                                sb.append("状态：").append(m.optString("status", "已收到")).append("\n");
                                sb.append("已读：").append(m.optBoolean("read") ? "是" : "否")
                                        .append("（本机记录；无服务器，无法显示对方精确已读时间）");
                                if (m.optBoolean("edited")) sb.append("\n已编辑");
                                new AlertDialog.Builder(this).setTitle("消息详情")
                                        .setMessage(sb.toString())
                                        .setPositiveButton("知道了", null).show();
                                break;
                            }
                            case "提醒我（定时转发到收藏夹）": {
                                EditText mins = glassInput("几分钟后提醒（例如 30）", false);
                                mins.setInputType(InputType.TYPE_CLASS_NUMBER);
                                new AlertDialog.Builder(this).setTitle("提醒我")
                                        .setView(mins)
                                        .setPositiveButton("设定", (dd, ww) -> {
                                            int n;
                                            try { n = Integer.parseInt(mins.getText().toString().trim()); }
                                            catch (Exception e) { n = 0; }
                                            if (n <= 0) { toast("请输入分钟数"); return; }
                                            JSONObject saved = store.findChat("saved");
                                            if (saved == null) { toast("收藏夹不存在"); return; }
                                            try {
                                                JSONObject copy = newMessage(saved, m.optString("kind", "text"),
                                                        "⏰ 提醒：" + lastMessageTextPreview(m), true);
                                                long at = System.currentTimeMillis() + n * 60 * 1000L;
                                                copy.put("scheduledAt", at);
                                                copy.put("status", "scheduled");
                                                if (m.has("mediaId")) copy.put("mediaId", m.optString("mediaId"));
                                                addMessage(saved, copy);
                                                JSONObject sched = new JSONObject();
                                                sched.put("msgId", copy.optString("id"));
                                                sched.put("chatId", "saved");
                                                sched.put("at", at);
                                                store.scheduled().put(sched);
                                                store.save();
                                                toast(n + " 分钟后在收藏夹提醒你（保持雄聊后台运行）");
                                            } catch (Exception ignored) {}
                                        })
                                        .setNegativeButton("取消", null).show();
                                break;
                            }
                            case "举报 / 拉黑发送者": {
                                String pub = m.optString("senderPub", chat.optString("peerPub"));
                                new AlertDialog.Builder(this).setTitle("举报 / 拉黑")
                                        .setMessage("雄聊没有中心服务器，没有客服审核。拉黑后，本机将不再接收这个发送者的消息；举报记录只存在本机。")
                                        .setPositiveButton("拉黑", (dd, ww) -> {
                                            try {
                                                JSONArray blocked = store.root.optJSONArray("blockedPubs");
                                                if (blocked == null) { blocked = new JSONArray(); store.root.put("blockedPubs", blocked); }
                                                blocked.put(pub);
                                                store.save();
                                                toast("已拉黑，不再接收对方消息");
                                            } catch (Exception ignored) {}
                                        })
                                        .setNegativeButton("取消", null).show();
                                break;
                            }
                            case "复制": copyText("消息", m.optString("body")); break;
                            case "选择文字": {
                                TextView sel = tv(m.optString("body"), 16, TEXT, false);
                                sel.setTextIsSelectable(true);
                                pad(sel, 20, 12, 20, 12);
                                new AlertDialog.Builder(this).setTitle("选择文字（长按拖动选择）")
                                        .setView(sel)
                                        .setPositiveButton("复制全部", (dd, ww) ->
                                                copyText("消息", m.optString("body")))
                                        .setNegativeButton("关闭", null).show();
                                break;
                            }
                            case "转发": promptForward(m); break;
                            case "收藏到收藏夹": Extras.collectMessage(this, chat, m); break;
                            case "多选": Extras.multiSelect(this, chat, m); break;
                            case "置顶消息":
                                chat.put("pinnedMsgId", m.optString("id"));
                                store.save(); refresh(); break;
                            case "取消置顶消息":
                                chat.put("pinnedMsgId", "");
                                store.save(); refresh(); break;
                            case "编辑":
                                editingId = m.optString("id");
                                draft = m.optString("body");
                                showChat(chat.optString("id"));
                                break;
                            case "导出这条的加密包": exportMessageBundle(chat, m); break;
                            case "翻译": Extras.translateMessage(this, m); break;
                            case "话题回复串": Extras.showThread(this, chat, m); break;
                            case "语音转文字": Extras.transcribeVoice(this, chat, m); break;
                            case "图片文字识别（OCR）": Extras.ocrImage(this, m); break;
                            case "删除（仅删除自己这边）":
                                deleteMessageNoTrace(m);
                                refresh();
                                break;
                            case "撤回（对所有人删除，无时间限制）":
                            case "删除（对所有人，管理员，无时间限制）":
                                new AlertDialog.Builder(this)
                                        .setTitle("对所有人删除？")
                                        .setMessage("没有时间限制，多久以前的消息都能删。删除后所有人那边这条消息会直接消失，不留任何痕迹和提示。\n\n提醒：对方如果已经截图或把内容保存到雄聊之外，那些副本删不掉。")
                                        .setPositiveButton("删除", (dd, ww) -> {
                                            String targetId = m.optString("id");
                                            deleteMessageNoTrace(m);
                                            sendControl(chat, "delete", targetId, "");
                                            refresh();
                                        })
                                        .setNegativeButton("取消", null)
                                        .show();
                                break;
                        }
                    } catch (Exception ignored) {}
                })
                .show();
    }

    void saveMessageMedia(JSONObject m) {
        byte[] bytes = store.getMedia(m.optString("mediaId"));
        if (bytes == null) { toast("媒体还没下载到本机"); return; }
        String kind = m.optString("kind");
        boolean video = "video".equals(kind);
        try {
            android.content.ContentValues cv = new android.content.ContentValues();
            String name = m.optString("fileName");
            if (name.isEmpty()) name = "xiongliao-" + System.currentTimeMillis() + (video ? ".mp4" : ".jpg");
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, video ? "video/mp4" : "image/jpeg");
            if (android.os.Build.VERSION.SDK_INT >= 29)
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, (video ? "Movies/雄聊" : "Pictures/雄聊"));
            Uri uri = getContentResolver().insert(video
                    ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("no uri");
            try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
                out.write(bytes);
            }
            toast("已保存到相册");
        } catch (Exception e) { toast("保存失败"); }
    }

    void react(JSONObject chat, JSONObject m, String emoji) {
        addReaction(m, emoji);
        store.save();
        sendControl(chat, "reaction", m.optString("id"), emoji);
        refresh();
    }

    void promptForward(JSONObject m) {
        List<JSONObject> chats = sortedChats("chats");
        chats.addAll(sortedChats("channels"));
        if (chats.isEmpty()) { toast("没有可转发的聊天"); return; }
        String[] titles = new String[chats.size()];
        for (int i = 0; i < chats.size(); i++) titles[i] = chats.get(i).optString("title");
        new AlertDialog.Builder(this)
                .setTitle("转发到")
                .setItems(titles, (d, which) -> {
                    JSONObject target = chats.get(which);
                    JSONObject copy = newMessage(target, m.optString("kind"), m.optString("body"), true);
                    try {
                        if (m.has("mediaId")) copy.put("mediaId", m.optString("mediaId"));
                        if (m.has("fileName")) copy.put("fileName", m.optString("fileName"));
                        if (m.has("fileSize")) copy.put("fileSize", m.optLong("fileSize"));
                        if (m.has("durationSec")) copy.put("durationSec", m.optInt("durationSec"));
                        if (m.has("pollOptions")) copy.put("pollOptions", m.optJSONArray("pollOptions"));
                    } catch (Exception ignored) {}
                    addMessage(target, copy);
                    dispatch(target, copy);
                    toast("已转发到 " + target.optString("title"));
                })
                .show();
    }

    void exportMessageBundle(JSONObject chat, JSONObject m) {
        new Thread(() -> {
            try {
                String bundle = makeBundle(chat, payloadFor(chat, m));
                ui.post(() -> showBundleDialog(bundle));
            } catch (Exception e) {
                ui.post(() -> toast("导出失败：这个聊天不支持加密包"));
            }
        }).start();
    }

    void exportChatBundle(JSONObject chat) {
        List<JSONObject> msgs = chatMessages(chat.optString("id"));
        if (msgs.isEmpty()) { toast("这个聊天还没有消息"); return; }
        exportMessageBundle(chat, msgs.get(msgs.size() - 1));
    }

    String makeBundle(JSONObject chat, JSONObject payload) throws Exception {
        String type = chat.optString("type");
        if ("dm".equals(type)) {
            return Crypto.encryptTo(myPriv(), myPub(), myName(), chat.optString("peerPub"), payload);
        } else if ("group".equals(type) || "channel".equals(type)) {
            return Crypto.encryptGroup(Crypto.unb64(chat.optString("groupKey")),
                    myPub(), myName(), chat.optString("id"), payload, myPriv());
        }
        throw new Exception("local chat");
    }

    void showBundleDialog(String bundle) {
        String wrapped = "XLB1." + Crypto.b64url(bundle.getBytes(StandardCharsets.UTF_8));
        new AlertDialog.Builder(this)
                .setTitle("加密消息包")
                .setMessage("把这串文字通过任何方式发给对方，对方在雄聊里导入即可解密。只有对方能看。\n\n" + wrapped)
                .setPositiveButton("复制", (d, w) -> copyText("加密消息包", wrapped))
                .setNeutralButton("分享", (d, w) -> shareText(wrapped))
                .setNegativeButton("关闭", null)
                .show();
    }

    void promptImportBundle() {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText input = new EditText(this);
        input.setHint("粘贴 XLB1. 开头的加密消息包");
        input.setMinLines(4);
        String clip = clipboardText();
        if (clip.startsWith("XLB1.")) input.setText(clip);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("导入加密消息包")
                .setView(box)
                .setPositiveButton("导入", (d, w) -> {
                    String code = input.getText().toString().trim();
                    try {
                        if (code.startsWith("XLB1.")) {
                            code = new String(Crypto.unb64url(code.substring(5)), StandardCharsets.UTF_8);
                        }
                        processBundle(code, "import");
                        toast("导入完成");
                    } catch (Exception e) {
                        toast("导入失败，检查消息包是否完整");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void promptLanSend(JSONObject chat) {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        box.addView(tv("同一 Wi-Fi 下，把最近一条消息直接点对点发给对方，不经过中继。对方的局域网 IP 在他的设置页能看到。本机 IP：" + Net.localIp(),
                13, MUTED, false));
        EditText input = new EditText(this);
        input.setHint("对方 IP，例如 192.168.1.23");
        if ("dm".equals(chat.optString("type"))) {
            JSONObject c = store.findContact(chat.optString("peerPub"));
            if (c != null) input.setText(c.optString("lanIp", ""));
        }
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("局域网直连发送")
                .setView(box)
                .setPositiveButton("发送", (d, w) -> {
                    String ip = input.getText().toString().trim();
                    List<JSONObject> msgs = chatMessages(chat.optString("id"));
                    if (msgs.isEmpty()) { toast("还没有消息可发"); return; }
                    JSONObject last = null;
                    for (int i = msgs.size() - 1; i >= 0; i--) {
                        if (msgs.get(i).optBoolean("mine")) { last = msgs.get(i); break; }
                    }
                    if (last == null) { toast("还没有你发的消息"); return; }
                    final JSONObject toSend = last;
                    new Thread(() -> {
                        boolean ok = false;
                        try {
                            ok = Net.lanSend(ip, makeBundle(chat, payloadFor(chat, toSend)));
                        } catch (Exception ignored) {}
                        final boolean result = ok;
                        ui.post(() -> toast(result ? "局域网发送成功" : "发送失败，检查 IP 和 Wi-Fi"));
                    }).start();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- password vault （密码库） ----------

    void vaultSaveAccountPassword(String type, String accountId, String password, String recoveryCode) {
        try {
            JSONArray vault = store.vault();
            String title = "雄聊账号 " + accountId;
            JSONObject entry = null;
            for (int i = 0; i < vault.length(); i++) {
                JSONObject e = vault.optJSONObject(i);
                if (e != null && title.equals(e.optString("title"))) { entry = e; break; }
            }
            if (entry == null) {
                entry = new JSONObject();
                entry.put("id", Store.newId());
                entry.put("title", title);
                vault.put(entry);
            }
            entry.put("username", accountId);
            entry.put("accountType", type);
            entry.put("password", password);
            if (recoveryCode != null) entry.put("recoveryCode", recoveryCode);
            entry.put("note", "雄聊登录密码" + (recoveryCode != null ? " + 恢复码" : ""));
            entry.put("ts", System.currentTimeMillis());
            store.save();
        } catch (Exception ignored) {}
    }

    boolean vaultIsUnlocked() {
        return System.currentTimeMillis() < vaultUnlockedUntil;
    }

    void vaultUnlock(Runnable after) {
        if (vaultIsUnlocked()) { after.run(); return; }
        if (System.currentTimeMillis() < vaultLockoutUntil) {
            toast("密码库已锁定，请稍后再试");
            return;
        }
        boolean hasPin = !store.settings().optString("vaultPinHash", "").isEmpty();
        BiometricManager bm = (BiometricManager) getSystemService(Context.BIOMETRIC_SERVICE);
        boolean canBio = bm != null && android.os.Build.VERSION.SDK_INT >= 28
                && bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
        boolean canDeviceCred = android.os.Build.VERSION.SDK_INT >= 30
                && BioUnlock.support(this) == BioUnlock.SUPPORT_OK;
        if (canBio || canDeviceCred) {
            BiometricPrompt.Builder pb = new BiometricPrompt.Builder(this)
                    .setTitle("解锁密码库")
                    .setSubtitle("用指纹、面容或手机锁屏密码解锁，只有你本人能打开");
            if (canDeviceCred) {
                pb.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
            } else {
                pb.setNegativeButton("用 PIN 解锁", getMainExecutor(),
                        (d, w) -> vaultUnlockWithPin(after));
            }
            BiometricPrompt prompt = pb.build();
            prompt.authenticate(new CancellationSignal(), getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            vaultFails = 0;
                            vaultUnlockedUntil = System.currentTimeMillis() + 2 * 60 * 1000;
                            after.run();
                        }
                        @Override public void onAuthenticationError(int code, CharSequence msg) {
                            // 13 = negative button, 10/5 = user canceled (framework codes)
                            if (code != 13 && code != 10 && code != 5) {
                                toast("生物识别失败：" + msg);
                            }
                        }
                        @Override public void onAuthenticationFailed() {
                            vaultFails++;
                            if (vaultFails >= 5) {
                                vaultLockoutUntil = System.currentTimeMillis() + 60 * 1000;
                                vaultFails = 0;
                            }
                        }
                    });
        } else if (hasPin) {
            vaultUnlockWithPin(after);
        } else {
            promptSetVaultPin(after);
        }
    }

    void vaultUnlockWithPin(Runnable after) {
        if (store.settings().optString("vaultPinHash", "").isEmpty()) {
            promptSetVaultPin(after);
            return;
        }
        EditText pin = glassInput("密码库 PIN", true);
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        new AlertDialog.Builder(this)
                .setTitle("解锁密码库")
                .setView(pin)
                .setPositiveButton("解锁", (d, w) -> {
                    String hash = Crypto.sha256Hex("xl-vault-pin:" + pin.getText().toString());
                    if (hash.equals(store.settings().optString("vaultPinHash"))) {
                        vaultFails = 0;
                        vaultUnlockedUntil = System.currentTimeMillis() + 2 * 60 * 1000;
                        after.run();
                    } else {
                        vaultFails++;
                        if (vaultFails >= 5) {
                            vaultLockoutUntil = System.currentTimeMillis() + 60 * 1000;
                            vaultFails = 0;
                            toast("错误次数太多，密码库锁定 1 分钟");
                        } else {
                            toast("PIN 不对");
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void promptSetVaultPin(Runnable after) {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        box.addView(tv("给密码库设置一个独立 PIN。以后查看密码需要指纹/面容或这个 PIN。密码库只存在这台手机上，用设备密钥加密，别人拿不到也打不开。", 13, MUTED, false));
        box.addView(spacer(8));
        EditText pin = glassInput("新 PIN（至少 4 位数字）", true);
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(pin);
        new AlertDialog.Builder(this)
                .setTitle("设置密码库 PIN")
                .setView(box)
                .setPositiveButton("设置并解锁", (d, w) -> {
                    String p = pin.getText().toString().trim();
                    if (p.length() < 4) { toast("PIN 至少 4 位"); return; }
                    try {
                        store.settings().put("vaultPinHash", Crypto.sha256Hex("xl-vault-pin:" + p));
                    } catch (Exception ignored) {}
                    store.save();
                    vaultUnlockedUntil = System.currentTimeMillis() + 2 * 60 * 1000;
                    toast("密码库 PIN 已设置");
                    if (after != null) after.run();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void vaultAutofill(EditText accountInput, EditText passInput) {
        vaultUnlock(() -> {
            JSONArray vault = store.vault();
            java.util.List<JSONObject> accounts = new ArrayList<>();
            for (int i = 0; i < vault.length(); i++) {
                JSONObject e = vault.optJSONObject(i);
                if (e != null && e.optString("title").startsWith("雄聊账号")) accounts.add(e);
            }
            if (accounts.isEmpty()) { toast("密码库里还没有雄聊账号密码"); return; }
            if (accounts.size() == 1) {
                JSONObject e = accounts.get(0);
                accountInput.setText(e.optString("username"));
                passInput.setText(e.optString("password"));
                toast("已从密码库填充");
                return;
            }
            String[] titles = new String[accounts.size()];
            for (int i = 0; i < accounts.size(); i++) titles[i] = accounts.get(i).optString("title");
            new AlertDialog.Builder(this)
                    .setTitle("选择账号")
                    .setItems(titles, (d, which) -> {
                        JSONObject e = accounts.get(which);
                        accountInput.setText(e.optString("username"));
                        passInput.setText(e.optString("password"));
                        toast("已从密码库填充");
                    })
                    .show();
        });
    }

    void showVault() {
        vaultUnlock(() -> {
            currentChatId = null;
            ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
            scroll.setBackground(backdropDrawable());
            LinearLayout root = col();
            pad(root, 16, 20, 16, 28);
            scroll.addView(root);
            LinearLayout header = row();
            Button back = btn("←", CARD, GOLD_LIGHT);
            back.setOnClickListener(v -> showMain());
            header.addView(back);
            TextView t = tv("  🔐 密码库", 21, GOLD_LIGHT, true);
            t.setLayoutParams(lpWeight());
            header.addView(t);
            Button lock = ghostBtn("锁定");
            lock.setOnClickListener(v -> { vaultUnlockedUntil = 0; showMain(); });
            header.addView(lock);
            root.addView(header);
            root.addView(spacer(8));
            root.addView(tv("密码只存在这台手机上，加密保存。2 分钟无操作或切到后台会自动锁定。", 12.5f, MUTED, false));
            root.addView(spacer(12));

            JSONArray vault = store.vault();
            if (vault.length() == 0) {
                root.addView(tv("密码库还是空的。注册雄聊账号后，密码和恢复码会自动存进来。", 14, MUTED, false));
                root.addView(spacer(10));
            }
            for (int i = 0; i < vault.length(); i++) {
                JSONObject e = vault.optJSONObject(i);
                if (e == null) continue;
                LinearLayout card = col();
                card.setBackground(glassDrawable(22));
                card.setElevation(dp(8));
                pad(card, 16, 13, 16, 13);
                card.addView(tv(e.optString("title"), 15.5f, TEXT, true));
                if (!e.optString("username").isEmpty()) {
                    card.addView(tv("账号：" + e.optString("username"), 13, MUTED, false));
                }
                TextView pw = tv("密码：••••••••（点按查看）", 13.5f, GOLD_LIGHT, false);
                final JSONObject entry = e;
                pw.setOnClickListener(v -> {
                    if (!vaultIsUnlocked()) { vaultUnlock(() -> showVault()); return; }
                    pw.setText("密码：" + entry.optString("password"));
                    vaultUnlockedUntil = System.currentTimeMillis() + 2 * 60 * 1000;
                });
                card.addView(pw);
                if (!e.optString("recoveryCode").isEmpty()) {
                    TextView rc = tv("恢复码：••••（点按查看）", 13, MUTED, false);
                    rc.setOnClickListener(v -> {
                        if (!vaultIsUnlocked()) { vaultUnlock(() -> showVault()); return; }
                        rc.setText("恢复码：" + entry.optString("recoveryCode"));
                    });
                    card.addView(rc);
                }
                if (!e.optString("note").isEmpty()) {
                    card.addView(tv(e.optString("note"), 12, MUTED, false));
                }
                LinearLayout actions = row();
                Button copy = ghostBtn("复制密码");
                copy.setOnClickListener(v -> {
                    if (!vaultIsUnlocked()) { vaultUnlock(() -> showVault()); return; }
                    copyText("密码", entry.optString("password"));
                });
                actions.addView(copy);
                Button edit = ghostBtn("编辑");
                edit.setOnClickListener(v -> promptVaultEntry(entry));
                actions.addView(edit);
                Button del = btn("删除", Color.parseColor("#3A1420"), DANGER);
                del.setOnClickListener(v -> new AlertDialog.Builder(this)
                        .setTitle("删除这条密码？")
                        .setMessage(entry.optString("title"))
                        .setPositiveButton("删除", (d, w) -> {
                            JSONArray a = store.vault();
                            for (int j = a.length() - 1; j >= 0; j--) {
                                JSONObject x = a.optJSONObject(j);
                                if (x != null && entry.optString("id").equals(x.optString("id"))) a.remove(j);
                            }
                            store.save();
                            showVault();
                        })
                        .setNegativeButton("取消", null)
                        .show());
                actions.addView(del);
                card.addView(spacer(8));
                card.addView(actions);
                root.addView(card);
                root.addView(spacer(10));
            }

            Button add = goldBtn("＋ 添加密码");
            add.setOnClickListener(v -> promptVaultEntry(null));
            root.addView(add);
            root.addView(spacer(10));
            LinearLayout io = row();
            Button exportBtn = ghostBtn("导出密码库备份");
            exportBtn.setLayoutParams(lpWeight());
            exportBtn.setOnClickListener(v -> promptBackupPassword("export-vault"));
            io.addView(exportBtn);
            Button importBtn = ghostBtn("导入密码库备份");
            LinearLayout.LayoutParams ilp = lpWeight();
            ilp.setMargins(dp(10), 0, 0, 0);
            importBtn.setLayoutParams(ilp);
            importBtn.setOnClickListener(v -> promptBackupPassword("import-vault"));
            io.addView(importBtn);
            root.addView(io);
            root.addView(spacer(10));
            Button security = ghostBtn("密码库安全说明");
            security.setOnClickListener(v -> showVaultSecurity());
            root.addView(security);
            setScreen(scroll);
        });
    }

    void promptVaultEntry(JSONObject existing) {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText title = glassInput("标题（例如：邮箱、银行）", false);
        EditText user = glassInput("账号/用户名", false);
        EditText pass = glassInput("密码", false);
        EditText note = glassInput("备注（可不填）", false);
        if (existing != null) {
            title.setText(existing.optString("title"));
            user.setText(existing.optString("username"));
            pass.setText(existing.optString("password"));
            note.setText(existing.optString("note"));
        }
        box.addView(title); box.addView(spacer(8));
        box.addView(user); box.addView(spacer(8));
        box.addView(pass); box.addView(spacer(8));
        box.addView(note);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle(existing == null ? "添加密码" : "编辑密码")
                .setView(scroll)
                .setPositiveButton("保存", (d, w) -> {
                    try {
                        JSONObject e = existing;
                        if (e == null) {
                            e = new JSONObject();
                            e.put("id", Store.newId());
                            store.vault().put(e);
                        }
                        e.put("title", title.getText().toString().trim().isEmpty()
                                ? "未命名" : title.getText().toString().trim());
                        e.put("username", user.getText().toString().trim());
                        e.put("password", pass.getText().toString());
                        e.put("note", note.getText().toString().trim());
                        e.put("ts", System.currentTimeMillis());
                        store.save();
                        toast("已保存到密码库");
                        showVault();
                    } catch (Exception ex) {
                        toast("保存失败");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void showVaultSecurity() {
        new AlertDialog.Builder(this)
                .setTitle("🔐 密码库安全说明")
                .setMessage("密码库怎么解锁？\n"
                        + "只有你本人能解锁：用你的指纹/面容，或者你设置的密码库 PIN。解锁后 2 分钟自动锁定，切到后台立刻锁定，输错多次会暂时锁定。\n\n"
                        + "为什么别人打不开你的密码库？\n"
                        + "你的密码只存在你自己的手机上，用这台手机的设备密钥（Android Keystore）加密。密码从不上传，中继上只有用你密码加密过的身份密文，没有你的密码谁也解不开。\n\n"
                        + "为什么你打不开别人的？\n"
                        + "道理一样：每个人的密码库都在他自己手机上，别人的登录密文是用他自己的密码加密的。你没有他的密码和恢复码，就解不开——这正是去中心化的意义，没有管理员能偷看或重置。\n\n"
                        + "手机丢了怎么办？\n"
                        + "用恢复码在新手机找回账号、重设密码；密码库可以提前导出加密备份文件，换手机导入。\n\n"
                        + "最后的底线：\n"
                        + "密码忘了、恢复码也丢了、密码库备份也没有——账号就真的找不回来了。没有服务器，没有客服能帮你重置。所以请保存好恢复码，并导出密码库备份。")
                .setPositiveButton("知道了", null)
                .show();
    }

    // ---------- backup / sync ----------

    void promptBackupPassword(String mode) {
        EditText pass = glassInput("备份文件密码（至少 8 位）", true);
        String title;
        switch (mode) {
            case "export-all": title = "导出全部数据备份"; break;
            case "import-all": title = "导入全部数据备份"; break;
            case "export-vault": title = "导出密码库备份"; break;
            default: title = "导入密码库备份"; break;
        }
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage("备份文件用这个密码加密。换手机/重装后，用同一密码导入即可恢复。密码忘了备份文件也打不开。")
                .setView(pass)
                .setPositiveButton("继续", (d, w) -> {
                    String pw = pass.getText().toString();
                    if (pw.length() < 8) { toast("备份密码至少 8 位"); return; }
                    pendingBackupMode = mode;
                    pendingBackupPassword = pw;
                    if (mode.startsWith("export")) {
                        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        i.addCategory(Intent.CATEGORY_OPENABLE);
                        i.setType("application/octet-stream");
                        i.putExtra(Intent.EXTRA_TITLE,
                                mode.equals("export-vault") ? "xiongliao-vault-backup.xlbak"
                                        : "xiongliao-backup.xlbak");
                        startActivityForResult(i, REQ_CREATE_DOC);
                    } else {
                        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        i.addCategory(Intent.CATEGORY_OPENABLE);
                        i.setType("*/*");
                        startActivityForResult(i, REQ_OPEN_DOC);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    byte[] backupPlain(String mode) throws Exception {
        JSONObject o = new JSONObject();
        o.put("v", 2);
        o.put("kind", mode);
        o.put("ts", System.currentTimeMillis());
        if (mode.equals("export-vault")) {
            o.put("vault", store.vault());
        } else {
            // Full data minus media blobs (media stays on device; identity,
            // contacts, chats, messages, moments, vault, settings included).
            JSONObject rootCopy = new JSONObject(store.root.toString());
            o.put("root", rootCopy);
        }
        return o.toString().getBytes(StandardCharsets.UTF_8);
    }

    void writeBackupTo(Uri uri) {
        new Thread(() -> {
            try {
                byte[] key = Account.pbkdf2(pendingBackupPassword,
                        "xiongliao-backup-v2".getBytes(StandardCharsets.UTF_8), 150000);
                byte[] blob = Crypto.aesEncrypt(key, backupPlain(pendingBackupMode));
                try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
                    out.write(blob);
                }
                ui.post(() -> toast("备份已导出，请妥善保管文件和密码"));
            } catch (Exception e) {
                ui.post(() -> toast("导出失败：" + e.getMessage()));
            }
        }).start();
    }

    void readBackupFrom(Uri uri) {
        final String mode = pendingBackupMode;
        final String pw = pendingBackupPassword;
        new Thread(() -> {
            try {
                byte[] blob;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    blob = out.toByteArray();
                }
                byte[] key = Account.pbkdf2(pw,
                        "xiongliao-backup-v2".getBytes(StandardCharsets.UTF_8), 150000);
                byte[] plain = Crypto.aesDecrypt(key, blob);
                JSONObject o = new JSONObject(new String(plain, StandardCharsets.UTF_8));
                ui.post(() -> {
                    try {
                        if ("import-vault".equals(mode)) {
                            JSONArray imported = o.optJSONArray("vault");
                            if (imported == null) { toast("这不是密码库备份文件"); return; }
                            JSONArray vault = store.vault();
                            int added = 0;
                            for (int i = 0; i < imported.length(); i++) {
                                JSONObject e = imported.optJSONObject(i);
                                if (e == null) continue;
                                boolean exists = false;
                                for (int j = 0; j < vault.length(); j++) {
                                    JSONObject x = vault.optJSONObject(j);
                                    if (x != null && e.optString("title").equals(x.optString("title"))
                                            && e.optString("username").equals(x.optString("username"))) {
                                        exists = true;
                                        break;
                                    }
                                }
                                if (!exists) { vault.put(e); added++; }
                            }
                            store.save();
                            toast("密码库导入完成，新增 " + added + " 条");
                            showVault();
                        } else {
                            JSONObject root = o.optJSONObject("root");
                            if (root == null) { toast("这不是全部数据备份文件"); return; }
                            store.root = root;
                            store.save();
                            unlocked = store.hasIdentity();
                            ensureBuiltInChats();
                            if (unlocked) {
                                startTransports();
                                RelayService.start(this);
                                toast("全部数据已恢复");
                                showMain();
                            } else {
                                toast("备份已导入，请登录或注册");
                                showOnboarding();
                            }
                        }
                    } catch (Exception e) {
                        toast("导入失败：" + e.getMessage());
                    }
                });
            } catch (Exception e) {
                ui.post(() -> toast("导入失败：密码不对或文件损坏"));
            }
        }).start();
    }

    void promptSync(boolean upload) {
        JSONObject id = store.identity();
        String type = id == null ? "" : id.optString("accountType", "");
        String accountId = id == null ? "" : id.optString("accountId", "");
        if (type.isEmpty() || accountId.isEmpty()) {
            toast("多设备同步需要先注册/绑定账号（设置 → 账号）");
            return;
        }
        EditText pass = glassInput("账号密码", true);
        new AlertDialog.Builder(this)
                .setTitle(upload ? "同步上传到其他设备" : "从其他设备同步下载")
                .setMessage(upload
                        ? "把聊天、联系人、动态、密码库加密后发布到中继，另一台手机登录同一账号后可下载。媒体文件不同步。"
                        : "下载另一台手机同步上来的数据，会覆盖本机聊天/联系人/动态/密码库。")
                .setView(pass)
                .setPositiveButton(upload ? "上传" : "下载", (d, w) -> {
                    String password = pass.getText().toString();
                    if (password.length() < 8) { toast("密码至少 8 位"); return; }
                    if (upload) syncUpload(type, accountId, password);
                    else syncDownload(type, accountId, password);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void syncUpload(String type, String accountId, String password) {
        toast("正在同步上传…");
        new Thread(() -> {
            try {
                JSONObject state = new JSONObject();
                state.put("contacts", store.contacts());
                state.put("chats", store.chats());
                state.put("messages", store.messages());
                state.put("moments", store.moments());
                state.put("vault", store.vault());
                state.put("ts", System.currentTimeMillis());
                byte[] salt = new byte[16];
                new java.security.SecureRandom().nextBytes(salt);
                byte[] key = Account.pbkdf2(password, salt, 150000);
                JSONObject blob = new JSONObject();
                blob.put("v", 2);
                blob.put("kind", "xl-sync");
                blob.put("salt", Crypto.b64(salt));
                blob.put("ct", Crypto.b64(Crypto.aesEncrypt(key,
                        state.toString().getBytes(StandardCharsets.UTF_8))));
                String hash = Account.accountHash(type, accountId);
                boolean ok = Nostr.publish(Nostr.DEFAULT_RELAYS,
                        Account.syncSeed(type, accountId, password),
                        30078, "xl-sync-" + hash, blob.toString(), 10000);
                boolean ok2 = publishToRelays("xl-sync-" + hash.substring(0, 40), blob.toString());
                ui.post(() -> toast(ok || ok2 ? "同步上传成功" : "同步上传失败，检查网络"));
            } catch (Exception e) {
                ui.post(() -> toast("同步上传失败"));
            }
        }).start();
    }

    void syncDownload(String type, String accountId, String password) {
        toast("正在同步下载…");
        new Thread(() -> {
            JSONObject state = null;
            try {
                String hash = Account.accountHash(type, accountId);
                String author = Nostr.pubkeyHexFromSeed(Account.syncSeed(type, accountId, password));
                String content = Nostr.fetch(Nostr.DEFAULT_RELAYS, author, 30078, "xl-sync-" + hash, 10000);
                if (content == null) {
                    content = fetchFromRelays("xl-sync-" + hash.substring(0, 40), "xl-sync");
                }
                if (content != null) {
                    JSONObject blob = new JSONObject(content);
                    byte[] key = Account.pbkdf2(password, Crypto.unb64(blob.optString("salt")), 150000);
                    byte[] plain = Crypto.aesDecrypt(key, Crypto.unb64(blob.optString("ct")));
                    state = new JSONObject(new String(plain, StandardCharsets.UTF_8));
                }
            } catch (Exception ignored) {}
            final JSONObject result = state;
            ui.post(() -> {
                if (result == null) { toast("没有找到同步数据，或密码不对"); return; }
                try {
                    if (result.optJSONArray("contacts") != null) store.root.put("contacts", result.optJSONArray("contacts"));
                    if (result.optJSONArray("chats") != null) store.root.put("chats", result.optJSONArray("chats"));
                    if (result.optJSONArray("messages") != null) store.root.put("messages", result.optJSONArray("messages"));
                    if (result.optJSONArray("moments") != null) store.root.put("moments", result.optJSONArray("moments"));
                    if (result.optJSONArray("vault") != null) store.root.put("vault", result.optJSONArray("vault"));
                    store.save();
                    ensureBuiltInChats();
                    toast("同步下载完成");
                    showMain();
                } catch (Exception e) {
                    toast("同步下载失败");
                }
            });
        }).start();
    }

    // ---------- author card ----------

    /** Compact author row: slim liquid-glass card, links tappable. */
    View authorCard() {
        LinearLayout card = row();
        card.setBackground(glassDrawable(20));
        card.setElevation(dp(6));
        pad(card, 12, 9, 12, 9);
        card.addView(avatar("雄", 36));
        LinearLayout mid = col();
        mid.setLayoutParams(lpWeight());
        pad(mid, 10, 0, 8, 0);
        TextView line1 = tv("雄聊 v0.1 · 作者 @D6X88", 14.5f, TEXT, true);
        line1.setSingleLine(true);
        line1.setOnClickListener(v -> openUrl("https://t.me/D6X88"));
        mid.addView(line1);
        TextView line2 = tv("频道 t.me/xijinping5864", 12, GOLD, false);
        line2.setSingleLine(true);
        line2.setOnClickListener(v -> openUrl("https://t.me/xijinping5864"));
        mid.addView(line2);
        card.addView(mid);
        TextView chip = tv("频道 ›", 12.5f, GOLD_LIGHT, true);
        chip.setBackground(glassDrawable(14));
        pad(chip, 10, 6, 10, 6);
        chip.setOnClickListener(v -> openUrl("https://t.me/xijinping5864"));
        card.addView(chip);
        return card;
    }

    // ---------- moments （动态） ----------

    View buildMomentsPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout list = col();
        pad(list, 12, 4, 12, 90);
        scroll.addView(list);
        Button post = goldBtn("发布动态（加密分享给好友）");
        post.setOnClickListener(v -> promptPostMoment());
        list.addView(post);
        list.addView(spacer(12));
        JSONArray moments = store.moments();
        java.util.List<JSONObject> sorted = new ArrayList<>();
        for (int i = 0; i < moments.length(); i++) {
            JSONObject m = moments.optJSONObject(i);
            if (m != null) sorted.add(m);
        }
        Collections.sort(sorted, (a, b) -> Long.compare(b.optLong("ts"), a.optLong("ts")));
        if (sorted.isEmpty()) {
            TextView empty = tv("还没有动态。发布一条，只会加密分享给你的好友，中继看不到内容。", 14, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            pad(empty, 24, 36, 24, 24);
            list.addView(empty);
        }
        for (JSONObject m : sorted) {
            LinearLayout card = col();
            card.setBackground(glassDrawable(22));
            card.setElevation(dp(8));
            pad(card, 16, 13, 16, 13);
            LinearLayout head = row();
            head.addView(avatar(m.optString("authorName", "友"), 40));
            LinearLayout hmid = col();
            hmid.setLayoutParams(lpWeight());
            pad(hmid, 10, 0, 0, 0);
            hmid.addView(tv(m.optString("authorName", "好友"), 15, TEXT, true));
            hmid.addView(tv(fmtTime(m.optLong("ts")), 11.5f, MUTED, false));
            head.addView(hmid);
            card.addView(head);
            card.addView(spacer(8));
            if (!m.optString("body").isEmpty()) {
                card.addView(tv(m.optString("body"), 15, TEXT, false));
            }
            String mediaId = m.optString("mediaId", "");
            if (!mediaId.isEmpty()) {
                byte[] bytes = store.getMedia(mediaId);
                if (bytes != null) {
                    Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (bmp != null) {
                        ImageView iv = new ImageView(this);
                        iv.setImageBitmap(bmp);
                        iv.setAdjustViewBounds(true);
                        iv.setLayoutParams(new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                        card.addView(spacer(8));
                        card.addView(iv);
                    }
                }
            }
            JSONArray likes = m.optJSONArray("likes");
            int likeCount = likes == null ? 0 : likes.length();
            JSONArray comments = m.optJSONArray("comments");
            card.addView(spacer(8));
            LinearLayout actions = row();
            Button like = ghostBtn("❤️ " + likeCount);
            like.setOnClickListener(v -> likeMoment(m));
            actions.addView(like);
            Button comment = ghostBtn("💬 评论");
            comment.setOnClickListener(v -> promptCommentMoment(m));
            actions.addView(comment);
            if (myPub().equals(m.optString("authorPub"))) {
                Button del = btn("删除", Color.parseColor("#3A1420"), DANGER);
                del.setOnClickListener(v -> {
                    JSONArray a = store.moments();
                    for (int i = a.length() - 1; i >= 0; i--) {
                        JSONObject x = a.optJSONObject(i);
                        if (x != null && m.optString("id").equals(x.optString("id"))) a.remove(i);
                    }
                    store.save();
                    showMain();
                });
                actions.addView(del);
            }
            card.addView(actions);
            if (comments != null && comments.length() > 0) {
                card.addView(spacer(6));
                for (int i = 0; i < comments.length(); i++) {
                    JSONObject c = comments.optJSONObject(i);
                    if (c != null) {
                        card.addView(tv(c.optString("name") + "：" + c.optString("body"), 13, MUTED, false));
                    }
                }
            }
            card.setLongClickable(true);
            View.OnLongClickListener momentLong = v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                List<String> opts = new ArrayList<>();
                opts.add("复制动态文字");
                opts.add("选择文字");
                if (myPub().equals(m.optString("authorPub"))) opts.add("删除动态");
                new AlertDialog.Builder(this).setTitle("动态")
                        .setItems(opts.toArray(new String[0]), (d, w) -> {
                            String o = opts.get(w);
                            if ("复制动态文字".equals(o)) copyText("动态", m.optString("body"));
                            else if ("选择文字".equals(o)) {
                                TextView sel = tv(m.optString("body"), 16, TEXT, false);
                                sel.setTextIsSelectable(true);
                                pad(sel, 20, 12, 20, 12);
                                new AlertDialog.Builder(this).setTitle("选择文字")
                                        .setView(sel).setNegativeButton("关闭", null).show();
                            } else if ("删除动态".equals(o)) {
                                JSONArray a = store.moments();
                                for (int i = a.length() - 1; i >= 0; i--) {
                                    JSONObject x = a.optJSONObject(i);
                                    if (x != null && m.optString("id").equals(x.optString("id"))) a.remove(i);
                                }
                                store.save(); showMain();
                            }
                        }).show();
                return true;
            };
            card.setOnLongClickListener(momentLong);
            attachLongClickRecursive(card, momentLong);
            list.addView(card);
            list.addView(spacer(10));
        }
        return scroll;
    }

    void promptPostMoment() {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText input = glassInput("分享这一刻…", false);
        input.setMinLines(3);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("发布动态")
                .setView(box)
                .setPositiveButton("发布", (d, w) -> {
                    String text = input.getText().toString().trim();
                    if (text.isEmpty()) { toast("先写点内容"); return; }
                    postMoment(text, null);
                })
                .setNeutralButton("带图片发布", (d, w) -> {
                    draft = input.getText().toString();
                    pendingMomentImageChat = "moment";
                    pickFile(true);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void postMoment(String text, byte[] imageBytes) {
        try {
            JSONObject m = new JSONObject();
            m.put("id", Store.newId());
            m.put("authorPub", myPub());
            m.put("authorName", myName());
            m.put("body", text);
            m.put("ts", System.currentTimeMillis());
            m.put("likes", new JSONArray());
            m.put("comments", new JSONArray());
            if (imageBytes != null) m.put("mediaId", store.putMedia(imageBytes));
            store.moments().put(m);
            store.save();
            // E2EE share to every contact
            JSONObject p = new JSONObject();
            p.put("type", "moment");
            p.put("momentId", m.optString("id"));
            p.put("body", text);
            p.put("ts", m.optLong("ts"));
            if (imageBytes != null && imageBytes.length <= 900 * 1024) {
                p.put("mediaB64", Crypto.b64(imageBytes));
            }
            JSONArray contacts = store.contacts();
            new Thread(() -> {
                for (int i = 0; i < contacts.length(); i++) {
                    JSONObject c = contacts.optJSONObject(i);
                    if (c == null) continue;
                    try {
                        Signaling.sendPayload(this, c.optString("pub"), p);
                    } catch (Exception ignored) {}
                }
            }).start();
            toast("动态已发布");
            currentTab = "moments";
            showMain();
        } catch (Exception e) {
            toast("发布失败");
        }
    }

    void likeMoment(JSONObject m) {
        try {
            JSONArray likes = m.optJSONArray("likes");
            if (likes == null) { likes = new JSONArray(); m.put("likes", likes); }
            for (int i = 0; i < likes.length(); i++) {
                if (myPub().equals(likes.optString(i))) { toast("已经点过赞了"); return; }
            }
            likes.put(myPub());
            store.save();
            String authorPub = m.optString("authorPub");
            if (!authorPub.equals(myPub())) {
                JSONObject p = new JSONObject();
                p.put("type", "moment-like");
                p.put("momentId", m.optString("id"));
                new Thread(() -> Signaling.sendPayload(this, authorPub, p)).start();
            }
            showMain();
        } catch (Exception ignored) {}
    }

    void promptCommentMoment(JSONObject m) {
        EditText input = glassInput("写评论…", false);
        new AlertDialog.Builder(this)
                .setTitle("评论动态")
                .setView(input)
                .setPositiveButton("发送", (d, w) -> {
                    String text = input.getText().toString().trim();
                    if (text.isEmpty()) return;
                    try {
                        JSONArray comments = m.optJSONArray("comments");
                        if (comments == null) { comments = new JSONArray(); m.put("comments", comments); }
                        JSONObject c = new JSONObject();
                        c.put("name", myName());
                        c.put("pub", myPub());
                        c.put("body", text);
                        c.put("ts", System.currentTimeMillis());
                        comments.put(c);
                        store.save();
                        String authorPub = m.optString("authorPub");
                        if (!authorPub.equals(myPub())) {
                            JSONObject p = new JSONObject();
                            p.put("type", "moment-comment");
                            p.put("momentId", m.optString("id"));
                            p.put("body", text);
                            new Thread(() -> Signaling.sendPayload(this, authorPub, p)).start();
                        }
                        showMain();
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("取消", null)
                .show();
    }

    JSONObject findMoment(String id) {
        JSONArray a = store.moments();
        for (int i = 0; i < a.length(); i++) {
            JSONObject m = a.optJSONObject(i);
            if (m != null && id.equals(m.optString("id"))) return m;
        }
        return null;
    }



    // ---------- calls / notifications / chunks ----------

    void handleCallPayload(JSONObject p, String senderPub, String senderName) {
        String type = p.optString("type");
        if ("call-invite".equals(type)) {
            long ts = p.optLong("_bundleTs", p.optLong("ts", System.currentTimeMillis()));
            if (System.currentTimeMillis() - ts > 60000) return; // stale invite
            if (CallManager.isBusy()) {
                JSONObject busy = new JSONObject();
                try {
                    busy.put("type", "call-busy");
                    busy.put("callId", p.optString("callId"));
                } catch (Exception ignored) {}
                new Thread(() -> Signaling.sendPayload(this, senderPub, busy)).start();
                return;
            }
            ensureContact(senderName, senderPub);
            Intent intent = CallManager.incomingIntent(this, senderPub, senderName,
                    p.optBoolean("video"), p.optString("callId"), p.optString("sdp"));
            if (RelayService.appInForeground) {
                startActivity(intent);
            } else {
                postCallNotification(senderName, p.optBoolean("video"), intent);
                try { startActivity(intent); } catch (Exception ignored) {}
            }
            return;
        }
        CallManager.dispatch(p, senderPub, senderName);
    }

    void postNotification(String title, String body) {
        postNotification(title, body, null);
    }

    void postNotification(String title, String body, String msgId) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel(
                        "messages", "新消息", NotificationManager.IMPORTANCE_HIGH));
            }
            Intent intent = new Intent(this, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(this, 100, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = android.os.Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, "messages")
                    : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setContentTitle(title)
                    .setContentText(body == null ? "" : body)
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .setVisibility(Notification.VISIBILITY_PRIVATE);
            nm.notify(msgId == null ? (int) (System.currentTimeMillis() % 100000)
                    : msgId.hashCode(), b.build());
        } catch (Exception ignored) {}
    }

    void postCallNotification(String name, boolean video, Intent callIntent) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(
                        "calls", "来电", NotificationManager.IMPORTANCE_HIGH);
                ch.setSound(android.media.RingtoneManager.getDefaultUri(
                        android.media.RingtoneManager.TYPE_RINGTONE), null);
                ch.enableVibration(true);
                nm.createNotificationChannel(ch);
            }
            callIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(this, 200, callIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = android.os.Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, "calls")
                    : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.sym_call_incoming)
                    .setContentTitle(name + (video ? " 视频来电" : " 语音来电"))
                    .setContentText("雄聊加密通话")
                    .setCategory(Notification.CATEGORY_CALL)
                    .setOngoing(true)
                    .setAutoCancel(true)
                    .setFullScreenIntent(pi, true)
                    .setContentIntent(pi);
            nm.notify(200, b.build());
        } catch (Exception ignored) {}
    }

    void handleFileChunk(JSONObject p) {
        try {
            String msgId = p.optString("msgId");
            int index = p.optInt("index");
            int total = p.optInt("total");
            JSONObject partial = chunkBuffer.get(msgId);
            if (partial == null) {
                partial = new JSONObject();
                partial.put("total", total);
                partial.put("chunks", new JSONObject());
                chunkBuffer.put(msgId, partial);
            }
            partial.optJSONObject("chunks").put(String.valueOf(index), p.optString("dataB64"));
            JSONObject m = store.findMessage(msgId);
            int received = partial.optJSONObject("chunks").length();
            if (m != null) {
                m.put("progress", "接收中 " + received + "/" + total);
                store.save();
                if (m.optString("chatId").equals(currentChatId)) showChat(currentChatId);
            }
            if (received >= total) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                for (int i = 0; i < total; i++) {
                    out.write(Crypto.unb64(partial.optJSONObject("chunks").optString(String.valueOf(i))));
                }
                chunkBuffer.remove(msgId);
                if (m != null) {
                    m.put("mediaId", store.putMedia(out.toByteArray()));
                    m.put("fileSize", out.size());
                    m.remove("progress");
                    store.save();
                    refresh();
                }
            }
        } catch (Exception ignored) {}
    }

    // ---------- location / contact card / scheduled ----------

    void sendLocation(JSONObject chat) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            new AlertDialog.Builder(this)
                    .setTitle("允许定位？")
                    .setMessage("雄聊需要定位权限才能发送你当前的位置。不允许可以手动输入地点。")
                    .setPositiveButton("允许", (d, w) ->
                            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION_PERM))
                    .setNegativeButton("手动输入", (d, w) -> promptManualLocation(chat))
                    .show();
            return;
        }
        try {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            Location loc = null;
            if (lm != null) {
                loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (loc == null) loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            }
            if (loc != null) {
                JSONObject m = newMessage(chat, "location", "", true);
                m.put("lat", loc.getLatitude());
                m.put("lng", loc.getLongitude());
                m.put("address", String.format(Locale.US, "%.6f, %.6f",
                        loc.getLatitude(), loc.getLongitude()));
                addMessage(chat, m);
                dispatch(chat, m);
                refresh();
                return;
            }
            toast("暂时拿不到定位，手动输入坐标");
            promptManualLocation(chat);
        } catch (Exception e) {
            promptManualLocation(chat);
        }
    }

    void promptManualLocation(JSONObject chat) {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText input = glassInput("坐标或地点名称（例如 39.9042,116.4074 或 天安门）", false);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("发送位置")
                .setView(box)
                .setPositiveButton("发送", (d, w) -> {
                    String text = input.getText().toString().trim();
                    if (text.isEmpty()) return;
                    try {
                        JSONObject m = newMessage(chat, "location", "", true);
                        String[] parts = text.split(",");
                        if (parts.length == 2) {
                            try {
                                m.put("lat", Double.parseDouble(parts[0].trim()));
                                m.put("lng", Double.parseDouble(parts[1].trim()));
                            } catch (Exception ignored) {}
                        }
                        m.put("address", text);
                        addMessage(chat, m);
                        dispatch(chat, m);
                        refresh();
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void promptSendContactCard(JSONObject chat) {
        JSONArray contacts = store.contacts();
        if (contacts.length() == 0) { toast("还没有联系人"); return; }
        String[] names = new String[contacts.length()];
        for (int i = 0; i < contacts.length(); i++) {
            names[i] = contacts.optJSONObject(i).optString("name");
        }
        new AlertDialog.Builder(this)
                .setTitle("发送联系人名片")
                .setItems(names, (d, which) -> {
                    JSONObject c = contacts.optJSONObject(which);
                    try {
                        JSONObject m = newMessage(chat, "contact", "", true);
                        m.put("cardName", c.optString("name"));
                        m.put("cardPub", c.optString("pub"));
                        addMessage(chat, m);
                        dispatch(chat, m);
                        refresh();
                    } catch (Exception ignored) {}
                })
                .show();
    }

    void promptScheduled(JSONObject chat) {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText text = glassInput("定时发送的内容", false);
        text.setMinLines(2);
        box.addView(text);
        box.addView(spacer(8));
        EditText minutes = glassInput("几分钟后发送（例如 10）", false);
        minutes.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(minutes);
        new AlertDialog.Builder(this)
                .setTitle("定时发送")
                .setView(box)
                .setPositiveButton("设定", (d, w) -> {
                    String body = text.getText().toString().trim();
                    int mins;
                    try { mins = Integer.parseInt(minutes.getText().toString().trim()); }
                    catch (Exception e) { mins = 0; }
                    if (body.isEmpty() || mins <= 0) { toast("内容和分钟数不能为空"); return; }
                    try {
                        JSONObject m = newMessage(chat, "text", body, true);
                        long at = System.currentTimeMillis() + mins * 60 * 1000L;
                        m.put("scheduledAt", at);
                        m.put("status", "scheduled");
                        addMessage(chat, m);
                        JSONObject item = new JSONObject();
                        item.put("msgId", m.optString("id"));
                        item.put("chatId", chat.optString("id"));
                        item.put("at", at);
                        store.scheduled().put(item);
                        store.save();
                        toast("将在 " + mins + " 分钟后发送（保持雄聊后台运行）");
                        refresh();
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- discovery search / account management ----------

    void promptSearchAccount() {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        box.addView(tv("输入对方的 @用户名、手机号、邮箱或账号用户名。对方需要开启被找到。找到后请核对指纹，防止冒充。", 13, MUTED, false));
        box.addView(spacer(8));
        EditText input = glassInput("手机号 / 邮箱 / 用户名", false);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("按账号找人")
                .setView(box)
                .setPositiveButton("搜索", (d, w) -> {
                    String raw = input.getText().toString().trim();
                    if (raw.startsWith("@")) {
                        Extras.searchHandle(this, raw);
                        return;
                    }
                    boolean isEmail = raw.contains("@");
                    boolean isPhone = raw.replaceAll("[^0-9+]", "").length() >= 11;
                    if (!isEmail && !isPhone) {
                        // Bare text is an @username (1-40 chars, e.g. "1"),
                        // not an account username with stricter rules.
                        Extras.searchHandle(this, raw);
                        return;
                    }
                    String type = isEmail ? "email" : "phone";
                    searchAccount(type, Account.normalize(type, raw));
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void searchAccount(String type, String accountId) {
        String err = Account.validate(type, accountId);
        if (err != null) { toast(err); return; }
        AlertDialog searching = new AlertDialog.Builder(this)
                .setTitle("正在搜索")
                .setMessage("正在中继上查找 " + accountId + "，最多约 12 秒。\n连不上时开 VPN 再试。")
                .setCancelable(true).show();
        new Thread(() -> {
            // Try canonical id plus phone variants (with/without +86) so a
            // card published under any form is found.
            java.util.LinkedHashSet<String> variants = new java.util.LinkedHashSet<>();
            variants.add(accountId);
            if ("phone".equals(type)) {
                String d = accountId.replaceAll("[^0-9]", "");
                variants.add("+" + d);
                if (d.startsWith("86") && d.length() == 13) variants.add("+86" + d.substring(2));
                if (d.length() == 11) variants.add("+86" + d);
            }
            final java.util.concurrent.atomic.AtomicReference<JSONObject> foundRef =
                    new java.util.concurrent.atomic.AtomicReference<>(null);
            java.util.List<Thread> ts = new ArrayList<>();
            for (String variant : variants) {
                final String v = variant;
                Thread t1 = new Thread(() -> {
                    try {
                        String hash = Account.accountHash(type, v);
                        java.util.List<String> contents = Nostr.fetchByDTag(
                                Nostr.DEFAULT_RELAYS, 30078, "xl-discovery-" + hash, 8000);
                        for (String content : contents) {
                            JSONObject c = new JSONObject(content);
                            if (Account.verifyDiscoveryCard(c, type, v)) {
                                foundRef.compareAndSet(null, c); return;
                            }
                        }
                    } catch (Throwable ignored) {}
                });
                Thread t2 = new Thread(() -> {
                    try {
                        String blobStr = fetchFromRelays(Account.discoveryTopic(type, v), "xl-discovery");
                        if (blobStr != null) {
                            JSONObject c = new JSONObject(blobStr);
                            if (Account.verifyDiscoveryCard(c, type, v)) foundRef.compareAndSet(null, c);
                        }
                    } catch (Throwable ignored) {}
                });
                t1.setDaemon(true); t2.setDaemon(true);
                ts.add(t1); ts.add(t2); t1.start(); t2.start();
            }
            long deadline = System.currentTimeMillis() + 12000;
            for (Thread t : ts) {
                if (foundRef.get() != null) break;
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) break;
                try { t.join(Math.min(left, 1000)); } catch (Exception ignored) {}
            }
            final JSONObject found = foundRef.get();
            ui.post(() -> {
                try { searching.dismiss(); } catch (Exception ignored) {}
                if (found == null) {
                    boolean relayDown = RelayService.lastRelayOkAt == 0
                            || RelayService.lastRelayFailAt > RelayService.lastRelayOkAt;
                    new AlertDialog.Builder(this)
                            .setTitle("没找到这个账号")
                            .setMessage(relayDown
                                    ? "中继好像连不上，所以查不到。\n\n请开 VPN 后再搜一次；也可以让对方发邀请码给你添加。"
                                    : "可能原因：\n1. 对方还没注册雄聊\n2. 对方关闭了「允许别人通过账号找到我」\n3. 号码写错了（试试带 +86）\n\n也可以让对方发邀请码给你添加，最稳。")
                            .setPositiveButton("知道了", null)
                            .setNegativeButton("用邀请码添加", (d, w) -> promptAddContact())
                            .show();
                    return;
                }
                String pub = found.optString("pub");
                if (pub.equals(myPub())) { toast("这是你自己"); return; }
                new AlertDialog.Builder(this)
                        .setTitle("找到用户")
                        .setMessage(found.optString("name") + "\n账号：" + accountId
                                + "\n指纹：\n" + Crypto.fingerprint(pub)
                                + "\n\n账号绑定是自签名的，请通过可信渠道核对指纹，防止冒充。")
                        .setPositiveButton("添加好友", (d, w) -> {
                            ensureContact(found.optString("name", "雄聊用户"), pub);
                            sendFriendRequest(pub, found.optString("name", "雄聊用户"));
                            JSONObject chat = createDmChat(pub, found.optString("name", "雄聊用户"));
                            toast("已添加 " + found.optString("name") + "，好友请求已发出");
                            openChat(chat.optString("id"));
                        })
                        .setNegativeButton("取消", null)
                        .show();
            });
        }).start();
    }

    Switch toggleDiscoverable() {
        Switch sw = new Switch(this);
        sw.setChecked(store.settings().optBoolean("discoverable", false));
        sw.setOnCheckedChangeListener((button, checked) -> {
            try { store.settings().put("discoverable", checked); } catch (Exception ignored) {}
            store.save();
            JSONObject id = store.identity();
            String type = id == null ? "" : id.optString("accountType", "");
            String accountId = id == null ? "" : id.optString("accountId", "");
            if (checked && !type.isEmpty()) {
                new Thread(() -> {
                    try {
                        JSONObject card = Account.makeDiscoveryCard(myName(), myPub(), type, accountId, myPriv(), myAvatarB64());
                        store.accountBlobs().put("discovery", card.toString());
                        store.save();
                        publishToRelays(Account.discoveryTopic(type, accountId), card.toString());
                        Nostr.publish(Nostr.DEFAULT_RELAYS, Account.discoverySeed(type, accountId),
                                30078, "xl-discovery-" + Account.accountHash(type, accountId),
                                card.toString(), 8000);
                    } catch (Exception ignored) {}
                }).start();
                toast("已开启：别人可以通过账号找到你");
            } else if (!checked) {
                try { store.accountBlobs().remove("discovery"); } catch (Exception ignored) {}
                store.save();
                toast("已关闭被找到（已发布的名片会随中继过期）");
            }
        });
        return sw;
    }

    void promptBindAccount() {
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        box.addView(tv("绑定后可以用账号+密码在其他手机登录。没有验证码，密码只在你手机上加密身份。", 13, MUTED, false));
        box.addView(spacer(8));
        EditText account = glassInput("手机号 / 邮箱 / 用户名", false);
        box.addView(account);
        box.addView(spacer(8));
        EditText pass = glassInput("设置密码（至少 8 位）", true);
        box.addView(pass);
        box.addView(spacer(8));
        EditText pass2 = glassInput("再输入一次密码", true);
        box.addView(pass2);
        new AlertDialog.Builder(this)
                .setTitle("绑定账号")
                .setView(box)
                .setPositiveButton("绑定", (d, w) -> {
                    String raw = account.getText().toString().trim();
                    String type = raw.contains("@") ? "email"
                            : raw.replaceAll("[^0-9+]", "").length() >= 11 ? "phone" : "username";
                    String accountId = Account.normalize(type, raw);
                    String err = Account.validate(type, accountId);
                    if (err != null) { toast(err); return; }
                    String password = pass.getText().toString();
                    if (password.length() < 8) { toast("密码至少 8 位"); return; }
                    if (!password.equals(pass2.getText().toString())) { toast("两次密码不一致"); return; }
                    try {
                        store.identity().put("accountType", type);
                        store.identity().put("accountId", accountId);
                        store.settings().put("discoverable", true);
                        store.save();
                    } catch (Exception ignored) {}
                    String recoveryCode = Account.generateRecoveryCode();
                    vaultSaveAccountPassword(type, accountId, password, recoveryCode);
                    publishAccountBlobs(type, accountId, password, recoveryCode, null, null, true);
                    toast("账号已绑定");
                    showMain();
                    showRecoveryCodeDialog(recoveryCode, true, null);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void promptChangePassword() {
        JSONObject id = store.identity();
        String type = id == null ? "" : id.optString("accountType", "");
        String accountId = id == null ? "" : id.optString("accountId", "");
        if (type.isEmpty()) { toast("还没有绑定账号，先在设置里绑定"); return; }
        LinearLayout box = col();
        pad(box, 20, 8, 20, 4);
        EditText newPass = glassInput("新密码（至少 8 位）", true);
        box.addView(newPass);
        box.addView(spacer(8));
        EditText newPass2 = glassInput("再输入一次新密码", true);
        box.addView(newPass2);
        new AlertDialog.Builder(this)
                .setTitle("修改账号密码")
                .setMessage("账号：" + accountId + "\n改密后密码库自动更新，并生成新的恢复码（旧的作废）。")
                .setView(box)
                .setPositiveButton("修改", (d, w) -> {
                    String password = newPass.getText().toString();
                    if (password.length() < 8) { toast("密码至少 8 位"); return; }
                    if (!password.equals(newPass2.getText().toString())) { toast("两次密码不一致"); return; }
                    String recoveryCode = Account.generateRecoveryCode();
                    boolean discoverable = store.settings().optBoolean("discoverable", true);
                    vaultSaveAccountPassword(type, accountId, password, recoveryCode);
                    publishAccountBlobs(type, accountId, password, recoveryCode, null, null, discoverable);
                    toast("密码已修改，密码库已更新");
                    showRecoveryCodeDialog(recoveryCode, true, null);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void promptRegenerateRecovery() {
        JSONObject id = store.identity();
        String type = id == null ? "" : id.optString("accountType", "");
        String accountId = id == null ? "" : id.optString("accountId", "");
        if (type.isEmpty()) { toast("还没有绑定账号，先在设置里绑定"); return; }
        EditText pass = glassInput("当前账号密码", true);
        new AlertDialog.Builder(this)
                .setTitle("重新生成恢复码")
                .setMessage("需要输入当前密码。新的恢复码生成后，旧恢复码作废。")
                .setView(pass)
                .setPositiveButton("生成", (d, w) -> {
                    String password = pass.getText().toString();
                    if (password.length() < 8) { toast("密码至少 8 位"); return; }
                    String recoveryCode = Account.generateRecoveryCode();
                    boolean discoverable = store.settings().optBoolean("discoverable", true);
                    vaultSaveAccountPassword(type, accountId, password, recoveryCode);
                    publishAccountBlobs(type, accountId, password, recoveryCode, null, null, discoverable);
                    showRecoveryCodeDialog(recoveryCode, true, null);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- 指纹 / 手机密码登录 (device credential unlock) ----------

    boolean bioUnlockEnabled() {
        return store != null && store.settings() != null
                && store.settings().optBoolean("bioUnlockEnabled", false);
    }

    Switch toggleBioUnlock() {
        Switch sw = new Switch(this);
        sw.setChecked(bioUnlockEnabled());
        sw.setOnCheckedChangeListener((button, checked) -> {
            if (checked) {
                enableBioUnlock(() -> { sw.setChecked(bioUnlockEnabled()); });
                // Reflect real state after async prompt; reset for now.
                sw.setChecked(bioUnlockEnabled());
            } else {
                disableBioUnlock();
                toast("已关闭指纹/手机密码登录");
            }
        });
        return sw;
    }

    void maybeOfferBioUnlock() {
        try {
            if (bioUnlockEnabled()) return;
            if (store.settings().optBoolean("bioUnlockOffered", false)) return;
            if (BioUnlock.support(this) != BioUnlock.SUPPORT_OK) return;
            store.settings().put("bioUnlockOffered", true);
            store.save();
            new AlertDialog.Builder(this)
                    .setTitle("开启指纹 / 手机密码登录？")
                    .setMessage("以后打开雄聊，用指纹、面容或手机锁屏密码就能解锁，"
                            + "不用每次输账号密码。账号密码登录一直保留，随时能用。"
                            + "可以在设置里关闭。")
                    .setPositiveButton("开启", (d, w) -> enableBioUnlock(null))
                    .setNegativeButton("暂不", null).show();
        } catch (Throwable ignored) {}
    }

    void enableBioUnlock(Runnable after) {
        int support = BioUnlock.support(this);
        if (support != BioUnlock.SUPPORT_OK) {
            new AlertDialog.Builder(this)
                    .setTitle("还不能开启")
                    .setMessage(BioUnlock.supportExplanation(support))
                    .setPositiveButton("知道了", null).show();
            if (after != null) after.run();
            return;
        }
        if (!store.hasIdentity()) { toast("先登录账号，再开启"); return; }
        bioAuthenticate("开启指纹 / 手机密码登录",
                "验证一次是你本人，雄聊会把身份加密存入手机安全区",
                () -> {
                    try {
                        String blob = BioUnlock.encryptIdentity(store.identity());
                        store.settings().put("bioUnlockBlob", blob);
                        store.settings().put("bioUnlockEnabled", true);
                        store.save();
                        toast("已开启：以后用指纹或手机密码解锁雄聊");
                    } catch (Throwable t) {
                        slog("开启指纹登录失败：" + t);
                        toast("开启失败，请用账号密码登录，或稍后再试");
                    }
                    if (after != null) after.run();
                },
                () -> { if (after != null) after.run(); });
    }

    void disableBioUnlock() {
        try {
            store.settings().put("bioUnlockEnabled", false);
            store.settings().remove("bioUnlockBlob");
        } catch (Exception ignored) {}
        store.save();
        BioUnlock.deleteKey();
    }

    /** BiometricPrompt allowing fingerprint/face + device credential. */
    void bioAuthenticate(String title, String subtitle, Runnable onOk, Runnable onFail) {
        try {
            BiometricPrompt.Builder pb = new BiometricPrompt.Builder(this)
                    .setTitle(title).setSubtitle(subtitle);
            if (Build.VERSION.SDK_INT >= 30) {
                pb.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
            } else {
                pb.setNegativeButton("取消", getMainExecutor(), (d, w) -> {
                    if (onFail != null) onFail.run();
                });
            }
            BiometricPrompt prompt = pb.build();
            prompt.authenticate(new CancellationSignal(), getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override public void onAuthenticationSucceeded(
                                BiometricPrompt.AuthenticationResult result) {
                            if (onOk != null) onOk.run();
                        }
                        @Override public void onAuthenticationError(int code, CharSequence msg) {
                            if (code != 10 && code != 5 && code != 13) {
                                toast("验证失败：" + msg + "。也可以用账号密码登录。");
                            }
                            if (onFail != null) onFail.run();
                        }
                        @Override public void onAuthenticationFailed() {
                            toast("没认出来，再试一次，或用账号密码登录");
                        }
                    });
        } catch (Throwable t) {
            slog("生物识别提示失败：" + t);
            toast("这台手机暂时用不了指纹验证，请用账号密码登录");
            if (onFail != null) onFail.run();
        }
    }

    /** Login-screen / lock-screen entry: decrypt identity after auth. */
    void bioUnlockLogin() {
        String blob = store.settings().optString("bioUnlockBlob", "");
        if (blob.isEmpty()) { toast("还没开启指纹登录，请用账号密码登录"); return; }
        int support = BioUnlock.support(this);
        if (support != BioUnlock.SUPPORT_OK) {
            new AlertDialog.Builder(this)
                    .setTitle("指纹登录不可用")
                    .setMessage(BioUnlock.supportExplanation(support))
                    .setPositiveButton("用账号密码登录", (d, w) -> {
                        registerMode = false; showOnboarding();
                    })
                    .setNegativeButton("取消", null).show();
            return;
        }
        bioAuthenticate("解锁雄聊", "用指纹、面容或手机锁屏密码登录",
                () -> {
                    try {
                        JSONObject identity = BioUnlock.decryptIdentity(blob);
                        if (identity == null || identity.optString("pub", "").isEmpty()) {
                            throw new Exception("身份数据不完整");
                        }
                        store.root.put("identity", identity);
                        store.saveSync();
                        unlocked = true;
                        toast("欢迎回来 " + myName());
                        showMain();
                        slog("指纹/手机密码登录成功");
                        ui.postDelayed(() -> {
                            try { ensureBuiltInChats(); refresh(); } catch (Throwable ignored) {}
                            try { startTransports(); } catch (Throwable t) {
                                slog("传输启动失败：" + t);
                            }
                        }, 300);
                    } catch (Throwable t) {
                        slog("指纹登录解密失败：" + t);
                        if (BioUnlock.isInvalidated(t)) {
                            disableBioUnlock();
                            new AlertDialog.Builder(this)
                                    .setTitle("指纹已变更")
                                    .setMessage("手机的指纹/锁屏设置变过，旧的指纹登录已失效。"
                                            + "请先用账号密码登录，再到设置里重新开启指纹登录。")
                                    .setPositiveButton("用账号密码登录", (d, w) -> {
                                        registerMode = false; showOnboarding();
                                    }).show();
                        } else {
                            toast("指纹登录失败，请用账号密码登录");
                        }
                    }
                }, null);
    }

    /** Cold-start lock when bio unlock is enabled. Password fallback kept. */
    void showBioLock() {
        LinearLayout root = col();
        root.setBackground(backdropDrawable());
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        pad(root, 32, 80, 32, 32);
        root.addView(appIconView(76));
        root.addView(spacer(18));
        TextView t = tv("雄聊已锁定", 23, TEXT, true);
        t.setGravity(Gravity.CENTER);
        root.addView(t);
        root.addView(spacer(8));
        TextView s = tv("用指纹、面容或手机锁屏密码解锁", 14, MUTED, false);
        s.setGravity(Gravity.CENTER);
        root.addView(s);
        root.addView(spacer(28));
        Button unlockBtn = goldBtn("指纹 / 手机密码解锁");
        unlockBtn.setTextSize(16);
        pad(unlockBtn, 20, 13, 20, 13);
        unlockBtn.setOnClickListener(v -> bioUnlockLogin());
        root.addView(unlockBtn);
        root.addView(spacer(12));
        Button pwdBtn = ghostBtn("用账号密码登录");
        pwdBtn.setOnClickListener(v -> { registerMode = false; showOnboarding(); });
        root.addView(pwdBtn);
        setScreen(root);
        // Pop the system prompt right away for one-tap entry.
        ui.postDelayed(this::bioUnlockLogin, 350);
    }

    void promptLogout() {
        new AlertDialog.Builder(this)
                .setTitle("退出登录")
                .setMessage("本机聊天数据和密码库会保留。重新登录同一账号即可回来；已开启指纹登录的话，退出后也能用指纹/手机密码回来。免注册身份退出后需要备份码恢复，请确认已保存。")
                .setPositiveButton("退出", (d, w) -> {
                    try {
                        store.root.put("identity", JSONObject.NULL);
                    } catch (Exception ignored) {}
                    store.save();
                    unlocked = false;
                    currentChatId = null;
                    vaultUnlockedUntil = 0;
                    RelayService.stop(this);
                    registerMode = false;
                    showOnboarding();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void promptAccent() {
        String[] labels = {"金色（大雄）", "亮蓝", "翡翠绿", "紫色", "粉色"};
        String[] keys = {"gold", "blue", "green", "purple", "pink"};
        new AlertDialog.Builder(this)
                .setTitle("主题色")
                .setItems(labels, (d, which) -> {
                    try { store.settings().put("accent", keys[which]); } catch (Exception ignored) {}
                    store.save();
                    applyTheme();
                    showMain();
                })
                .show();
    }

    void promptFontScale() {
        String[] labels = {"小", "标准", "大", "特大"};
        double[] scales = {0.9, 1.0, 1.15, 1.3};
        new AlertDialog.Builder(this)
                .setTitle("字体大小")
                .setItems(labels, (d, which) -> {
                    try { store.settings().put("fontScale", scales[which]); } catch (Exception ignored) {}
                    store.save();
                    showMain();
                })
                .show();
    }

    void promptFolder(JSONObject chat) {
        String[] labels = {"全部", "私聊", "群聊", "频道", "归档"};
        String[] keys = {"all", "dm", "group", "channel", "archived"};
        new AlertDialog.Builder(this)
                .setTitle("移动到文件夹")
                .setItems(labels, (d, which) -> {
                    try {
                        chat.put("folder", keys[which]);
                        chat.put("archived", "archived".equals(keys[which]));
                    } catch (Exception ignored) {}
                    store.save();
                    folderFilter = keys[which];
                    showMain();
                })
                .show();
    }

    // ---------- group member management + key rotation ----------

    void promptGroupMembers(JSONObject chat) {
        JSONArray members = chat.optJSONArray("members");
        if (members == null) { toast("没有成员信息"); return; }
        boolean owner = myPub().equals(chat.optString("ownerPub", ""));
        java.util.List<String> pubs = new ArrayList<>();
        java.util.List<String> labels = new ArrayList<>();
        for (int i = 0; i < members.length(); i++) {
            String pub = members.optString(i);
            JSONObject c = store.findContact(pub);
            String name = pub.equals(myPub()) ? myName() + "（我）"
                    : c == null ? "成员 " + Crypto.fingerprint(pub).substring(0, 8) : c.optString("name");
            if (pub.equals(chat.optString("ownerPub"))) name += " · 群主";
            pubs.add(pub);
            labels.add(name);
        }
        new AlertDialog.Builder(this)
                .setTitle(chat.optString("title") + " · " + pubs.size() + " 位成员")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    String pub = pubs.get(which);
                    if (pub.equals(myPub())) return;
                    if (!owner) { toast("只有群主可以移除成员"); return; }
                    new AlertDialog.Builder(this)
                            .setTitle("移除成员")
                            .setMessage("移除后会更换群密钥，剩余成员收到新密钥，被移除的人读不到之后的消息。")
                            .setPositiveButton("移除并换密钥", (dd, ww) -> removeGroupMember(chat, pub))
                            .setNegativeButton("取消", null)
                            .show();
                })
                .setPositiveButton("复制邀请码", (d, w) -> copyText("邀请码", groupInviteCode(chat)))
                .setNegativeButton("关闭", null)
                .show();
    }

    void removeGroupMember(JSONObject chat, String removePub) {
        try {
            JSONArray members = chat.optJSONArray("members");
            JSONArray remaining = new JSONArray();
            java.util.List<String> remainingPubs = new ArrayList<>();
            for (int i = 0; i < members.length(); i++) {
                String pub = members.optString(i);
                if (!pub.equals(removePub)) {
                    remaining.put(pub);
                    remainingPubs.add(pub);
                }
            }
            String newKey = Crypto.b64(Crypto.newGroupKey());
            chat.put("members", remaining);
            chat.put("groupKey", newKey);
            store.save();
            JSONObject p = new JSONObject();
            p.put("type", "group-rekey");
            p.put("chatId", chat.optString("id"));
            p.put("groupKey", newKey);
            p.put("members", remaining);
            new Thread(() -> {
                for (String pub : remainingPubs) {
                    if (!pub.equals(myPub())) Signaling.sendPayload(this, pub, p);
                }
            }).start();
            toast("成员已移除，群密钥已更换");
            refresh();
        } catch (Exception e) {
            toast("移除失败");
        }
    }



    // ---------- large files: relay chunks + LAN P2P ----------

    void dispatchLargeFile(JSONObject chat, JSONObject m) {
        String type = chat.optString("type");
        if ("saved".equals(type) || "bot".equals(type)) {
            setStatus(m, "sent");
            return;
        }
        new Thread(() -> {
            boolean ok = false;
            String mode = "relay";
            try {
                int total = m.optInt("totalChunks");
                // 1) Direct P2P first when DM peer is on LAN (both online):
                //    streaming TCP, limited only by storage.
                if ("dm".equals(type) && store.settings().optBoolean("lanEnabled", true)) {
                    JSONObject contact = store.findContact(chat.optString("peerPub"));
                    String ip = contact == null ? "" : contact.optString("lanIp", "");
                    if (!ip.isEmpty()) {
                        ui.post(() -> {
                            try { m.put("progress", "局域网直连发送中…"); } catch (Exception ignored) {}
                            store.save();
                            refresh();
                        });
                        ok = FileTransfer.lanSendFile(this, ip, myPub(), myName(), myPriv(),
                                chat.optString("peerPub"), m.optString("id"),
                                m.optString("fileName"), m.optLong("fileSize"), total,
                                m.optString("sha256"), m.optString("kind", "file"), (done, t) -> ui.post(() -> {
                                    try {
                                        m.put("sentChunks", done);
                                        m.put("progress", "直连发送 " + done + "/" + t);
                                    } catch (Exception ignored) {}
                                    store.save();
                                    if (chat.optString("id").equals(currentChatId)) showChat(currentChatId);
                                }));
                        if (ok) mode = "lan";
                    }
                }
                // 2) Offline relay mode: encrypted chunks, resumable via ACK bitmap.
                if (!ok) {
                    if (m.optLong("fileSize") > FileTransfer.RELAY_MAX_BYTES) {
                        ui.post(() -> toast("文件超过 2GB，中继模式不支持，请用同一 Wi-Fi 直连发送"));
                        setStatus(m, "failed");
                        return;
                    }
                    JSONObject meta = new JSONObject();
                    meta.put("type", "file-meta");
                    meta.put("msgId", m.optString("id"));
                    meta.put("chatId", chat.optString("id"));
                    meta.put("chatType", type);
                    meta.put("kind", m.optString("kind", "file"));
                    if (m.optBoolean("viewOnce")) meta.put("viewOnce", true);
                    meta.put("durationSec", m.optInt("durationSec"));
                    byte[] thumbBytes = store.getMedia(m.optString("thumbMediaId"));
                    if (thumbBytes != null && thumbBytes.length <= 120 * 1024) {
                        meta.put("thumbB64", Crypto.b64(thumbBytes));
                    }
                    meta.put("fileName", m.optString("fileName"));
                    meta.put("fileSize", m.optLong("fileSize"));
                    meta.put("total", total);
                    meta.put("sha256", m.optString("sha256"));
                    meta.put("ts", m.optLong("ts"));
                    sendPayloadToChat(chat, meta);
                    String ackBitmap = m.optString("ackBitmap", "");
                    int sent = 0;
                    for (int i = 0; i < total; i++) {
                        if (FileTransfer.ackHas(ackBitmap, i)) { sent++; continue; }
                        byte[] chunk = FileTransfer.readChunk(this, m.optString("id"), i);
                        if (chunk == null) break;
                        JSONObject p = new JSONObject();
                        p.put("type", "file-chunk2");
                        p.put("msgId", m.optString("id"));
                        p.put("chatId", chat.optString("id"));
                        p.put("chatType", type);
                        p.put("index", i);
                        p.put("total", total);
                        p.put("chunkSha256", FileTransfer.sha256Hex(chunk));
                        p.put("dataB64", Crypto.b64(chunk));
                        if (!sendPayloadToChat(chat, p)) {
                            break; // interrupted: resume later from sentChunks/ACK
                        }
                        sent++;
                        final int doneCount = sent;
                        ui.post(() -> {
                            try {
                                m.put("sentChunks", doneCount);
                                m.put("progress", "中继发送 " + doneCount + "/" + total
                                        + "（公共中继限速，大文件较慢）");
                            } catch (Exception ignored) {}
                            store.save();
                            if (chat.optString("id").equals(currentChatId)) showChat(currentChatId);
                        });
                    }
                    ok = sent >= total;
                }
            } catch (Exception ignored) {}
            final boolean delivered = ok;
            final String usedMode = mode;
            ui.post(() -> {
                if (delivered) {
                    try { m.remove("progress"); } catch (Exception ignored) {}
                    setStatus(m, "sent");
                    if ("lan".equals(usedMode)) toast("文件直连发送成功");
                } else {
                    setStatus(m, "failed");
                    toast("文件发送中断，可点“继续发送”断点续传");
                }
                if (chat.optString("id").equals(currentChatId)) showChat(currentChatId);
            });
        }).start();
    }

    void handleLargeChunk(JSONObject p, String senderPub) {
        try {
            String msgId = p.optString("msgId");
            int index = p.optInt("index");
            int total = p.optInt("total");
            byte[] plain = Crypto.unb64(p.optString("dataB64"));
            boolean written = FileTransfer.writeChunk(this, msgId, index, plain,
                    p.optString("chunkSha256"));
            JSONObject m = store.findMessage(msgId);
            int received = FileTransfer.countChunks(this, msgId, total);
            if (m != null) {
                if (received >= total) {
                    File assembled = FileTransfer.assemble(this, msgId, total,
                            m.optString("fileName"), m.optString("sha256"));
                    if (assembled != null) m.remove("progress");
                    else m.put("progress", "校验失败，等待重传");
                } else {
                    m.put("progress", "接收中 " + received + "/" + total);
                }
                store.save();
                if (m.optString("chatId").equals(currentChatId)) showChat(currentChatId);
            }
            // ACK bitmap every 10 chunks and on completion (resumable upload)
            if (written && (received % 10 == 0 || received >= total)) {
                JSONObject ack = new JSONObject();
                ack.put("type", "file-ack");
                ack.put("msgId", msgId);
                ack.put("received", received);
                ack.put("bitmap", FileTransfer.ackBitmap(this, msgId, total));
                new Thread(() -> Signaling.sendPayload(this, senderPub, ack)).start();
            }
        } catch (Exception ignored) {}
    }


}
