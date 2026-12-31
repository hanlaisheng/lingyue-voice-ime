package com.slyfz.voiceime;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** 常驻通知：点按出输入法选单。对方键盘没有切换键时，靠它切回灵月。 */
public class SwitchNotifier {
    private static final String CHANNEL = "switch_ime";
    private static final int ID = 1001;

    public static void post(Context ctx) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL,
                        "切换输入法", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("常驻通知，点按切换输入法");
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            Intent i = new Intent(ctx, SwitchActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent pi = PendingIntent.getActivity(ctx, 1, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, CHANNEL)
                    : new Notification.Builder(ctx);
            Notification n = b
                    .setSmallIcon(android.R.drawable.ic_dialog_dialer)
                    .setContentTitle("切换输入法")
                    .setContentText("点按出选单，可切回灵月语音")
                    .setContentIntent(pi)
                    .addAction(new Notification.Action.Builder(
                            android.R.drawable.ic_menu_manage, "切换输入法", pi).build())
                    .setOngoing(true)
                    .setShowWhen(false)
                    .build();
            nm.notify(ID, n);
        } catch (Exception ignored) {}
    }
}
