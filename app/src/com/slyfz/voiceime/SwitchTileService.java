package com.slyfz.voiceime;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** 快速设置磁贴「切换输入法」：下拉通知栏点一下出系统选单，切到别的键盘后也能切回灵月。 */
public class SwitchTileService extends TileService {
    @Override public void onStartListening() {
        super.onStartListening();
        Tile t = getQsTile();
        if (t != null) {
            t.setState(Tile.STATE_INACTIVE);
            t.setLabel("切换输入法");
            if (Build.VERSION.SDK_INT >= 29) t.setSubtitle("灵月语音");
            t.updateTile();
        }
    }

    @Override public void onClick() {
        super.onClick();
        Intent i = new Intent(this, SwitchActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            PendingIntent pi = PendingIntent.getActivity(this, 0, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            startActivityAndCollapse(pi);
        } else {
            @SuppressWarnings("deprecation")
            Runnable r = () -> startActivityAndCollapse(i);
            r.run();
        }
    }
}
