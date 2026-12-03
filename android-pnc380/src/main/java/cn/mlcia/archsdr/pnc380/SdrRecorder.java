package cn.mlcia.archsdr.pnc380;

import android.content.Context;
import android.os.Environment;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Writes decoded SDR audio as mono 48 kHz PCM16 WAV files to removable storage. */
final class SdrRecorder {
    interface Listener {
        void onRecordingState(boolean recording, String message);
    }

    private static final String TAG = "ARCH-SDR-RECORDER";
    private static final int SAMPLE_RATE = 48000;
    private static final int CHANNELS = 1;
    private static final int BITS = 16;
    private static final long CONTINUOUS_SEGMENT_MS = 5L * 60L * 1000L;
    private static final long TRANSMISSION_GAP_MS = 700L;
    private static final long HEADER_REFRESH_MS = 30000L;
    private static final long MIN_FREE_BYTES = 10L * 1024L * 1024L;
    private static final String FOLDER_NAME = "ARCH-SDR-Recordings";

    private final Context context;
    private final Listener listener;
    private boolean enabled;
    private boolean continuous;
    private String frequency = "";
    private String channelName = "";
    private String mode = "";
    private RandomAccessFile output;
    private File activeFile;
    private long fileStartedAt;
    private long lastPcmAt;
    private long dataBytes;
    private long lastHeaderRefreshAt;
    private boolean usingRemovableStorage;

    SdrRecorder(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    synchronized boolean isEnabled() {
        return enabled;
    }

    synchronized void setEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        if (!enabled) {
            closeFile("录音已关闭");
            notifyState(false, "录音已关闭");
        } else {
            notifyState(true, "录音已开启，等待音频");
        }
    }

    synchronized void setContext(String newFrequency, String newName, String newMode,
                                 boolean continuousRecording) {
        String normalizedFrequency = safe(newFrequency, 30);
        String normalizedName = safe(newName, 48);
        String normalizedMode = safe(newMode, 12);
        if (normalizedFrequency.equals(frequency)
                && normalizedName.equals(channelName)
                && normalizedMode.equals(mode)
                && continuousRecording == continuous) {
            return;
        }
        closeFile("切换频道，录音分段");
        frequency = normalizedFrequency;
        channelName = normalizedName;
        mode = normalizedMode;
        continuous = continuousRecording;
        if (enabled) notifyState(true, "录音已开启，等待音频");
    }

    synchronized void append(byte[] pcm, int length) {
        if (!enabled || pcm == null || length <= 0) return;
        if (frequency.isEmpty() || channelName.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        try {
            if (continuous) {
                if (output == null || now - fileStartedAt >= CONTINUOUS_SEGMENT_MS) {
                    closeFile(output == null ? "" : "录音已满5分钟，正在创建新文件");
                    openFile(now);
                }
            } else {
                if (output != null && now - lastPcmAt > TRANSMISSION_GAP_MS) {
                    closeFile("本次通话录音已保存");
                }
                if (output == null) openFile(now);
            }
            output.seek(44L + dataBytes);
            output.write(pcm, 0, length);
            dataBytes += length;
            lastPcmAt = now;
            if (now - lastHeaderRefreshAt >= HEADER_REFRESH_MS) {
                patchHeader();
                lastHeaderRefreshAt = now;
            }
        } catch (Throwable error) {
            Log.e(TAG, "recording write failed", error);
            closeFileWithoutNotification();
            enabled = false;
            notifyState(false, "录音失败：" + error.getMessage());
        }
    }

    synchronized void shutdown() {
        enabled = false;
        closeFile("录音已保存");
    }

    private void openFile(long now) throws Exception {
        File directory = findRecordingDirectory();
        if (directory == null) throw new IllegalStateException("TF卡和内部存储均不可用");
        if (directory.getUsableSpace() < MIN_FREE_BYTES) {
            throw new IllegalStateException("存储空间不足");
        }
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date());
        String base = stamp + "_" + frequency + "_" + channelName + "_" + mode;
        File file = new File(directory, base + ".wav");
        int duplicate = 2;
        while (file.exists()) file = new File(directory, base + "_" + duplicate++ + ".wav");
        RandomAccessFile target = new RandomAccessFile(file, "rw");
        target.setLength(0);
        target.write(new byte[44]);
        output = target;
        activeFile = file;
        dataBytes = 0;
        fileStartedAt = now;
        lastHeaderRefreshAt = now;
        patchHeader();
        notifyState(true, "录音中[" + (usingRemovableStorage ? "TF卡" : "内部") + "]：" + file.getName());
    }

