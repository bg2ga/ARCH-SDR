package cn.mlcia.archsdr.pnc380;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.net.wifi.WifiManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;

public final class SdrPlaybackService extends Service {
    public static final String ACTION_PLAY = "cn.mlcia.archsdr.pnc380.PLAY";
    public static final String ACTION_STOP = "cn.mlcia.archsdr.pnc380.STOP";
    private static final String CHANNEL_ID = "arch_sdr_playback";
    private static final int NOTIFICATION_ID = 1001;
    private static final int SAMPLE_RATE = 48000;
    private static final int CHANNEL_MASK = AudioFormat.CHANNEL_OUT_MONO;
    private static final int ENCODING = AudioFormat.ENCODING_PCM_16BIT;
    private static final int PREBUFFER_BYTES = 4800; // 200 ms; equal to the gateway preroll.
    private static final int STREAM_READ_BYTES = 4096;
    private static final double BASE_OUTPUT_GAIN = 0.125;
    private static final String PREF_NAME = "arch_sdr_pnc";
    private static final String PREF_STREAM_URL = "playback_stream_url";
    private static final String PREF_STREAM_TITLE = "playback_stream_title";
    private static final String PREF_STREAM_SUBTITLE = "playback_stream_subtitle";

    static float listeningGain(Context context) {
        int gainDb = context.getSharedPreferences("arch_sdr_pnc", Context.MODE_PRIVATE)
                .getInt("audio_gain_db", 0);
        double baseGain = DeviceProfile.detect(context).audioBaseGain();
        return (float) (baseGain * Math.pow(10.0, gainDb / 20.0));
    }

    public interface Listener {
        void onPlaybackState(String message, boolean playing);
        void onRecordingState(boolean recording, String message);
    }

    public final class LocalBinder extends Binder {
        public SdrPlaybackService getService() { return SdrPlaybackService.this; }
    }

    private final LocalBinder binder = new LocalBinder();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Listener listener;
    private volatile boolean running;
    private volatile int generation;
    private volatile boolean playing;
    private volatile int pipelineEpoch;
    private volatile boolean squelchEnabled;
    private long levelWindowStart;
    private int levelPeakIn;
    private int levelPeakOut;
    private long diagPcmBytes;
    private AudioTrack audioTrack;
    private volatile HttpURLConnection activeConnection;
    private Thread streamThread;
    private String streamUrl;
    private String title = "ARCH-SDR";
    private String subtitle = "OpenWebRX+";
    private float volume = 1f;
    private volatile int gainDb = 0;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private AudioManager audioManager;
    private SdrRecorder recorder;
    private AudioManager.OnAudioFocusChangeListener focusListener;

