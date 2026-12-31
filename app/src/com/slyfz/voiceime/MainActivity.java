package com.slyfz.voiceime;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.provider.Settings;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ImageView;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.content.res.Configuration;
import android.view.Gravity;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStream;

public class MainActivity extends Activity {
    private TextView status;
    private Button sourceBtn;
    private static final int[] SOURCES = {
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.CAMCORDER,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
    };

    private boolean dark;
    private int cText, cMuted, cCard;
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
    private GradientDrawable round(int color, int r) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(r)); return g;
    }
    private GradientDrawable gradient(int r) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#1E7FE8"), Color.parseColor("#4FB3F7")});
        g.setCornerRadius(dp(r)); return g;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        cText = Color.parseColor(dark ? "#EAF4FF" : "#173A5E");
        cMuted = Color.parseColor(dark ? "#8FB8DC" : "#4A7CA8");
        cCard = Color.parseColor(dark ? "#1D3A5C" : "#FFFFFF");
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                dark ? new int[]{Color.parseColor("#0B1A2E"), Color.parseColor("#123152")}
                     : new int[]{Color.parseColor("#CDE7FF"), Color.parseColor("#F2F9FF")});
        getWindow().setBackgroundDrawable(bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(24));
        // 头像 + 标题
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView avatar = new ImageView(this);
        int avId = getResources().getIdentifier("avatar_small", "drawable", getPackageName());
        if (avId != 0) avatar.setImageResource(avId);
        head.addView(avatar, new LinearLayout.LayoutParams(dp(64), dp(64)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(14), 0, 0, 0);
        TextView title = new TextView(this);
        title.setText("灵月语音输入法");
        title.setTextSize(24); title.setTextColor(cText);
        title.getPaint().setFakeBoldText(true);
        titles.addView(title);
        TextView sub = new TextView(this);
        sub.setText("离线语音 · 拼音 · 不记录输入");
        sub.setTextSize(13); sub.setTextColor(cMuted);
        titles.addView(sub);
        head.addView(titles);
        root.addView(head);
        status = new TextView(this);
        status.setTextSize(14); status.setTextColor(cMuted);
        status.setPadding(0, dp(14), 0, dp(4));
        root.addView(status);
        Button bigSwitch = btn("⇄ 切换输入法（切回灵月）", v -> {
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null) imm.showInputMethodPicker();
        });
        bigSwitch.setBackground(gradient(18));
        bigSwitch.setTextColor(Color.WHITE);
        bigSwitch.setTextSize(18);
        bigSwitch.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(64)));
        root.addView(bigSwitch);
        root.addView(btn("1. 启用输入法", v ->
            startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))));
        root.addView(btn("2. 切换到灵月", v -> {
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null) imm.showInputMethodPicker();
        }));
        root.addView(btn("3. 授权录音 + 通知", v ->
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.POST_NOTIFICATIONS}, 1)));
        root.addView(btn("下拉栏「切换输入法」磁贴", v -> addTile()));
        SwitchNotifier.post(this);
        sourceBtn = btn("", v -> cycleSource());
        root.addView(sourceBtn);
        root.addView(btn("诊断录音 4 秒", v -> diagRecord()));
        root.addView(btn("自测转写引擎", v -> selfTest()));
        root.addView(btn("检查更新（当前 " + Updater.localVersionName(this) + "）",
                v -> Updater.check(this, true, msg -> { if (!msg.isEmpty()) status.setText(msg); })));
        // 赞助（自愿，不构成购买）
        TextView sponsorTitle = new TextView(this);
        sponsorTitle.setText("☕ 赞助作者");
        sponsorTitle.setTextSize(18); sponsorTitle.setTextColor(cText);
        sponsorTitle.getPaint().setFakeBoldText(true);
        sponsorTitle.setPadding(0, dp(20), 0, dp(4));
        root.addView(sponsorTitle);
        TextView sponsorText = new TextView(this);
        sponsorText.setText("灵月语音输入法免费使用。如果它帮到了你，欢迎用支付宝请作者喝杯咖啡。赞助自愿，不构成购买。");
        sponsorText.setTextSize(14); sponsorText.setTextColor(cMuted);
        root.addView(sponsorText);
        try (InputStream in = getAssets().open("alipay_sponsor.jpg")) {
            ImageView qr = new ImageView(this);
            qr.setImageBitmap(android.graphics.BitmapFactory.decodeStream(in));
            qr.setAdjustViewBounds(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(260), dp(340));
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            lp.topMargin = dp(10);
            root.addView(qr, lp);
        } catch (Exception ignored) {}
        Updater.check(this, false, msg -> {});
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(root);
        setContentView(sv);
        refresh();
    }
    private void addTile() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            android.app.StatusBarManager sbm = getSystemService(android.app.StatusBarManager.class);
            if (sbm != null) {
                sbm.requestAddTileService(
                        new android.content.ComponentName(this, SwitchTileService.class),
                        "切换输入法",
                        android.graphics.drawable.Icon.createWithResource(this,
                                getResources().getIdentifier("ic_tile_switch", "drawable", getPackageName())),
                        Runnable::run,
                        result -> runOnUiThread(() -> status.setText(
                                result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                                        ? "磁贴已在下拉栏里，下拉点「切换输入法」即可"
                                        : "已请求添加磁贴，按系统提示确认；没弹窗就下拉通知栏点编辑手动加")));
                return;
            }
        }
        status.setText("下拉通知栏 → 编辑 → 把「切换输入法」磁贴拖上去");
    }
    private Button btn(String t, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t); b.setTextSize(16); b.setAllCaps(false);
        b.setTextColor(cText);
        b.setBackground(round(cCard, 16));
        b.setElevation(dp(2));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(54));
        p.setMargins(0, dp(10), 0, 0); b.setLayoutParams(p);
        return b;
    }
    @Override protected void onResume() { super.onResume(); refresh(); }
    private void refresh() {
        boolean perm = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        int src = VoiceImeService.sourceFromPrefs(this);
        sourceBtn.setText("录音源：" + VoiceImeService.sourceName(src) + "（点按切换）");
        status.setText("录音权限：" + (perm ? "已授权 ✓" : "未授权") +
            "　模型：" + (new Transcriber(this).modelsReady() ? "就绪 ✓" : "首次转写时自动准备") +
            "\n用法：按住蓝色话筒说话上字，或切拼音打字。完全离线，不记录输入内容。");
    }
    private void cycleSource() {
        int cur = VoiceImeService.sourceFromPrefs(this);
        int idx = 0;
        for (int i = 0; i < SOURCES.length; i++) if (SOURCES[i] == cur) idx = i;
        int next = SOURCES[(idx + 1) % SOURCES.length];
        getSharedPreferences("cfg", MODE_PRIVATE).edit().putInt("source", next).apply();
        refresh();
    }
    /** Foreground-activity recording: separates mic hardware from IME background-silence. */
    private void diagRecord() {
        status.setText("诊断录音中…请对着手机说话（4秒）");
        new Thread(() -> {
            try {
                Recorder r = new Recorder();
                r.audioSource = VoiceImeService.sourceFromPrefs(this);
                if (!r.start()) throw new Exception(r.lastError);
                Thread.sleep(4000);
                File wav = new File(getFilesDir(), "diag.wav");
                r.stopAndWriteWav(wav);
                String diag = r.diagString();
                String text = new Transcriber(this).transcribe(wav).trim();
                wav.delete();
                runOnUiThread(() -> status.setText("诊断结果\n" + diag +
                        "\n转写：" + (text.isEmpty() ? "（空）" : text)));
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("诊断失败：" + e.getMessage()));
            }
        }).start();
    }
    private void selfTest() {
        status.setText("自测中…（首次要解压模型，稍等）");
        new Thread(() -> {
            try {
                File wav = new File(getFilesDir(), "sample.wav");
                try (InputStream in = getAssets().open("sample.wav");
                     FileOutputStream fos = new FileOutputStream(wav)) {
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                }
                String text = new Transcriber(this).transcribe(wav);
                wav.delete();
                runOnUiThread(() -> status.setText("自测结果：" + text));
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("自测失败：" + e.getMessage()));
            }
        }).start();
    }
}
