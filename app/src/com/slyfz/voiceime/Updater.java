package com.slyfz.voiceime;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** 在线更新：查 Altare 静态 version.json，有新版用系统 DownloadManager 下载后拉起安装。 */
public class Updater {
    public static final String VERSION_URL = "https://api.hls.gt.tc/voiceime/version.json";

    public interface Callback { void onResult(String msg); }

    public static int localVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return (int) pi.getLongVersionCode();
        } catch (Exception e) { return 0; }
    }
    public static String localVersionName(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) { return "?"; }
    }

    /** manual=true 时无更新也提示；检查结果回调到主线程由调用方处理。 */
    public static void check(Activity act, boolean manual, Callback cb) {
        new Thread(() -> {
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                        new java.net.URL(VERSION_URL).openConnection();
                c.setConnectTimeout(10000); c.setReadTimeout(10000);
                if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(
                        c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line; while ((line = r.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                int code = j.getInt("version_code");
                String name = j.optString("version_name", "");
                String notes = j.optString("notes", "");
                String url = j.getString("download_url");
                int local = localVersionCode(act);
                act.runOnUiThread(() -> {
                    if (code > local) {
                        new AlertDialog.Builder(act)
                            .setTitle("发现新版 " + name)
                            .setMessage(notes + "\n\n当前版本 " + localVersionName(act) + "，下载后会拉起安装。")
                            .setPositiveButton("下载更新", (d, w) -> download(act, url, name))
                            .setNegativeButton("以后再说", null)
                            .show();
                        cb.onResult("发现新版 " + name);
                    } else {
                        cb.onResult(manual ? "已是最新版 " + localVersionName(act) : "");
                    }
                });
            } catch (Exception e) {
                act.runOnUiThread(() -> cb.onResult(manual ? "检查更新失败：" + e.getMessage() : ""));
            }
        }).start();
    }

    private static void download(Activity act, String url, String name) {
        DownloadManager dm = act.getSystemService(DownloadManager.class);
        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
        req.setTitle("灵月语音输入法 " + name);
        req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                "voice-ime-" + name + ".apk");
        req.setMimeType("application/vnd.android.package-archive");
        long id = dm.enqueue(req);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return;
                try { ctx.unregisterReceiver(this); } catch (Exception ignored) {}
                Uri uri = dm.getUriForDownloadedFile(id);
                if (uri == null) return;
                Intent install = new Intent(Intent.ACTION_VIEW);
                install.setDataAndType(uri, "application/vnd.android.package-archive");
                install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(install);
            }
        };
        if (Build.VERSION.SDK_INT >= 33) {
            act.registerReceiver(receiver,
                    new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                    Context.RECEIVER_EXPORTED);
        } else {
            act.registerReceiver(receiver,
                    new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
        }
    }
}
