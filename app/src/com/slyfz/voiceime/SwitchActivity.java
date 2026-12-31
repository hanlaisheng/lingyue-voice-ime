package com.slyfz.voiceime;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.inputmethod.InputMethodManager;

/** 透明中转页：磁贴/通知点按后拉起系统输入法选单，选单由系统托管。 */
public class SwitchActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.showInputMethodPicker();
        // 稍等选单弹出再退出，避免个别 ROM 把选单一并收掉
        new Handler(Looper.getMainLooper()).postDelayed(this::finish, 600);
    }
}
