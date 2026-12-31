package com.slyfz.voiceime;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Foreground service (microphone type) held only while recording.
 * Android 10+ silences mic capture for background apps; an IME process
 * without a mic-type FGS can receive pure silence. This keeps capture legal.
 */
public class MicService extends Service {
    public static volatile boolean running;
    public static volatile String lastError = "";

    public static void start(Context ctx) {
        lastError = "";
        try {
            Intent i = new Intent(ctx, MicService.class);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception e) {
            lastError = "FGS启动失败:" + e.getClass().getSimpleName() + ":" + e.getMessage();
        }
    }

    public static void stop(Context ctx) {
        try { ctx.stopService(new Intent(ctx, MicService.class)); } catch (Exception ignored) {}
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel(
                        "mic", "语音录音", NotificationManager.IMPORTANCE_LOW));
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, "mic")
                    : new Notification.Builder(this);
            Notification n = b.setContentTitle("灵月语音输入法")
                    .setContentText("录音中…")
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .build();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(1, n);
            }
            running = true;
        } catch (Exception e) {
            lastError = "startForeground失败:" + e.getClass().getSimpleName() + ":" + e.getMessage();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
