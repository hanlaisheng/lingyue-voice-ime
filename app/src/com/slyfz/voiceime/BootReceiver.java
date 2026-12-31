package com.slyfz.voiceime;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 开机后恢复常驻切换通知。 */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        SwitchNotifier.post(ctx);
    }
}
