package com.slyfz.voiceime;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/** 16k mono PCM recording with diagnostics + peak normalization. */
public class Recorder {
    public interface LevelListener { void onLevel(double rms, int peak); }
    private volatile boolean recording;
    private Thread thread;
    private final List<short[]> chunks = new ArrayList<>();
    private LevelListener listener;
    public int audioSource = MediaRecorder.AudioSource.MIC; // MIC 主用，VOICE_RECOGNITION 备用
    // diagnostics of last recording (raw, before gain)
    public int lastPeak;
    public double lastRms;
    public double lastDurationSec;
    public double lastNonzeroPct;
    public String lastError = "";

    public void setListener(LevelListener l) { listener = l; }

    public boolean start() {
        lastError = "";
        int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec;
        try {
            rec = new AudioRecord(audioSource,
                    16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(min, 64000));
        } catch (Exception e) {
            lastError = "AudioRecord构造失败:" + e.getMessage();
            return false;
        }
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            lastError = "AudioRecord未初始化 source=" + audioSource;
            rec.release(); return false;
        }
        // Disable DSP effects that can mute/distort on some ROMs.
        try {
            int sid = rec.getAudioSessionId();
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor ns = NoiseSuppressor.create(sid);
                if (ns != null) ns.setEnabled(false);
            }
            if (AcousticEchoCanceler.isAvailable()) {
                AcousticEchoCanceler aec = AcousticEchoCanceler.create(sid);
                if (aec != null) aec.setEnabled(false);
            }
            if (AutomaticGainControl.isAvailable()) {
                AutomaticGainControl agc = AutomaticGainControl.create(sid);
                if (agc != null) agc.setEnabled(false);
            }
        } catch (Exception ignored) {}
        chunks.clear();
        recording = true;
        thread = new Thread(() -> {
            try { rec.startRecording(); } catch (Exception e) { lastError = "startRecording:" + e.getMessage(); }
            short[] buf = new short[1600];
            while (recording) {
                int n = rec.read(buf, 0, buf.length);
                if (n > 0) {
                    short[] copy = new short[n];
                    System.arraycopy(buf, 0, copy, 0, n);
                    synchronized (chunks) { chunks.add(copy); }
                    if (listener != null) {
                        double sum = 0; int pk = 0;
                        for (int i = 0; i < n; i++) {
                            sum += (double) buf[i] * buf[i];
                            pk = Math.max(pk, Math.abs((int) buf[i]));
                        }
                        listener.onLevel(Math.sqrt(sum / n) / 32768.0, pk);
                    }
                } else if (n < 0) {
                    lastError = "read错误码:" + n;
                    break;
                }
            }
            try { rec.stop(); } catch (Exception ignored) {}
            rec.release();
        });
        thread.start();
        return true;
    }

    public File stopAndWriteWav(File out) throws Exception {
        recording = false;
        if (thread != null) thread.join(3000);
        int total = 0, peak = 0;
        long nonzero = 0;
        double sumSq = 0;
        synchronized (chunks) {
            for (short[] c : chunks) {
                total += c.length;
                for (short s : c) {
                    peak = Math.max(peak, Math.abs((int) s));
                    if (s != 0) nonzero++;
                    sumSq += (double) s * s;
                }
            }
        }
        lastPeak = peak;
        lastRms = total > 0 ? Math.sqrt(sumSq / total) / 32768.0 : 0;
        lastDurationSec = total / 16000.0;
        lastNonzeroPct = total > 0 ? 100.0 * nonzero / total : 0;
        // Normalize up to ~90% full scale; cap gain to avoid pure-noise blowup.
        double gain = peak > 0 ? Math.min(29491.0 / peak, 50.0) : 1.0;
        if (gain < 1.0) gain = 1.0;
        try (FileOutputStream fos = new FileOutputStream(out)) {
            writeWavHeader(fos, total * 2);
            byte[] bytes = new byte[3200];
            synchronized (chunks) {
                for (short[] c : chunks) {
                    int bi = 0;
                    for (short s : c) {
                        int v = (int) Math.max(-32768, Math.min(32767, s * gain));
                        bytes[bi++] = (byte) (v & 0xff);
                        bytes[bi++] = (byte) ((v >> 8) & 0xff);
                        if (bi == bytes.length) { fos.write(bytes); bi = 0; }
                    }
                    if (bi > 0) fos.write(bytes, 0, bi);
                }
            }
        }
        return out;
    }

    public String diagString() {
        return String.format(java.util.Locale.US,
            "时长=%.2fs 峰值=%d(%.4f) RMS=%.5f 非零=%.1f%% %s",
            lastDurationSec, lastPeak, lastPeak / 32768.0,
            lastRms, lastNonzeroPct, lastError);
    }

    private void writeWavHeader(FileOutputStream fos, int dataLen) throws Exception {
        byte[] h = new byte[44];
        System.arraycopy("RIFF".getBytes(), 0, h, 0, 4);
        putInt(h, 4, 36 + dataLen);
        System.arraycopy("WAVEfmt ".getBytes(), 0, h, 8, 8);
        putInt(h, 16, 16); putShort(h, 20, 1); putShort(h, 22, 1);
        putInt(h, 24, 16000); putInt(h, 28, 32000);
        putShort(h, 32, 2); putShort(h, 34, 16);
        System.arraycopy("data".getBytes(), 0, h, 36, 4);
        putInt(h, 40, dataLen);
        fos.write(h);
    }
    private void putInt(byte[] b, int o, int v) { for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >> (8 * i)); }
    private void putShort(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); }
}