    @Override public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        recorder = new SdrRecorder(this, this::notifyRecordingState);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ARCH-SDR:Playback");
        wakeLock.setReferenceCounted(false);
        WifiManager wifiManager = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wifiManager != null) {
            wifiLock = wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ARCH-SDR:WiFi");
            wifiLock.setReferenceCounted(false);
        }
        gainDb = getSharedPreferences("arch_sdr_pnc", Context.MODE_PRIVATE).getInt("audio_gain_db", 0);
        getSharedPreferences("arch_sdr_pnc", Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener((prefs, key) -> {
                    if ("audio_gain_db".equals(key)) {
                        setGainDb(prefs.getInt(key, 0));
                        diag("gain changed db=" + gainDb);
                    }
                });
        focusListener = change -> {
            // Keep the SDR stream alive when another app briefly takes audio focus.
            // The user's explicit Exit action is the only path that stops playback.
        };
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            shutdownPlayback();
            return START_NOT_STICKY;
        }
        if (intent != null) {
            startForeground(NOTIFICATION_ID, buildNotification());
            return START_STICKY;
        }

        // Android recreated the service after a process kill. Restore the last
        // user-selected stream so playback resumes without opening the UI.
        restorePersistedSession();
        if (streamUrl == null || streamUrl.isEmpty()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, buildNotification());
        if (!running || streamThread == null || !streamThread.isAlive()) {
            startStreaming();
        }
        return START_STICKY;
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        // Swiping the task away must not stop audio. Explicit Exit clears the
        // persisted session before stopping the service.
        persistSession();
        if (streamUrl != null && !streamUrl.isEmpty()) {
            startForeground(NOTIFICATION_ID, buildNotification());
        }
        super.onTaskRemoved(rootIntent);
    }

    @Override public IBinder onBind(Intent intent) {
        return binder;
    }

    public void setListener(Listener value) {
        listener = value;
    }

    public void setVolume(float value) {
        // AudioTrack is owned by the stream thread on PNC380/Android 7.
        volume = Math.max(0f, Math.min(1f, value));
    }

    public void setGainDb(int db) {
        gainDb = Math.max(-30, Math.min(30, db));
    }

    private void persistSession() {
        if (streamUrl == null || streamUrl.isEmpty()) return;
        getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                .putString(PREF_STREAM_URL, streamUrl)
                .putString(PREF_STREAM_TITLE, title)
                .putString(PREF_STREAM_SUBTITLE, subtitle)
                .apply();
    }

    private void restorePersistedSession() {
        SharedPreferences prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        streamUrl = prefs.getString(PREF_STREAM_URL, "");
        title = prefs.getString(PREF_STREAM_TITLE, "ARCH-SDR");
        subtitle = prefs.getString(PREF_STREAM_SUBTITLE, "OpenWebRX+");
    }

    private void clearPersistedSession() {
        getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                .remove(PREF_STREAM_URL)
                .remove(PREF_STREAM_TITLE)
                .remove(PREF_STREAM_SUBTITLE)
                .apply();
    }

    public boolean isPlaying() {
        return running && playing;
    }

    public void prepareForTuning() {
        pipelineEpoch++;
    }

    public void setSquelchEnabled(boolean enabled) {
        squelchEnabled = enabled;
    }

    public void setRecordingEnabled(boolean enabled) {
        if (recorder != null) recorder.setEnabled(enabled);
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification());
    }

    public void setRecordingContext(String frequency, String channelName, String mode,
                                    boolean continuous) {
        if (recorder != null) recorder.setContext(frequency, channelName, mode, continuous);
    }

    public void updateNowPlaying(String newTitle, String newSubtitle) {
        title = newTitle == null ? "ARCH-SDR" : newTitle;
        subtitle = newSubtitle == null ? "OpenWebRX+" : newSubtitle;
        persistSession();
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification());
    }

    public synchronized void suspendForReview() {
        stopWorkerOnly();
        state("录音回放中", false);
    }

    public synchronized void resumeAfterReview() {
        if (!running && streamUrl != null && !streamUrl.isEmpty()) startStreaming();
    }

    public synchronized void play(String url, String newTitle, String newSubtitle) {
        if (url == null || url.isEmpty()) {
            state("音频地址无效", false);
            return;
        }
        streamUrl = url;
        title = newTitle == null ? "ARCH-SDR" : newTitle;
        subtitle = newSubtitle == null ? "OpenWebRX+" : newSubtitle;
        persistSession();
        startForeground(NOTIFICATION_ID, buildNotification());
        if (running && streamThread != null && streamThread.isAlive()) {
            state(isPlaying() ? "播放中" : "正在连接音频", isPlaying());
            return;
        }
        startStreaming();
    }

    private synchronized void startStreaming() {
        stopWorkerOnly();
        final int localGeneration = ++generation;
        running = true;
        diag("start generation=" + localGeneration + " url=" + streamUrl);
        state("正在连接音频", false);
        streamThread = new Thread(() -> streamLoop(localGeneration), "ARCH-SDR-PCM");
        streamThread.start();
    }

    private void streamLoop(int localGeneration) {
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO); }
        catch (Throwable ignored) {}
        acquireWakeLock();
        requestAudioFocus();
        prepareTerminalAudio();
        while (running && localGeneration == generation) {
            HttpURLConnection connection = null;
            AudioTrack activeTrack = null;
            try {
                URL url = new URL(streamUrl);
                connection = (HttpURLConnection) url.openConnection();
                activeConnection = connection;
                connection.setConnectTimeout(5000);
                // No audio bytes are sent while squelch is closed. Keep the
                // HTTP stream open so the first signal can play immediately.
                connection.setReadTimeout(60000);
                connection.setUseCaches(false);
                connection.setRequestProperty("User-Agent", "ARCH-SDR-Hytera/0.6.2");
                connection.setRequestProperty("Accept", "audio/adpcm");
                String auth = GatewayClient.authHeader();
                if (auth != null && !auth.isEmpty()) connection.setRequestProperty("Authorization", auth);
                int code = connection.getResponseCode();
                Log.i("ARCH-SDR-AUDIO", "stream HTTP " + code + " type="
                        + DeviceProfile.detect(this).audioStreamType());
                diag("HTTP " + code + " streamType=" + DeviceProfile.detect(this).audioStreamType());
                if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);

                InputStream input = new BufferedInputStream(connection.getInputStream(), 8192);
                state(squelchEnabled ? "静噪待机" : "正在连接音频", false);
                AdpcmDecoder decoder = new AdpcmDecoder();
                byte[] prebuffer = new byte[PREBUFFER_BYTES];
                int filled = readFully(input, prebuffer, localGeneration);
                if (filled < PREBUFFER_BYTES) throw new IllegalStateException("音频预缓冲不足");
                byte[] decoded = decoder.decode(prebuffer, filled);
                Log.i("ARCH-SDR-AUDIO", "prebuffer adpcm=" + filled + " pcm=" + decoded.length);
                diag("prebuffer adpcm=" + filled + " pcm=" + decoded.length);
                if (decoded.length == 0) throw new IllegalStateException("ADPCM 同步失败");

                AudioTrack track = createTrack();
                activeTrack = track;
                if (localGeneration != generation || !running) break;
                audioTrack = track;
                int localPipelineEpoch = pipelineEpoch;
                track.setStereoVolume(volume, volume);
                writeAll(track, decoded, decoded.length);
                track.play();
                playing = true;
                diag("track playing");
                state("播放中", true);

                byte[] buffer = new byte[STREAM_READ_BYTES];
                while (running && localGeneration == generation) {
                    int read = input.read(buffer);
                    if (read < 0) throw new IllegalStateException("音频流结束");
                    if (read == 0) continue;
                    if (localPipelineEpoch != pipelineEpoch) {
                        localPipelineEpoch = pipelineEpoch;
                        // Keep the hardware track and its 600 ms jitter buffer
                        // running. Flushing here starves the Hytera voice path
                        // and causes an audible dropout after every retune.
                        decoder = new AdpcmDecoder();
                    }
                    byte[] pcm = decoder.decode(buffer, read);
                    if (pcm.length > 0) writeAll(track, pcm, pcm.length);
                }
            } catch (java.net.SocketTimeoutException timeout) {
                Log.w("ARCH-SDR-AUDIO", "stream timeout", timeout);
                diag("stream timeout");
                if (running && localGeneration == generation) {
                    state(squelchEnabled ? "静噪待机" : "音频连接超时，正在重连", false);
                }
            } catch (Throwable error) {
                Log.w("ARCH-SDR-AUDIO", "stream failure", error);
                diag("stream failure " + error);
                if (running && localGeneration == generation) {
                    state("音频断线，正在重连", false);
                    sleepQuietly(300);
                }
            } finally {
                diag("stream closed running=" + running + " generation=" + localGeneration);
                playing = false;
                if (audioTrack == activeTrack) audioTrack = null;
                releaseTrack(activeTrack);
                if (activeConnection == connection) activeConnection = null;
                if (connection != null) connection.disconnect();
            }
        }
        clearTerminalAudio();
        releaseAudioFocus();
        releaseWakeLock();
    }

    private AudioTrack createTrack() {
        int min = AudioTrack.getMinBufferSize(SAMPLE_RATE, CHANNEL_MASK, ENCODING);
        if (min <= 0) min = 3840;
        int bufferBytes = Math.max(min * 2, 57600); // At least 600 ms at 48 kHz PCM16.
        AudioTrack track = new AudioTrack(
                DeviceProfile.detect(this).audioStreamType(),
                SAMPLE_RATE,
                CHANNEL_MASK,
                ENCODING,
                bufferBytes,
                AudioTrack.MODE_STREAM);
        if (track.getState() != AudioTrack.STATE_INITIALIZED) {
            releaseTrack(track);
            throw new IllegalStateException("AudioTrack 初始化失败");
        }
        return track;
    }

    private int readFully(InputStream input, byte[] buffer, int localGeneration) throws Exception {
        int total = 0;
        while (total < buffer.length && running && localGeneration == generation) {
            int read = input.read(buffer, total, buffer.length - total);
            if (read < 0) break;
            total += read;
        }
        return total;
    }

    private void writeAll(AudioTrack track, byte[] buffer, int length) {
        if (recorder != null && length > 0) recorder.append(buffer, length);
        byte[] output = buffer;
        double gain = DeviceProfile.detect(this).audioBaseGain() * Math.pow(10.0, gainDb / 20.0);
        if (length >= 2) {
            output = new byte[length];
            for (int i = 0; i + 1 < length; i += 2) {
                short sample = (short) ((buffer[i] & 0xFF) | (buffer[i + 1] << 8));
                int value = (int) Math.round(sample * gain);
                value = Math.max(-32768, Math.min(32767, value));
                levelPeakIn = Math.max(levelPeakIn, Math.abs((int) sample));
                levelPeakOut = Math.max(levelPeakOut, Math.abs(value));
                output[i] = (byte) value;
                output[i + 1] = (byte) (value >> 8);
            }
        }
        long now = SystemClock.elapsedRealtime();
        if (levelWindowStart == 0L) levelWindowStart = now;
        diagPcmBytes += length;
        if (now - levelWindowStart >= 5000L && levelPeakIn > 0) {
            Log.i("ARCH-SDR-AUDIO", "gain=" + gain + " peakIn=" + levelPeakIn
                    + " peakOut=" + levelPeakOut + " ratio="
                    + ((double) levelPeakOut / (double) levelPeakIn));
            diag("pcm total=" + diagPcmBytes + " peakIn=" + levelPeakIn + " peakOut=" + levelPeakOut);
            levelWindowStart = now;
            levelPeakIn = 0;
            levelPeakOut = 0;
        }
        long writeStart = SystemClock.elapsedRealtime();
        int offset = 0;
        while (offset < length && running) {
            int written = track.write(output, offset, length - offset);
            if (written < 0) throw new IllegalStateException("AudioTrack 写入失败 " + written);
            if (written == 0) sleepQuietly(5);
            else offset += written;
        }
        if (SystemClock.elapsedRealtime() - levelWindowStart >= 5000L) {
            Log.i("ARCH-SDR-AUDIO", "pcm_write bytes=" + length + " ms="
                    + (SystemClock.elapsedRealtime() - writeStart));
        }
    }

    private synchronized void stopWorkerOnly() {
        running = false;
        generation++;
        // PNC380 Android 7 can abort if AudioTrack is paused/released from a
        // different thread while write() is active. The stream worker owns the
        // track and releases it in streamLoop's finally block.
        HttpURLConnection connection = activeConnection;
        activeConnection = null;
        if (connection != null) {
            try { connection.disconnect(); } catch (Throwable ignored) {}
        }
        Thread old = streamThread;
        streamThread = null;
        if (old != null) old.interrupt();
        if (old != null && old != Thread.currentThread()) {
            try { old.join(700); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        releaseAudioFocus();
        releaseWakeLock();
    }

    private void prepareTerminalAudio() {
        if (audioManager == null) return;
        DeviceProfile profile = DeviceProfile.detect(this);
        if (!profile.usesVendorVoiceParameters()) {
            try { audioManager.setMode(AudioManager.MODE_NORMAL); } catch (Throwable ignored) {}
            return;
        }
        try { audioManager.setParameters("poc_status=halfduplex"); } catch (Throwable ignored) {}
        try { audioManager.setParameters("dream_mono=1"); } catch (Throwable ignored) {}
    }

    private void clearTerminalAudio() {
        if (audioManager == null) return;
        DeviceProfile profile = DeviceProfile.detect(this);
        if (!profile.usesVendorVoiceParameters()) return;
        try { audioManager.setParameters("poc_status=off"); } catch (Throwable ignored) {}
        try { audioManager.setParameters("dream_mono=0"); } catch (Throwable ignored) {}
    }

    public synchronized void shutdownPlayback() {
        clearPersistedSession();
        if (recorder != null) recorder.setEnabled(false);
        stopWorkerOnly();
        clearTerminalAudio();
        diag("shutdown requested");
        state("已停止", false);
        stopForeground(true);
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.cancel(NOTIFICATION_ID);
        stopSelf();
    }

    private void releaseTrack(AudioTrack track) {
        if (track == null) return;
        try { track.pause(); } catch (Throwable ignored) {}
        try { track.flush(); } catch (Throwable ignored) {}
        try { track.stop(); } catch (Throwable ignored) {}
        try { track.release(); } catch (Throwable ignored) {}
    }

    private void acquireWakeLock() {
        if (wakeLock != null) try { wakeLock.acquire(); } catch (Throwable ignored) {}
        if (wifiLock != null) try { wifiLock.acquire(); } catch (Throwable ignored) {}
    }

    private void releaseWakeLock() {
        if (wifiLock != null && wifiLock.isHeld()) try { wifiLock.release(); } catch (Throwable ignored) {}
        if (wakeLock != null && wakeLock.isHeld()) try { wakeLock.release(); } catch (Throwable ignored) {}
    }

    private void requestAudioFocus() {
        if (audioManager == null) return;
        try {
            audioManager.requestAudioFocus(focusListener, DeviceProfile.detect(this).audioStreamType(),
                    AudioManager.AUDIOFOCUS_GAIN);
        } catch (Throwable ignored) {}
    }

    private void releaseAudioFocus() {
        if (audioManager == null) return;
        try { audioManager.abandonAudioFocus(focusListener); } catch (Throwable ignored) {}
    }

    private synchronized void diag(String message) {
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) return;
            if (!dir.exists()) dir.mkdirs();
            File file = new File(dir, "audio-diagnostics.log");
            if (file.length() > 262144L) {
                File old = new File(dir, "audio-diagnostics.old.log");
                if (old.exists()) old.delete();
                file.renameTo(old);
            }
            try (FileOutputStream out = new FileOutputStream(file, true)) {
                String line = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.US)
                        .format(new java.util.Date()) + " " + message + "\n";
                out.write(line.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {}
    }

    private void state(String message, boolean playing) {
        Listener current = listener;
        if (current != null) main.post(() -> current.onPlaybackState(message, playing));
    }

    private void notifyRecordingState(boolean recording, String message) {
        Listener current = listener;
        if (current != null) main.post(() -> current.onRecordingState(recording, message));
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, SdrPlaybackService.class).setAction(ACTION_STOP);
        PendingIntent stopAction = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(subtitle + (recorder != null && recorder.isEnabled() ? " · 录音中" : ""))
                .setContentIntent(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(android.R.drawable.ic_media_pause, "停止", stopAction)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "ARCH-SDR 播放", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("SDR 音频播放状态");
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    private void sleepQuietly(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }

    @Override public void onDestroy() {
        if (recorder != null) recorder.shutdown();
        stopWorkerOnly();
        super.onDestroy();
    }
}




