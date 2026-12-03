package cn.mlcia.archsdr.pnc380;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.core.content.ContextCompat;

public final class SdrPlayer {
    public interface Listener {
        void onPlaybackState(String message, boolean playing);
        void onRecordingState(boolean recording, String message);
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            binding = false;
            bound = true;
            service = ((SdrPlaybackService.LocalBinder) binder).getService();
            if (closing) {
                service.setListener(null);
                service.shutdownPlayback();
                return;
            }
            service.setListener(new SdrPlaybackService.Listener() {
                @Override public void onPlaybackState(String message, boolean playing) {
                    Listener current = listener;
                    if (current != null) main.post(() -> current.onPlaybackState(message, playing));
                }

                @Override public void onRecordingState(boolean recording, String message) {
                    if (!recording) recordingEnabled = false;
                    Listener current = listener;
                    if (current != null) main.post(() -> current.onRecordingState(recording, message));
                }
            });
            service.setVolume(volume);
            service.setGainDb(gainDb);
            service.setSquelchEnabled(squelchEnabled);
            service.setRecordingContext(recordingFrequency, recordingName, recordingMode, recordingContinuous);
            service.setRecordingEnabled(recordingEnabled);
            applyPending();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            bound = false;
            service = null;
            state("播放器已断开", false);
        }
    };

    private Listener listener;
    private SdrPlaybackService service;
    private boolean bound;
    private boolean binding;
    private boolean closing;
    private String pendingUrl;
    private String pendingTitle;
    private String pendingSubtitle;
    private float volume = 1f;
    private int gainDb = 0;
    private boolean squelchEnabled;
    private boolean recordingEnabled;
    private String recordingFrequency = "";
    private String recordingName = "";
    private String recordingMode = "";
    private boolean recordingContinuous;

    public SdrPlayer(Context context) {
        this.context = context.getApplicationContext();
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void play(String url, String title, String subtitle) {
        pendingUrl = url;
        pendingTitle = title;
        pendingSubtitle = subtitle;
        ensureBound();
        applyPending();
    }

    public void setVolume(float value) {
        volume = Math.max(0f, Math.min(1f, value));
        if (service != null) service.setVolume(volume);
    }

    public void setGainDb(int db) {
        gainDb = Math.max(-30, Math.min(30, db));
        if (service != null) service.setGainDb(gainDb);
    }

    public boolean isPlaying() {
        return service != null && service.isPlaying();
    }

    public void prepareForTuning() {
        if (service != null) service.prepareForTuning();
    }

    public void setSquelchEnabled(boolean enabled) {
        squelchEnabled = enabled;
        if (service != null) service.setSquelchEnabled(enabled);
    }

    public void setRecordingContext(String frequency, String name, String mode, boolean continuous) {
        recordingFrequency = frequency == null ? "" : frequency;
        recordingName = name == null ? "" : name;
        recordingMode = mode == null ? "" : mode;
        recordingContinuous = continuous;
        if (service != null) {
            service.setRecordingContext(recordingFrequency, recordingName, recordingMode, recordingContinuous);
        }
    }

    public void setRecordingEnabled(boolean enabled) {
        recordingEnabled = enabled;
        if (service != null) service.setRecordingEnabled(enabled);
    }

    public boolean isRecordingEnabled() {
        return recordingEnabled;
    }

    private void ensureBound() {
        if (closing || bound || binding) return;
        binding = true;
        Intent intent = new Intent(context, SdrPlaybackService.class);
        intent.setAction(SdrPlaybackService.ACTION_PLAY);
        try {
            ContextCompat.startForegroundService(context, intent);
            if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) {
                binding = false;
                state("播放器启动失败", false);
            }
        } catch (Throwable t) {
            binding = false;
            state("播放器启动失败", false);
        }
    }

    private void applyPending() {
        if (closing || service == null || pendingUrl == null) return;
        if (service.isPlaying()) {
            service.updateNowPlaying(pendingTitle, pendingSubtitle);
            state("播放中", true);
            return;
        }
        service.play(pendingUrl, pendingTitle, pendingSubtitle);
    }

    private void state(String message, boolean playing) {
        Listener current = listener;
        if (current != null) main.post(() -> current.onPlaybackState(message, playing));
    }

    public synchronized void shutdown() {
        closing = true;
        pendingUrl = null;
        pendingTitle = null;
        pendingSubtitle = null;
        listener = null;
        if (service != null) {
            service.setListener(null);
            service.shutdownPlayback();
        }
        if (bound || binding) {
            try { context.unbindService(connection); } catch (Throwable ignored) {}
        }
        bound = false;
        binding = false;
        service = null;
        try { context.stopService(new Intent(context, SdrPlaybackService.class)); } catch (Throwable ignored) {}
    }

    public synchronized void release() {
        listener = null;
        if (service != null) service.setListener(null);
        if (bound || binding) {
            try { context.unbindService(connection); } catch (Throwable ignored) {}
        }
        bound = false;
        binding = false;
        service = null;
    }
}
