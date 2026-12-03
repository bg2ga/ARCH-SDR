package cn.mlcia.archsdr.pnc380;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SettingsActivity extends Activity {
    private static final String OTA_URL = "https://hljrsa.cn:50113/releases/ota/arch-sdr-pnc380-version.json";
    private static final String APK_MIME = "application/vnd.android.package-archive";
    private static final int BG = Color.rgb(238, 244, 250);
    private static final int CARD = Color.WHITE;
    private static final int TEXT = Color.rgb(23, 43, 58);
    private static final int SUB = Color.rgb(91, 112, 128);
    private static final int ACCENT = Color.rgb(15, 118, 178);
    private static final int FOCUS = Color.rgb(255, 133, 20);
    private static final int BORDER = Color.rgb(198, 215, 228);

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SettingRow recordingRow;
    private SettingRow squelchThresholdRow;
    private SettingRow audioGainRow;
    private SettingRow callsignRow;
    private SettingRow gridRow;
    private SettingRow updateRow;
    private SettingRow storageRow;
    private SettingRow aboutRow;
    private TextView backRow;
    private TextView statusText;
    private int squelchOffsetDb;
    private int audioGainDb;
    private String stationCallsign;
    private String stationGrid;
    private DeviceProfile profile;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        profile = DeviceProfile.detect(this);
        DeviceProfile.applyOrientation(this, profile);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.rgb(8, 24, 39));
        getWindow().setNavigationBarColor(Color.rgb(8, 24, 39));
        squelchOffsetDb = getSharedPreferences("arch_sdr_pnc", MODE_PRIVATE)
                .getInt("squelch_offset_db", 0);
        audioGainDb = getSharedPreferences("arch_sdr_pnc", MODE_PRIVATE)
                .getInt("audio_gain_db", 0);
        stationCallsign = getSharedPreferences("arch_sdr_pnc", MODE_PRIVATE)
                .getString("station_callsign", "");
        stationGrid = getSharedPreferences("arch_sdr_pnc", MODE_PRIVATE)
                .getString("station_grid", "");
        buildUi();
        loadServerState();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(d(4, 10), d(2, 5), d(4, 10), d(2, 5));
        setContentView(root);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(header, new LinearLayout.LayoutParams(-1, d(31, 46)));

        TextView title = text("设置", ts(22, 27), TEXT, true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, -1, 1f));

        statusText = text("正在读取…", ts(13, 16), SUB, true);
        statusText.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        statusText.setSingleLine(true);
        header.addView(statusText, new LinearLayout.LayoutParams(d(155, 190), -1));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setFocusable(false);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));

        list.addView(sectionHeader("音频"), sectionParams());
        squelchThresholdRow = settingRow("静噪门限", squelchThresholdLabel());
        squelchThresholdRow.setOnClickListener(v -> showSquelchThresholdDialog());
        list.addView(squelchThresholdRow, rowParams());

        audioGainRow = settingRow("音频增益", audioGainLabel());
        audioGainRow.setOnClickListener(v -> showAudioGainDialog());
        list.addView(audioGainRow, rowParams());

        list.addView(sectionHeader("数字解码"), sectionParams());
        callsignRow = settingRow("本台呼号", stationCallsignLabel());
        callsignRow.setOnClickListener(v -> showCallsignDialog());
        list.addView(callsignRow, rowParams());

        gridRow = settingRow("本台网格", stationGridLabel());
        gridRow.setOnClickListener(v -> showGridDialog());
        list.addView(gridRow, rowParams());

        list.addView(sectionHeader("录音"), sectionParams());
        recordingRow = settingRow("录音回放", "›");
        recordingRow.setOnClickListener(v -> startActivity(new Intent(this, RecordingPlaybackActivity.class)));
        list.addView(recordingRow, rowParams());

        storageRow = settingRow("录音文件", "读取中");
        storageRow.setOnClickListener(v -> showRecordingStorage());
        list.addView(storageRow, rowParams());

        list.addView(sectionHeader("系统"), sectionParams());
        updateRow = settingRow("在线升级", "检查");
        updateRow.setOnClickListener(v -> checkForUpdates());
        list.addView(updateRow, rowParams());

        aboutRow = settingRow("软件版本", currentVersionName());
        aboutRow.setOnClickListener(v -> showAbout());
        list.addView(aboutRow, rowParams());

        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER);
        bottom.setPadding(dp(2), dp(2), dp(2), dp(2));
        root.addView(bottom, new LinearLayout.LayoutParams(-1, d(38, 58)));
        backRow = row("返回");
        backRow.setGravity(Gravity.CENTER);
        backRow.setOnClickListener(v -> finish());
        bottom.addView(backRow, new LinearLayout.LayoutParams(-1, d(32, 50)));

        wireRows();
        updateStorageSummary();
        updateVersionRow();
        recordingRow.requestFocus();
        updateBackUpTarget();
    }

    private void wireRows() {
        SettingRow[] rows = {squelchThresholdRow, audioGainRow, callsignRow, gridRow, recordingRow, storageRow, updateRow, aboutRow};
        for (int i = 0; i < rows.length; i++) {
            SettingRow row = rows[i];
            row.setNextFocusLeftId(row.getId());
            row.setNextFocusRightId(row.getId());
            row.setNextFocusUpId(i > 0 ? rows[i - 1].getId() : row.getId());
            row.setNextFocusDownId(i + 1 < rows.length ? rows[i + 1].getId() : backRow.getId());
        }
        backRow.setNextFocusLeftId(backRow.getId());
        backRow.setNextFocusRightId(backRow.getId());
        backRow.setNextFocusDownId(backRow.getId());
        backRow.setNextFocusUpId(aboutRow.getId());
    }

    private void updateBackUpTarget() {
        backRow.setNextFocusUpId(aboutRow.getId());
    }

    private void loadServerState() {
        worker.execute(() -> {
            try {
                GatewayClient.state();
                ui.post(() -> {
                    squelchThresholdRow.setValue(squelchThresholdLabel());
                    statusText.setText(profile != null && profile.isTouchOptimized()
                            ? profile.model + " · 在线" : "服务器在线");
                });
            } catch (Exception error) {
                ui.post(() -> statusText.setText("服务器连接失败"));
            }
        });
    }

    private String squelchThresholdLabel() {
        String detail;
        if (squelchOffsetDb < 0) detail = "更灵敏";
        else if (squelchOffsetDb <= 3) detail = "标准";
        else if (squelchOffsetDb <= 9) detail = "较强抑制";
        else detail = "强抑制";
        return (squelchOffsetDb == 0 ? "自动" : String.format(Locale.US, "%+d dB", squelchOffsetDb))
                + " · " + detail;
    }

    private void showSquelchThresholdDialog() {
        final int[] values = {-6, -3, 0, 3, 6, 9, 12, 18};
        final String[] labels = {
                "-6 dB  更灵敏", "-3 dB", "0 dB  自动标准", "+3 dB",
                "+6 dB  较强抑制", "+9 dB", "+12 dB  强抑制", "+18 dB  最强"
        };
        int selected = 2;
        for (int i = 0; i < values.length; i++) if (values[i] == squelchOffsetDb) selected = i;
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("静噪门限偏移")
                .setSingleChoiceItems(labels, selected, null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getListView().setOnItemClickListener((parent, view, position, id) -> {
            squelchOffsetDb = values[position];
            getSharedPreferences("arch_sdr_pnc", MODE_PRIVATE).edit()
                    .putInt("squelch_offset_db", squelchOffsetDb).apply();
            squelchThresholdRow.setValue(squelchThresholdLabel());
            dialog.dismiss();
            worker.execute(() -> {
                try {
                    JSONObject state = GatewayClient.setSquelchOffset(squelchOffsetDb);
                    ui.post(() -> {
                        squelchThresholdRow.setValue(squelchThresholdLabel());
                        statusText.setText("静噪门限已更新");
                    });
                } catch (Exception error) {
                    ui.post(() -> {
                        statusText.setText("静噪门限设置失败");
                        Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        }));
        dialog.show();
    }

    private String stationCallsignLabel() {
        return stationCallsign == null || stationCallsign.trim().isEmpty() ? "未设置" : stationCallsign.trim();
    }

    private String stationGridLabel() {
        if (stationGrid == null || !Maidenhead.isValid(stationGrid)) return "未设置 · FT8/APRS";
        String grid = Maidenhead.normalize(stationGrid);
        String length = grid.length() == 4 ? "4位" : grid.length() == 6 ? "6位" : "8位";
        return grid + " · " + length;
    }

    private void showCallsignDialog() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(ts(18, 21));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        input.setHint("例如 BG2GA");
        input.setText(stationCallsign == null ? "" : stationCallsign);
        input.setSelection(input.getText().length());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(d(14, 18), d(4, 8), d(14, 18), 0);
        TextView hint = text("用于识别“呼叫本台/发给本台”，可留空。", ts(12, 14), SUB, false);
        hint.setPadding(0, 0, 0, d(4, 8));
        box.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        box.addView(input, new LinearLayout.LayoutParams(-1, d(38, 52)));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("本台呼号")
                .setView(box)
                .setNegativeButton("取消", null)
                .setNeutralButton("清除", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            Button clear = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            clear.setOnClickListener(v -> input.setText(""));
            save.setOnClickListener(v -> {
                String value = input.getText().toString().trim().toUpperCase(Locale.US);
                if (!value.isEmpty() && !value.matches("[A-Z0-9/]{3,16}")) {
                    Toast.makeText(this, "呼号格式不正确", Toast.LENGTH_SHORT).show();
                    return;
                }
                stationCallsign = value;
                getSharedPreferences("arch_sdr_pnc", MODE_PRIVATE).edit()
                        .putString("station_callsign", stationCallsign).apply();
                callsignRow.setValue(stationCallsignLabel());
                statusText.setText(value.isEmpty() ? "本台呼号已清除" : "本台呼号已保存");
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private void showGridDialog() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(ts(18, 21));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        input.setHint("例如 PN12 或 PN12ab");
        input.setText(stationGrid == null ? "" : stationGrid);
        input.setSelection(input.getText().length());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(d(14, 18), d(4, 8), d(14, 18), 0);
        TextView hint = text("Maidenhead 网格，支持4/6/8位；FT8 距离和 APRS 距离/方位都用它计算。", ts(12, 14), SUB, false);
        hint.setPadding(0, 0, 0, d(4, 8));
        box.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        box.addView(input, new LinearLayout.LayoutParams(-1, d(38, 52)));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("本台网格")
                .setView(box)
                .setNegativeButton("取消", null)
                .setNeutralButton("清除", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            Button clear = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            clear.setOnClickListener(v -> input.setText(""));
            save.setOnClickListener(v -> {
                String raw = input.getText().toString().trim();
                String value = Maidenhead.normalize(raw);
                if (!value.isEmpty() && !Maidenhead.isValid(value)) {
                    Toast.makeText(this, "网格格式不正确，例如 PN12ab", Toast.LENGTH_LONG).show();
                    return;
                }
                stationGrid = value;
                getSharedPreferences("arch_sdr_pnc", MODE_PRIVATE).edit()
                        .putString("station_grid", stationGrid).apply();
                gridRow.setValue(stationGridLabel());
                statusText.setText(value.isEmpty() ? "本台网格已清除" : "本台网格已保存");
                dialog.dismiss();
            });
        });
        dialog.show();
    }
    private String audioGainLabel() {
        if (audioGainDb == 0) return "0 dB · 正常";
        return String.format(Locale.US, "%+d dB", audioGainDb);
    }

    private void showAudioGainDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(d(8, 16), d(3, 8), d(8, 16), d(2, 4));

        final TextView value = text(audioGainLabel(), ts(22, 27), TEXT, true);
        value.setGravity(Gravity.CENTER);
        value.setIncludeFontPadding(false);
        box.addView(value, new LinearLayout.LayoutParams(-1, d(38, 50)));

        SeekBar seek = new SeekBar(this);
        seek.setMax(60);
        seek.setProgress(Math.max(0, Math.min(60, audioGainDb + 30)));
        seek.setKeyProgressIncrement(1);
        box.addView(seek, new LinearLayout.LayoutParams(-1, d(38, 48)));

        LinearLayout range = new LinearLayout(this);
        range.setOrientation(LinearLayout.HORIZONTAL);
        TextView low = text("-30 dB", ts(12, 14), SUB, false);
        TextView high = text("+30 dB", ts(12, 14), SUB, false);
        high.setGravity(Gravity.RIGHT);
        range.addView(low, new LinearLayout.LayoutParams(0, -1, 1f));
        range.addView(high, new LinearLayout.LayoutParams(0, -1, 1f));
        box.addView(range, new LinearLayout.LayoutParams(-1, d(20, 26)));

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("音频增益")
                .setView(box)
                .setNegativeButton("取消", null)
                .setNeutralButton("归零", null)
                .setPositiveButton("保存", null)
                .create();
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int db = progress - 30;
                value.setText(db == 0 ? "0 dB · 正常" : String.format(Locale.US, "%+d dB", db));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        dialog.setOnShowListener(ignored -> {
            Button neutral = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            neutral.setOnClickListener(v -> seek.setProgress(30));
            positive.setOnClickListener(v -> {
                audioGainDb = seek.getProgress() - 30;
                getSharedPreferences("arch_sdr_pnc", MODE_PRIVATE).edit()
                        .putInt("audio_gain_db", audioGainDb).apply();
                audioGainRow.setValue(audioGainLabel());
                statusText.setText("音频增益已更新");
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private void showRecordingStorage() {
        SdrRecorder recorder = new SdrRecorder(this, null);
        File directory = recorder.findRecordingDirectory();
        if (directory == null) {
            Toast.makeText(this, "录音目录不可用", Toast.LENGTH_LONG).show();
            return;
        }
        File[] files = directory.listFiles((dir, name) -> name.toLowerCase(Locale.US).endsWith(".wav"));
        int count = files == null ? 0 : files.length;
        new AlertDialog.Builder(this)
                .setTitle("录音存储")
                .setMessage("文件数：" + count + "\n\n" + directory.getAbsolutePath())
                .setPositiveButton("关闭", null)
                .show();
    }

    private void updateStorageSummary() {
        SdrRecorder recorder = new SdrRecorder(this, null);
        File directory = recorder.findRecordingDirectory();
        if (directory == null) {
            storageRow.setValue("目录不可用");
            return;
        }
        File[] files = directory.listFiles((dir, name) -> name.toLowerCase(Locale.US).endsWith(".wav"));
        storageRow.setValue((files == null ? 0 : files.length) + " 个文件");
    }

    private void updateVersionRow() {
        aboutRow.setValue(currentVersionName());
    }

    private void showAbout() {
        new AlertDialog.Builder(this)
                .setTitle("ARCH-SDR")
                .setMessage("版本：" + currentVersionName()
                        + "\n录音：48 kHz 单声道 PCM16 WAV"
                        + "\n设置：录音回放、数字解码位置、静噪、在线升级")
                .setPositiveButton("关闭", null)
                .show();
    }

    private void checkForUpdates() {
        updateRow.setValue("正在检查…");
        worker.execute(() -> {
            try {
                JSONObject ota = new JSONObject(httpGet(OTA_URL));
                int remoteCode = ota.optInt("versionCode", 0);
                String remoteName = ota.optString("versionName", "");
                if (remoteCode <= currentVersionCode()) {
                    ui.post(() -> {
                        updateRow.setValue("已是最新版");
                        new AlertDialog.Builder(this)
                                .setTitle("检查更新")
                                .setMessage("当前已是最新版本 " + currentVersionName())
                                .setPositiveButton("关闭", null)
                                .show();
                    });
                    return;
                }
                String notes = ota.optString("notes", "");
                if (notes.length() > 900) notes = notes.substring(0, 900) + "…";
                final String message = notes;
                ui.post(() -> {
                    updateRow.setValue(remoteName);
                    new AlertDialog.Builder(this)
                            .setTitle("发现新版本 " + remoteName)
                            .setMessage(message)
                            .setNegativeButton("取消", null)
                            .setPositiveButton("下载安装", (dialog, which) -> downloadUpdate(ota))
                            .show();
                });
            } catch (Exception error) {
                ui.post(() -> {
                    updateRow.setValue("检查失败");
                    statusText.setText("更新检查失败");
                    Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void downloadUpdate(JSONObject ota) {
        AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("在线升级")
                .setMessage("正在下载新版本…")
                .setCancelable(false)
                .create();
        progress.show();
        worker.execute(() -> {
            try {
                String version = ota.optString("versionName", "new");
                String apkUrl = ota.optString("apkUrl", "");
                String expectedSha = ota.optString("sha256", "").toLowerCase(Locale.US);
                long expectedSize = ota.optLong("size", 0L);
                if (apkUrl.isEmpty()) throw new IllegalStateException("升级地址无效");
                File directory = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if (directory == null) throw new IllegalStateException("下载目录不可用");
                if (!directory.exists() && !directory.mkdirs()) throw new IllegalStateException("无法创建下载目录");
                File temp = new File(directory, "ARCH-SDR-" + version + ".apk.part");
                File apk = new File(directory, "ARCH-SDR-" + version + ".apk");
                downloadFile(apkUrl, temp);
                String actualSha = sha256(temp);
                if (!expectedSha.isEmpty() && !expectedSha.equalsIgnoreCase(actualSha)) {
                    throw new IllegalStateException("APK SHA-256 校验失败");
                }
                if (expectedSize > 0 && temp.length() != expectedSize) {
                    throw new IllegalStateException("APK 大小校验失败");
                }
                if (apk.exists() && !apk.delete()) throw new IllegalStateException("无法替换旧安装包");
                if (!temp.renameTo(apk)) throw new IllegalStateException("无法保存安装包");
                ui.post(() -> {
                    progress.dismiss();
                    updateRow.setValue("下载完成");
                    statusText.setText("准备安装 " + version);
                    installApk(apk);
                });
            } catch (Exception error) {
                ui.post(() -> {
                    progress.dismiss();
                    updateRow.setValue("下载失败");
                    statusText.setText("升级失败");
                    Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void installApk(File apk) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "请允许安装未知来源应用后重试", Toast.LENGTH_LONG).show();
            Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            startActivity(settings);
            return;
        }
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", apk);
        Intent install = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(install);
    }

    private String httpGet(String urlText) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(urlText).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(12000);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "ARCH-SDR/" + currentVersionName());
        try {
            int code = connection.getResponseCode();
            InputStream input = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            String text = new String(readAll(input), StandardCharsets.UTF_8);
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code + " " + text);
            return text;
        } finally {
            connection.disconnect();
        }
    }

    private void downloadFile(String urlText, File outputFile) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(urlText).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(30000);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "ARCH-SDR/" + currentVersionName());
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(outputFile)) {
                byte[] buffer = new byte[32768];
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    if (read > 0) output.write(buffer, 0, read);
                }
            }
        } finally {
            connection.disconnect();
        }
    }

    private byte[] readAll(InputStream input) throws Exception {
        if (input == null) return new byte[0];
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        int read;
        while ((read = input.read(buffer)) >= 0) {
            if (read > 0) output.write(buffer, 0, read);
        }
        input.close();
        return output.toByteArray();
    }

    private String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[32768];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) digest.update(buffer, 0, read);
            }
        }
        StringBuilder value = new StringBuilder();
        for (byte b : digest.digest()) value.append(String.format(Locale.US, "%02x", b & 0xFF));
        return value.toString();
    }

    private int currentVersionCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception ignored) {
            return 0;
        }
    }

    private String currentVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
            return "未知";
        }
    }

    private final class SettingRow extends LinearLayout {
        private final TextView titleView;
        private final TextView valueView;

        SettingRow(String title, String value) {
            super(SettingsActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(d(9, 14), 0, d(9, 14), 0);
            setId(View.generateViewId());
            setFocusable(true);
            setClickable(true);
            setBackground(rowBackground());

            titleView = text(title, ts(16, 20), TEXT, true);
            titleView.setSingleLine(true);
            titleView.setGravity(Gravity.CENTER_VERTICAL);
            titleView.setIncludeFontPadding(false);
            addView(titleView, new LinearLayout.LayoutParams(0, -1, 1f));

            valueView = text(value, ts(14, 17), SUB, true);
            valueView.setSingleLine(true);
            valueView.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
            valueView.setIncludeFontPadding(false);
            valueView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            addView(valueView, new LinearLayout.LayoutParams(0, -1, 1f));
            setContentDescription(title + " " + value);
        }

        void setValue(String value) {
            valueView.setText(value == null ? "" : value);
            setContentDescription(titleView.getText() + " " + valueView.getText());
        }
    }

    private TextView sectionHeader(String title) {
        TextView view = text(title, ts(13, 16), ACCENT, true);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(d(5, 10), 0, d(5, 10), 0);
        return view;
    }

    private LinearLayout.LayoutParams sectionParams() {
        return new LinearLayout.LayoutParams(-1, d(23, 34));
    }

    private SettingRow settingRow(String title, String value) {
        return new SettingRow(title, value);
    }

    private TextView row(String value) {
        TextView view = text(value, ts(16, 20), TEXT, true);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setSingleLine(true);
        view.setPadding(d(10, 15), 0, d(10, 15), 0);
        view.setId(View.generateViewId());
        view.setFocusable(true);
        view.setClickable(true);
        view.setBackground(rowBackground());
        return view;
    }

    private LinearLayout.LayoutParams rowParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, d(36, 52));
        params.setMargins(dp(2), dp(1), dp(2), dp(1));
        return params;
    }

    private StateListDrawable rowBackground() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, rounded(Color.rgb(255, 239, 215), FOCUS, 2));
        states.addState(new int[]{}, rounded(CARD, BORDER, 1));
        return states;
    }

    private GradientDrawable rounded(int fill, int stroke, int widthDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(6));
        d.setStroke(Math.max(1, dp(widthDp)), stroke);
        return d;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    @Override public void onBackPressed() {
        finish();
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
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

