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

    // Full APK stores models uncompressed in assets; the engine reads them
    // straight from the APK by offset, so app data holds no second copy.
    private String assetRange(String name, long size) {
        try (android.content.res.AssetFileDescriptor fd = ctx.getAssets().openFd(name)) {
            if (fd.getLength() != size) return null;
            return ctx.getApplicationInfo().sourceDir + "@" + fd.getStartOffset() + "+" + size;
        } catch (Exception e) { return null; }
    }
    private boolean bundled() { return assetRange("zh.tzf", ZH_SIZE) != null; }
    public void cleanupDuplicates() {
        for (String name : new String[]{"zh.tzf.gz", "zh.tzf.tmp", "silero_vad.onnx.tmp"}) {
            new File(ctx.getFilesDir(), name).delete();
        }
        if (bundled()) {
            new File(ctx.getFilesDir(), "zh.tzf").delete();
            new File(ctx.getFilesDir(), "silero_vad.onnx").delete();
        }
    }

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

    public boolean modelsReady() {
        if (bundled()) return assetRange("silero_vad.onnx", VAD_SIZE) != null;
        return new File(ctx.getFilesDir(), "zh.tzf").length() == ZH_SIZE
            && new File(ctx.getFilesDir(), "silero_vad.onnx").length() == VAD_SIZE;
    }

    public void ensureModels() throws Exception {
        cleanupDuplicates();
        File zh = new File(ctx.getFilesDir(), "zh.tzf");
        if (!bundled() && zh.length() != ZH_SIZE) {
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
        if (!bundled() && new File(ctx.getFilesDir(), "silero_vad.onnx").length() != VAD_SIZE)
            extractAsset("silero_vad.onnx.gz", "silero_vad.onnx");
        cleanupDuplicates();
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

    /** Strip engine debug lines ([tinyasr] ...) and the stray space after the first character. */
    static String clean(String out) {
        StringBuilder kept = new StringBuilder();
        for (String line : out.split("\n")) {
            String t = line.trim();
            if (t.startsWith("[tinyasr]")) continue;
            if (kept.length() > 0) kept.append('\n');
            kept.append(t);
        }
        String text = kept.toString().trim();
        // Model sometimes emits "今 天..." / "卡 基米...": drop space after first CJK char.
        if (text.length() > 2 && text.charAt(1) == ' '
                && text.charAt(0) >= 0x4E00 && text.charAt(0) <= 0x9FFF) {
            text = text.charAt(0) + text.substring(2);
        }
        return text;
    }

    public String transcribe(File wav) throws Exception {
        ensureModels();
        String bin = ctx.getApplicationInfo().nativeLibraryDir + "/libtinyasr.so";
        String model = bundled() ? assetRange("zh.tzf", ZH_SIZE)
                : new File(ctx.getFilesDir(), "zh.tzf").getAbsolutePath();
        String vad = bundled() ? assetRange("silero_vad.onnx", VAD_SIZE)
                : new File(ctx.getFilesDir(), "silero_vad.onnx").getAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder(bin, model, vad,
                wav.getAbsolutePath(), "zh-Hans", "4");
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
        return clean(out);
    }
}
