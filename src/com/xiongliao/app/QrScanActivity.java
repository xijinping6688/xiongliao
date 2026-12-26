package com.xiongliao.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.ImageFormat;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.util.List;

/** Real camera QR scanner (ZXing core, already bundled). Returns "qr" extra. */
public class QrScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {
    private Camera camera;
    private boolean done;
    private final QRCodeReader reader = new QRCodeReader();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        SurfaceView sv = new SurfaceView(this);
        sv.getHolder().addCallback(this);
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        TextView hint = new TextView(this);
        hint.setText("扫一扫\n把好友的雄聊二维码放进画面中间");
        hint.setTextColor(0xFFFFFFFF);
        hint.setTextSize(17);
        hint.setGravity(Gravity.CENTER);
        hint.setBackgroundColor(0x88000000);
        hint.setPadding(24, 20, 24, 20);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2);
        lp.gravity = Gravity.TOP;
        root.addView(hint, lp);
        setContentView(root);
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        try {
            camera = Camera.open();
            Camera.Parameters p = camera.getParameters();
            List<String> modes = p.getSupportedFocusModes();
            if (modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            p.setPreviewFormat(ImageFormat.NV21);
            camera.setParameters(p);
            int rotation = getWindowManager().getDefaultDisplay().getRotation();
            int degrees = rotation == Surface.ROTATION_90 ? 0
                    : rotation == Surface.ROTATION_180 ? 270
                    : rotation == Surface.ROTATION_270 ? 180 : 90;
            camera.setDisplayOrientation(degrees);
            camera.setPreviewDisplay(h);
            camera.setPreviewCallback(this);
            camera.startPreview();
        } catch (Exception e) {
            Intent i = new Intent();
            i.putExtra("error", "相机打不开，请检查相机权限，或改用粘贴邀请码");
            setResult(RESULT_CANCELED, i);
            finish();
        }
    }

    @Override public void onPreviewFrame(byte[] data, Camera cam) {
        if (done || data == null) return;
        try {
            Camera.Size size = cam.getParameters().getPreviewSize();
            PlanarYUVLuminanceSource src = new PlanarYUVLuminanceSource(
                    data, size.width, size.height, 0, 0, size.width, size.height, false);
            Result r = reader.decode(new BinaryBitmap(new HybridBinarizer(src)));
            if (r != null && r.getText() != null && !r.getText().trim().isEmpty()) {
                done = true;
                Intent i = new Intent();
                i.putExtra("qr", r.getText().trim());
                setResult(RESULT_OK, i);
                finish();
            }
        } catch (Exception ignored) {
            // no QR in this frame; keep scanning
        } finally {
            reader.reset();
        }
    }

    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int ht) {}
    @Override public void surfaceDestroyed(SurfaceHolder h) { release(); }
    @Override protected void onPause() { super.onPause(); release(); }

    private void release() {
        if (camera != null) {
            try { camera.setPreviewCallback(null); camera.stopPreview(); } catch (Exception ignored) {}
            camera.release();
            camera = null;
        }
    }
}
