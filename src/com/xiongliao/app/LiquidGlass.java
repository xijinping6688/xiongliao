package com.xiongliao.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;

/**
 * 液态玻璃 (liquid glass) rendering shared by every screen.
 *
 * True backdrop blur is not available for arbitrary views (RenderEffect
 * blurs a view's own content, not what is behind it), so the frosted look
 * is built from layered translucency over a colorful glow backdrop:
 * tinted gradient base, diagonal sheen, specular top rim, bottom inner
 * glow and a hairline border. Works identically pre/post API 31.
 */
public final class LiquidGlass {
    private LiquidGlass() {}

    /** Press feedback: gentle scale-down + spring back. Returns false so
     *  the view's own click/long-click handling still runs. */
    public static void pressAnim(View v) {
        if (v == null) return;
        v.setOnTouchListener((view, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(0.965f).scaleY(0.965f)
                            .setDuration(90).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f)
                            .setDuration(160).start();
                    break;
            }
            return false;
        });
    }

    /** Screen enter transition: fade + slight rise. */
    public static void enterAnim(View v) {
        if (v == null) return;
        v.setAlpha(1f); // never risk an invisible screen if animation is suppressed
        v.setTranslationY(10f);
        v.animate().translationY(0f).setDuration(180)
                .withEndAction(() -> { v.setAlpha(1f); v.setTranslationY(0f); }).start();
    }

    /** Frosted glass panel/bubble/button background. */
    public static class GlassDrawable extends Drawable {
        private final float radiusPx;
        private final float[] cornerRadii; // nullable, 8 values
        private final int topColor;
        private final int midColor;
        private final int bottomColor;
        private final int strokeColor;
        private final float sheen; // 0..1
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int alpha = 255;

        public GlassDrawable(float radiusPx, int top, int mid, int bottom,
                             int stroke, float sheen) {
            this.radiusPx = radiusPx;
            this.cornerRadii = null;
            this.topColor = top;
            this.midColor = mid;
            this.bottomColor = bottom;
            this.strokeColor = stroke;
            this.sheen = sheen;
        }

        public GlassDrawable(float[] cornerRadii, int top, int mid, int bottom,
                             int stroke, float sheen) {
            this.radiusPx = 0;
            this.cornerRadii = cornerRadii;
            this.topColor = top;
            this.midColor = mid;
            this.bottomColor = bottom;
            this.strokeColor = stroke;
            this.sheen = sheen;
        }

        private Path pathFor(RectF rect) {
            Path p = new Path();
            if (cornerRadii != null) {
                p.addRoundRect(rect, cornerRadii, Path.Direction.CW);
            } else {
                float r = Math.min(radiusPx,
                        Math.min(rect.width(), rect.height()) / 2f);
                p.addRoundRect(rect, r, r, Path.Direction.CW);
            }
            return p;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            RectF rect = new RectF(b);
            rect.inset(0.75f, 0.75f);
            Path clip = pathFor(rect);

            // Layered tinted gradient base (diagonal, liquid feel).
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(rect.left, rect.top,
                    rect.right, rect.bottom,
                    new int[]{topColor, midColor, bottomColor},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            paint.setAlpha(alpha);
            canvas.drawPath(clip, paint);

            canvas.save();
            canvas.clipPath(clip);

            // Diagonal sheen sweeping from top-left.
            if (sheen > 0f) {
                int a = (int) (34 * sheen);
                paint.setShader(new LinearGradient(rect.left, rect.top,
                        rect.left + rect.width() * 0.9f,
                        rect.top + rect.height(),
                        new int[]{Color.argb(a, 255, 255, 255),
                                Color.argb(a / 3, 255, 255, 255),
                                Color.argb(0, 255, 255, 255)},
                        new float[]{0f, 0.35f, 0.7f}, Shader.TileMode.CLAMP));
                paint.setAlpha(alpha);
                canvas.drawRect(rect, paint);
            }

            // Specular highlight band along the top edge.
            float bandH = Math.max(6f, rect.height() * 0.38f);
            paint.setShader(new LinearGradient(rect.left, rect.top,
                    rect.left, rect.top + bandH,
                    Color.argb((int) (46 * Math.max(sheen, 0.35f)), 255, 255, 255),
                    Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP));
            paint.setAlpha(alpha);
            canvas.drawRect(rect.left, rect.top, rect.right, rect.top + bandH, paint);

            // Bottom inner glow (light refracting through the glass edge).
            float glowH = Math.max(4f, rect.height() * 0.30f);
            paint.setShader(new LinearGradient(rect.left, rect.bottom - glowH,
                    rect.left, rect.bottom,
                    Color.argb(0, 255, 255, 255),
                    Color.argb(20, 190, 225, 255), Shader.TileMode.CLAMP));
            paint.setAlpha(alpha);
            canvas.drawRect(rect.left, rect.bottom - glowH, rect.right, rect.bottom, paint);

            canvas.restore();

            // Hairline border + bright top rim light.
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.1f);
            paint.setColor(strokeColor);
            paint.setAlpha(alpha);
            canvas.drawPath(clip, paint);

            float r = cornerRadii != null ? cornerRadii[0]
                    : Math.min(radiusPx, Math.min(rect.width(), rect.height()) / 2f);
            float inset = Math.min(r * 0.95f, rect.width() * 0.22f);
            if (rect.width() > inset * 2 + 8) {
                paint.setStrokeWidth(1.6f);
                paint.setColor(Color.argb(120, 255, 255, 255));
                paint.setAlpha(alpha);
                paint.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawLine(rect.left + inset, rect.top + 1.4f,
                        rect.right - inset, rect.top + 1.4f, paint);
                paint.setStrokeCap(Paint.Cap.BUTT);
            }
            paint.setStyle(Paint.Style.FILL);
        }

        @Override public void setAlpha(int a) { alpha = a; invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Colorful glow backdrop so glass translucency reads everywhere. */
    public static class BackdropDrawable extends Drawable {
        private final int accent;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public BackdropDrawable(int accent) { this.accent = accent; }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width(), h = b.height();
            if (w <= 0 || h <= 0) return;
            paint.setStyle(Paint.Style.FILL);
            // Restrained premium backdrop: deep navy, one cool glow,
            // one faint warm accent. No rainbow.
            paint.setShader(new LinearGradient(b.left, b.top,
                    b.left + w * 0.25f, b.bottom,
                    new int[]{0xFF0A1226, 0xFF0D1B3A, 0xFF0A1730, 0xFF070F22},
                    new float[]{0f, 0.38f, 0.72f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(b, paint);
            glow(canvas, b.left + w * 0.88f, b.top + h * 0.04f, w * 0.72f,
                    withAlpha(accent, 0x26));
            glow(canvas, b.left + w * 0.02f, b.top + h * 0.26f, w * 0.85f, 0x212E6BFF);
            // Vignette for depth + text contrast at the edges.
            paint.setShader(new RadialGradient(b.centerX(), b.centerY(),
                    Math.max(w, h) * 0.78f,
                    new int[]{0x00000000, 0x00000000, 0x40040A1E},
                    new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(b, paint);
            paint.setShader(null);
        }

        private void glow(Canvas canvas, float cx, float cy, float radius, int color) {
            paint.setShader(new RadialGradient(cx, cy, Math.max(radius, 1f),
                    color, 0x00000000, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, radius, paint);
        }

        private static int withAlpha(int color, int a) {
            return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /**
     * Chat wallpaper: bitmap fitted (crop / fit / stretch), optional
     * pre-blurred, with a readability dim + navy tint gradient on top.
     */
    public static class WallpaperDrawable extends Drawable {
        private final Bitmap bitmap;
        private final String fit; // crop | fit | stretch
        private final int dim;    // 0..80 (% darkening)
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG
                | Paint.FILTER_BITMAP_FLAG);

        public WallpaperDrawable(Bitmap bitmap, String fit, int dim) {
            this.bitmap = bitmap;
            this.fit = fit == null ? "crop" : fit;
            this.dim = Math.max(0, Math.min(80, dim));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0 || bitmap == null) return;
            // Navy base so letterbox (fit mode) still looks designed.
            paint.setShader(new LinearGradient(b.left, b.top, b.left, b.bottom,
                    new int[]{0xFF0A1735, 0xFF0C2450, 0xFF081631},
                    null, Shader.TileMode.CLAMP));
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRect(b, paint);
            paint.setShader(null);

            float bw = bitmap.getWidth(), bh = bitmap.getHeight();
            RectF dst = new RectF(b);
            if ("fit".equals(fit)) {
                float scale = Math.min(b.width() / bw, b.height() / bh);
                float dw = bw * scale, dh = bh * scale;
                dst.set(b.centerX() - dw / 2f, b.centerY() - dh / 2f,
                        b.centerX() + dw / 2f, b.centerY() + dh / 2f);
            } else if ("crop".equals(fit)) {
                float scale = Math.max(b.width() / bw, b.height() / bh);
                float dw = bw * scale, dh = bh * scale;
                dst.set(b.centerX() - dw / 2f, b.centerY() - dh / 2f,
                        b.centerX() + dw / 2f, b.centerY() + dh / 2f);
            }
            canvas.drawBitmap(bitmap, null, dst, paint);

            // Readability dim + subtle navy tint, stronger at top/bottom
            // where header and input bar sit.
            int dimAlpha = (int) (dim / 100f * 255);
            paint.setShader(new LinearGradient(b.left, b.top, b.left, b.bottom,
                    new int[]{Color.argb(Math.min(255, dimAlpha + 46), 6, 14, 38),
                            Color.argb(dimAlpha, 6, 14, 38),
                            Color.argb(Math.min(255, dimAlpha + 58), 6, 14, 38)},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(b, paint);
            paint.setShader(null);
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /**
     * Cheap frosted blur: downscale hard, box-blur a few passes, return
     * the small bitmap (drawn scaled up with filtering = smooth frost).
     * radius 0 returns the source untouched.
     */
    public static Bitmap frostBlur(Bitmap src, int radius) {
        if (src == null || radius <= 0) return src;
        try {
            int targetW = Math.max(48, 420 - radius * 12);
            float scale = Math.min(1f, (float) targetW / src.getWidth());
            int w = Math.max(24, Math.round(src.getWidth() * scale));
            int h = Math.max(24, Math.round(src.getHeight() * scale));
            Bitmap small = Bitmap.createScaledBitmap(src, w, h, true);
            int r = Math.max(1, Math.min(14, radius / 2));
            for (int pass = 0; pass < 3; pass++) {
                small = boxBlur(small, r, true);
                small = boxBlur(small, r, false);
            }
            return small;
        } catch (Exception e) {
            return src;
        }
    }

    private static Bitmap boxBlur(Bitmap src, int radius, boolean horizontal) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        int[] out = new int[w * h];
        int div = radius * 2 + 1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                long a = 0, rC = 0, g = 0, bC = 0;
                for (int k = -radius; k <= radius; k++) {
                    int sx = horizontal ? clamp(x + k, 0, w - 1) : x;
                    int sy = horizontal ? y : clamp(y + k, 0, h - 1);
                    int c = px[sy * w + sx];
                    a += Color.alpha(c);
                    rC += Color.red(c);
                    g += Color.green(c);
                    bC += Color.blue(c);
                }
                out[y * w + x] = Color.argb((int) (a / div), (int) (rC / div),
                        (int) (g / div), (int) (bC / div));
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Clean stroke-drawn icons (no emoji) for nav / chrome. */
    public static class IconView extends View {
        public static final int CHAT = 0, PEOPLE = 1, STAR = 2, MEGA = 3, GEAR = 4,
                PHONE = 5, VIDEO = 6, LOCK = 7, SEARCH = 8, PLUS = 9, BACK = 10;
        private final int kind;
        private int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        public IconView(android.content.Context ctx, int kind, int color) {
            super(ctx); this.kind = kind; this.color = color;
        }
        public void setColor(int c) { color = c; invalidate(); }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float u = Math.min(w, h) / 24f;
            float cx = w / 2f, cy = h / 2f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f * u);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
            Path p = new Path();
            switch (kind) {
                case CHAT:
                    p.addRoundRect(cx - 8*u, cy - 7*u, cx + 8*u, cy + 5*u, 3.5f*u, 3.5f*u, Path.Direction.CW);
                    p.moveTo(cx - 4*u, cy + 5*u); p.lineTo(cx - 5*u, cy + 9*u); p.lineTo(cx + 1*u, cy + 5*u);
                    canvas.drawPath(p, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(cx - 3.6f*u, cy - 1*u, 1.15f*u, paint);
                    canvas.drawCircle(cx, cy - 1*u, 1.15f*u, paint);
                    canvas.drawCircle(cx + 3.6f*u, cy - 1*u, 1.15f*u, paint);
                    break;
                case PEOPLE:
                    canvas.drawCircle(cx - 3*u, cy - 4*u, 3.4f*u, paint);
                    p.moveTo(cx - 9*u, cy + 8*u); p.cubicTo(cx - 9*u, cy + 2*u, cx + 3*u, cy + 2*u, cx + 3*u, cy + 8*u);
                    canvas.drawPath(p, paint);
                    canvas.drawCircle(cx + 5.5f*u, cy - 3*u, 2.7f*u, paint);
                    p.reset(); p.moveTo(cx + 5*u, cy + 2.5f*u);
                    p.cubicTo(cx + 8*u, cy + 3*u, cx + 9.5f*u, cy + 5*u, cx + 9.5f*u, cy + 8*u);
                    canvas.drawPath(p, paint);
                    break;
                case STAR:
                    for (int i = 0; i < 5; i++) {
                        double a = -Math.PI / 2 + i * 2 * Math.PI / 5;
                        double a2 = a + Math.PI / 5;
                        float x1 = cx + (float) Math.cos(a) * 8.5f * u;
                        float y1 = cy + (float) Math.sin(a) * 8.5f * u;
                        float x2 = cx + (float) Math.cos(a2) * 3.6f * u;
                        float y2 = cy + (float) Math.sin(a2) * 3.6f * u;
                        if (i == 0) p.moveTo(x1, y1); else p.lineTo(x1, y1);
                        p.lineTo(x2, y2);
                    }
                    p.close(); canvas.drawPath(p, paint);
                    break;
                case MEGA:
                    p.moveTo(cx - 8*u, cy - 2*u); p.lineTo(cx + 6*u, cy - 7*u);
                    p.lineTo(cx + 6*u, cy + 5*u); p.lineTo(cx - 8*u, cy + 2*u); p.close();
                    canvas.drawPath(p, paint);
                    p.reset(); p.moveTo(cx - 4*u, cy + 2*u); p.lineTo(cx - 3*u, cy + 8*u);
                    canvas.drawPath(p, paint);
                    p.reset(); p.moveTo(cx + 9*u, cy - 4*u);
                    p.cubicTo(cx + 11*u, cy - 1*u, cx + 11*u, cy + 1*u, cx + 9*u, cy + 3*u);
                    canvas.drawPath(p, paint);
                    break;
                case GEAR:
                    canvas.drawCircle(cx, cy, 3.2f*u, paint);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4;
                        canvas.drawLine(cx + (float) Math.cos(a) * 5.6f * u,
                                cy + (float) Math.sin(a) * 5.6f * u,
                                cx + (float) Math.cos(a) * 8.2f * u,
                                cy + (float) Math.sin(a) * 8.2f * u, paint);
                    }
                    break;
                case PHONE:
                    p.moveTo(cx - 6*u, cy - 8*u);
                    p.cubicTo(cx - 8*u, cy - 2*u, cx - 4*u, cy + 5*u, cx + 2*u, cy + 7*u);
                    p.lineTo(cx + 5*u, cy + 4*u); p.lineTo(cx + 1*u, cy + 1*u);
                    p.lineTo(cx - 2*u, cy + 3*u);
                    p.cubicTo(cx - 4*u, cy + 1*u, cx - 5*u, cy - 2*u, cx - 5*u, cy - 5*u);
                    p.lineTo(cx - 2*u, cy - 7*u); p.lineTo(cx - 5*u, cy - 9*u); p.close();
                    canvas.drawPath(p, paint);
                    break;
                case VIDEO:
                    p.addRoundRect(cx - 9*u, cy - 6*u, cx + 3*u, cy + 6*u, 2.5f*u, 2.5f*u, Path.Direction.CW);
                    canvas.drawPath(p, paint);
                    p.reset(); p.moveTo(cx + 3*u, cy - 2*u); p.lineTo(cx + 9*u, cy - 6*u);
                    p.lineTo(cx + 9*u, cy + 6*u); p.lineTo(cx + 3*u, cy + 2*u);
                    canvas.drawPath(p, paint);
                    break;
                case LOCK:
                    p.addRoundRect(cx - 6*u, cy - 1*u, cx + 6*u, cy + 8*u, 2*u, 2*u, Path.Direction.CW);
                    canvas.drawPath(p, paint);
                    p.reset(); p.moveTo(cx - 4*u, cy - 1*u); p.lineTo(cx - 4*u, cy - 4*u);
                    p.cubicTo(cx - 4*u, cy - 8*u, cx + 4*u, cy - 8*u, cx + 4*u, cy - 4*u);
                    p.lineTo(cx + 4*u, cy - 1*u);
                    canvas.drawPath(p, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(cx, cy + 3.5f*u, 1.3f*u, paint);
                    break;
                case SEARCH:
                    canvas.drawCircle(cx - 2*u, cy - 2*u, 6*u, paint);
                    canvas.drawLine(cx + 2.5f*u, cy + 2.5f*u, cx + 8*u, cy + 8*u, paint);
                    break;
                case PLUS:
                    canvas.drawLine(cx, cy - 7*u, cx, cy + 7*u, paint);
                    canvas.drawLine(cx - 7*u, cy, cx + 7*u, cy, paint);
                    break;
                case BACK:
                    p.moveTo(cx + 4*u, cy - 8*u); p.lineTo(cx - 4*u, cy); p.lineTo(cx + 4*u, cy + 8*u);
                    canvas.drawPath(p, paint);
                    break;
                default:
                    canvas.drawCircle(cx, cy, 7*u, paint);
            }
        }
    }
}
