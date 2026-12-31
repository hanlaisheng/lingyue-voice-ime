package com.slyfz.voiceime;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

/** Extracts bundled TinyASR models and runs the native binary. */
public class Transcriber {
    private final Context ctx;

    public Transcriber(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    static final long ZH_SIZE = 49852403L;
    static final long VAD_SIZE = 2204103L;

    private File extractAsset(String asset, String outName) throws Exception {
        File out = new File(ctx.getFilesDir(), outName);
        long expect = outName.equals("zh.tzf") ? ZH_SIZE : VAD_SIZE;
        if (out.exists() && out.length() == expect) return out;
        if (out.exists()) out.delete(); // truncated/corrupt: re-extract
        File tmp = new File(ctx.getFilesDir(), outName + ".tmp");
        try (InputStream in = new GZIPInputStream(ctx.getAssets().open(asset));
             FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
        }
        if (!tmp.renameTo(out)) throw new Exception("rename failed: " + outName);
        return out;
    }

    private boolean hasAsset(String name) {
        try { ctx.getAssets().open(name).close(); return true; }
        catch (Exception e) { return false; }
    }

    public boolean modelsReady() {
        File a = new File(ctx.getFilesDir(), "zh.tzf");
        File b = new File(ctx.getFilesDir(), "silero_vad.onnx");
        return a.length() == ZH_SIZE && b.length() == VAD_SIZE;
    }

    public void ensureModels() throws Exception {
        File zh = new File(ctx.getFilesDir(), "zh.tzf");
        if (zh.length() != ZH_SIZE && hasAsset("zh.tzf.gz")) {
            extractAsset("zh.tzf.gz", "zh.tzf"); // full APK: bundled model
        }
        if (zh.length() != ZH_SIZE) {
            // Slim APK: download model gz with Range resume, then gunzip.
            File gz = downloadResume("https://api.hls.gt.tc/voiceime/zh.tzf.gz",
                    new File(ctx.getFilesDir(), "zh.tzf.gz"), 37248441L);
            File tmp = new File(ctx.getFilesDir(), "zh.tzf.tmp");
            try (InputStream in = new GZIPInputStream(new java.io.FileInputStream(gz));
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            }
            if (zh.exists()) zh.delete();
            if (!tmp.renameTo(zh)) throw new Exception("model rename failed");
            gz.delete();
        }
        extractAsset("silero_vad.onnx.gz", "silero_vad.onnx");
    }

    private File downloadResume(String url, File out, long total) throws Exception {
        for (int attempt = 0; attempt < 200 && out.length() < total; attempt++) {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(15000); c.setReadTimeout(30000);
            if (out.length() > 0) c.setRequestProperty("Range", "bytes=" + out.length() + "-");
            int code = c.getResponseCode();
            if (code != 200 && code != 206) { Thread.sleep(2000); continue; }
            boolean append = code == 206;
            try (InputStream in = c.getInputStream();
                 FileOutputStream fos = new FileOutputStream(out, append)) {
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            } catch (Exception e) {
                Thread.sleep(1000); // resume from current length
            }
        }
        if (out.length() != total) throw new Exception("model download incomplete: " + out.length() + "/" + total);
        return out;
    }

    public String transcribe(File wav) throws Exception {
        ensureModels();
        String bin = ctx.getApplicationInfo().nativeLibraryDir + "/libtinyasr.so";
        File model = new File(ctx.getFilesDir(), "zh.tzf");
        File vad = new File(ctx.getFilesDir(), "silero_vad.onnx");
        ProcessBuilder pb = new ProcessBuilder(bin, model.getAbsolutePath(),
                vad.getAbsolutePath(), wav.getAbsolutePath(), "zh-Hans", "4");
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        }
        int code = p.waitFor();
        String out = sb.toString().trim();
        if (code != 0) throw new Exception("tinyasr exit " + code + ": " + out);
        return out;
    }
}
