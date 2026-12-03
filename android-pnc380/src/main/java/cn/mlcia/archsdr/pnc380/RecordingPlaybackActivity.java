package cn.mlcia.archsdr.pnc380;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class RecordingPlaybackActivity extends Activity {
    private static final int BG = Color.rgb(238, 244, 250);
    private static final int CARD = Color.WHITE;
    private static final int TEXT = Color.rgb(23, 43, 58);
    private static final int SUB = Color.rgb(91, 112, 128);
    private static final int ACCENT = Color.rgb(15, 118, 178);
    private static final int FOCUS = Color.rgb(255, 133, 20);
    private static final int BORDER = Color.rgb(198, 215, 228);

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<TextView> rows = new ArrayList<>();
    private LinearLayout list;
    private TextView status;
    private TextView progress;
    private TextView playButton;
    private TextView stopButton;
    private TextView backButton;
    private File selectedFile;
    private MediaPlayer player;
    private boolean prepared;
    private SdrPlaybackService playbackService;
    private boolean bound;
    private File pendingFile;
    private DeviceProfile profile;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            bound = true;
            playbackService = ((SdrPlaybackService.LocalBinder) binder).getService();
            playbackService.suspendForReview();
            if (pendingFile != null) {
                File file = pendingFile;
                pendingFile = null;
                playFile(file);
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            bound = false;
            playbackService = null;
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        profile = DeviceProfile.detect(this);
        DeviceProfile.applyOrientation(this, profile);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.rgb(8, 24, 39));
        getWindow().setNavigationBarColor(Color.rgb(8, 24, 39));
        buildUi();
        loadRecordings();
        bindService(new Intent(this, SdrPlaybackService.class), connection, Context.BIND_AUTO_CREATE);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(d(4, 10), d(2, 5), d(4, 10), d(2, 5));
        setContentView(root);

        TextView title = text("录音回放", ts(19, 25), TEXT, true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(title, new LinearLayout.LayoutParams(-1, d(30, 46)));

        status = text("选择一条录音", ts(13, 16), SUB, true);
        status.setSingleLine(true);
        status.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(status, new LinearLayout.LayoutParams(-1, d(23, 34)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setFocusable(false);
        scroll.setBackgroundColor(BG);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(d(1, 4), d(1, 4), d(1, 4), d(1, 4));
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));

        progress = text("00:00 / 00:00", ts(12, 15), SUB, true);
        progress.setGravity(Gravity.CENTER);
        root.addView(progress, new LinearLayout.LayoutParams(-1, d(20, 30)));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(d(2, 6), d(2, 6), d(2, 6), d(2, 6));
        controls.setBackgroundColor(Color.rgb(217, 230, 240));
        root.addView(controls, new LinearLayout.LayoutParams(-1, d(38, 58)));

        playButton = button("播放");
        playButton.setOnClickListener(v -> togglePlayback());
        controls.addView(playButton, weight());

        stopButton = button("停止");
        stopButton.setOnClickListener(v -> stopPlayback());
        controls.addView(stopButton, weight());

        backButton = button("返回");
        backButton.setOnClickListener(v -> finish());
        controls.addView(backButton, weight());

        wireControls();
    }

    private void loadRecordings() {
        list.removeAllViews();
        rows.clear();
        File directory = new SdrRecorder(this, null).findRecordingDirectory();
        File[] files = directory == null ? null : directory.listFiles((dir, name) ->
                name.toLowerCase(Locale.US).endsWith(".wav"));
        if (files != null) {
            Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        }
        if (files == null || files.length == 0) {
            TextView empty = text("暂无录音文件", ts(15, 19), SUB, false);
            empty.setGravity(Gravity.CENTER);
            list.addView(empty, new LinearLayout.LayoutParams(-1, d(54, 90)));
            status.setText("录音目录为空");
            playButton.setEnabled(false);
            stopButton.setEnabled(false);
            backButton.requestFocus();
            return;
        }
        for (File file : files) {
            TextView row = text(file.getName(), ts(13, 16), TEXT, false);
            row.setId(View.generateViewId());
            row.setTag(file);
            row.setSingleLine(true);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(d(7, 12), 0, d(7, 12), 0);
            row.setFocusable(true);
            row.setClickable(true);
            row.setBackground(rowBackground(file.equals(selectedFile)));
            row.setContentDescription(file.getName());
            row.setOnClickListener(v -> selectFile(file));
            list.addView(row, new LinearLayout.LayoutParams(-1, d(34, 52)));
            rows.add(row);
        }
        status.setText("共 " + files.length + " 个录音文件");
        wireRows();
        wireControls();
        ui.post(() -> rows.get(0).requestFocus());
    }

    private void selectFile(File file) {
        if (selectedFile != null && selectedFile.equals(file) && prepared) {
            togglePlayback();
            return;
        }
        selectedFile = file;
        for (TextView row : rows) {
            Object tagged = row.getTag();
            File current = tagged instanceof File ? (File) tagged : null;
            row.setBackground(rowBackground(file.equals(current)));
        }
        pendingFile = file;
        if (bound && playbackService != null) {
            pendingFile = null;
            playFile(file);
        } else {
            status.setText("准备回放…");
        }
    }

    private void playFile(File file) {
        releasePlayer();
        selectedFile = file;
        try {
            player = new MediaPlayer();
            player.setAudioStreamType(DeviceProfile.detect(this).audioStreamType());
            float playbackGain = SdrPlaybackService.listeningGain(this);
            player.setVolume(playbackGain, playbackGain);
            Log.i("ARCH-SDR-PLAYBACK", "recording playback gain=" + playbackGain);
            player.setDataSource(file.getAbsolutePath());
            player.prepare();
            prepared = true;
            player.setOnCompletionListener(mp -> {
                playButton.setText("播放");
                progress.setText(formatMs(mp.getDuration()) + " / " + formatMs(mp.getDuration()));
                status.setText("播放完成");
            });
            player.setOnErrorListener((mp, what, extra) -> {
                status.setText("录音播放失败");
                Toast.makeText(this, "录音播放失败", Toast.LENGTH_SHORT).show();
                return true;
            });
            player.start();
            playButton.setText("暂停");
            status.setText("播放中：" + file.getName());
            startProgress();
        } catch (Throwable error) {
            releasePlayer();
            status.setText("录音播放失败：" + error.getMessage());
            Toast.makeText(this, status.getText(), Toast.LENGTH_LONG).show();
        }
    }

    private void togglePlayback() {
        if (player == null || !prepared) {
            if (selectedFile != null) playFile(selectedFile);
            return;
        }
        if (player.isPlaying()) {
            player.pause();
            playButton.setText("播放");
            status.setText("已暂停");
        } else {
            player.start();
            playButton.setText("暂停");
            status.setText("播放中：" + selectedFile.getName());
            startProgress();
        }
    }

    private void stopPlayback() {
        releasePlayer();
        playButton.setText("播放");
        progress.setText("00:00 / 00:00");
        status.setText(selectedFile == null ? "选择一条录音" : "已停止");
    }

    private void startProgress() {
        ui.removeCallbacks(progressTick);
        ui.post(progressTick);
    }

    private final Runnable progressTick = new Runnable() {
        @Override public void run() {
            if (player != null && prepared) {
                try {
                    progress.setText(formatMs(player.getCurrentPosition()) + " / " + formatMs(player.getDuration()));
                } catch (Throwable ignored) {}
                ui.postDelayed(this, 500);
            }
        }
    };

    private void releasePlayer() {
        ui.removeCallbacks(progressTick);
        if (player != null) {
            try { player.stop(); } catch (Throwable ignored) {}
            try { player.release(); } catch (Throwable ignored) {}
        }
        player = null;
        prepared = false;
    }

    private void wireRows() {
        for (int i = 0; i < rows.size(); i++) {
            TextView row = rows.get(i);
            row.setNextFocusLeftId(row.getId());
            row.setNextFocusRightId(row.getId());
            if (i > 0) row.setNextFocusUpId(rows.get(i - 1).getId());
            else row.setNextFocusUpId(row.getId());
            if (i + 1 < rows.size()) row.setNextFocusDownId(rows.get(i + 1).getId());
            else row.setNextFocusDownId(playButton.getId());
        }
    }

    private void wireControls() {
        playButton.setId(View.generateViewId());
        stopButton.setId(View.generateViewId());
        backButton.setId(View.generateViewId());
        playButton.setNextFocusLeftId(playButton.getId());
        playButton.setNextFocusRightId(stopButton.getId());
        playButton.setNextFocusDownId(playButton.getId());
        stopButton.setNextFocusLeftId(playButton.getId());
        stopButton.setNextFocusRightId(backButton.getId());
        stopButton.setNextFocusDownId(stopButton.getId());
        backButton.setNextFocusLeftId(stopButton.getId());
        backButton.setNextFocusRightId(backButton.getId());
        backButton.setNextFocusDownId(backButton.getId());
        View up = rows.isEmpty() ? playButton : rows.get(rows.size() - 1);
        playButton.setNextFocusUpId(up.getId());
        stopButton.setNextFocusUpId(up.getId());
        backButton.setNextFocusUpId(up.getId());
    }

    @Override protected void onDestroy() {
        releasePlayer();
        if (bound && playbackService != null) {
            playbackService.resumeAfterReview();
        }
        if (bound) {
            try { unbindService(connection); } catch (Throwable ignored) {}
        }
        bound = false;
        playbackService = null;
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        finish();
    }

    private StateListDrawable rowBackground(boolean selected) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, rounded(Color.rgb(255, 239, 215), FOCUS, 2));
        states.addState(new int[]{}, rounded(selected ? Color.rgb(218, 239, 252) : CARD,
                selected ? ACCENT : BORDER, 1));
        return states;
    }

    private GradientDrawable rounded(int fill, int stroke, int widthDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(6));
        d.setStroke(Math.max(1, dp(widthDp)), stroke);
        return d;
    }

    private TextView button(String label) {
        TextView view = text(label, ts(14, 18), TEXT, true);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setFocusable(true);
        view.setClickable(true);
        view.setId(View.generateViewId());
        view.setBackground(rowBackground(false));
        return view;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, d(32, 48), 1f);
        params.setMargins(dp(2), 0, dp(2), 0);
        return params;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) view.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return view;
    }

    private String formatMs(int ms) {
        int total = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60);
    }

    private int d(int compactDp, int touchDp) {
        return dp(profile != null && profile.isTouchOptimized() ? touchDp * profile.uiScale : compactDp);
    }

    private float ts(float compactSp, float touchSp) {
        return profile != null && profile.isTouchOptimized() ? touchSp * profile.uiScale : compactSp;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