    File findRecordingDirectory() {
        File[] dirs = context.getExternalFilesDirs(Environment.DIRECTORY_MUSIC);
        if (dirs != null) {
            for (int i = dirs.length - 1; i >= 0; i--) {
                File dir = dirs[i];
                if (dir == null) continue;
                boolean removable = Environment.isExternalStorageRemovable(dir);
                File candidate = new File(dir, FOLDER_NAME);
                if (candidate.exists() || candidate.mkdirs()) {
                    if (candidate.isDirectory() && candidate.canWrite()) {
                        usingRemovableStorage = removable;
                        return candidate;
                    }
                }
            }
        }
        File primary = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        if (primary != null) {
            File fallback = new File(primary, FOLDER_NAME);
            if (fallback.exists() || fallback.mkdirs()) {
                usingRemovableStorage = false;
                return fallback;
            }
        }
        File internal = new File(context.getFilesDir(), FOLDER_NAME);
        if (internal.exists() || internal.mkdirs()) {
            usingRemovableStorage = false;
            return internal;
        }
        return null;
    }

    private void closeFile(String message) {
        if (output == null) return;
        String closedName = activeFile == null ? "" : activeFile.getName();
        try {
            patchHeader();
        } catch (Throwable ignored) {}
        try { output.close(); } catch (Throwable ignored) {}
        output = null;
        activeFile = null;
        dataBytes = 0;
        if (enabled) {
            notifyState(true, (message.isEmpty() ? "录音分段已保存" : message)
                    + (closedName.isEmpty() ? "" : "：" + closedName));
        }
    }

    private void closeFileWithoutNotification() {
        if (output == null) return;
        try { patchHeader(); } catch (Throwable ignored) {}
        try { output.close(); } catch (Throwable ignored) {}
        output = null;
        activeFile = null;
        dataBytes = 0;
    }

    private void patchHeader() throws Exception {
        if (output == null) return;
        long dataLength = dataBytes;
        long riffLength = 36L + dataLength;
        output.seek(0);
        writeAscii("RIFF");
        writeIntLE(riffLength);
        writeAscii("WAVE");
        writeAscii("fmt ");
        writeIntLE(16);
        writeShortLE(1);
        writeShortLE(CHANNELS);
        writeIntLE(SAMPLE_RATE);
        writeIntLE(SAMPLE_RATE * CHANNELS * BITS / 8);
        writeShortLE(CHANNELS * BITS / 8);
        writeShortLE(BITS);
        writeAscii("data");
        writeIntLE(dataLength);
        output.seek(44L + dataBytes);
    }

    private void writeAscii(String value) throws Exception {
        output.write(value.getBytes("US-ASCII"));
    }

    private void writeIntLE(long value) throws Exception {
        output.write((byte) (value & 0xFF));
        output.write((byte) ((value >>> 8) & 0xFF));
        output.write((byte) ((value >>> 16) & 0xFF));
        output.write((byte) ((value >>> 24) & 0xFF));
    }

    private void writeShortLE(int value) throws Exception {
        output.write((byte) (value & 0xFF));
        output.write((byte) ((value >>> 8) & 0xFF));
    }

    private String safe(String value, int maxLength) {
        String text = value == null ? "" : value.trim();
        text = text.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        if (text.length() > maxLength) text = text.substring(0, maxLength);
        return text.isEmpty() ? "未命名" : text;
    }

    private void notifyState(boolean recording, String message) {
        if (listener != null) listener.onRecordingState(recording, message);
    }
}
