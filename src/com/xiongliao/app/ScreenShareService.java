package com.xiongliao.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Foreground service required for MediaProjection screen sharing. */
public class ScreenShareService extends Service {
    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                    "screen-share", "屏幕共享", NotificationManager.IMPORTANCE_LOW));
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "screen-share")
                : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("雄聊正在共享屏幕")
                .setContentText("通话中共享屏幕，挂断后自动停止");
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(300, b.build(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(300, b.build());
        }
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
