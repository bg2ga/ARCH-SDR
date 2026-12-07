package cn.mlcia.archsdr.satellite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class OtaUpdater {
    public static final String OTA_URL = "https://hljrsa.cn:50113/releases/ota/arch-sdr-satellite-version.json";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler UI = new Handler(Looper.getMainLooper());

    public interface Callback {
        void onResult(String message, JSONObject update);
    }

    private OtaUpdater() {}

    public static void check(Activity activity, boolean manual, Callback callback) {
        WORKER.execute(() -> {
            try {
                JSONObject ota = new JSONObject(httpGet(OTA_URL));
                int remoteCode = ota.optInt("versionCode", 0);
                int currentCode = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionCode;
                if (remoteCode <= currentCode) {
                    UI.post(() -> callback.onResult("当前已是最新版本", null));
                    return;
                }
                String name = ota.optString("versionName", "新版本");
                String notes = ota.optString("notes", "发现新版本，可在线升级。");
                if (notes.length() > 700) notes = notes.substring(0, 700) + "…";
                final JSONObject update = ota;
                final String message = "版本 " + name + "\n\n" + notes;
                UI.post(() -> {
                    if (manual) {
                        new AlertDialog.Builder(activity)
                                .setTitle("发现新版本")
                                .setMessage(message)
                                .setNegativeButton("稍后", null)
                                .setPositiveButton("下载安装", (d, w) -> download(activity, update))
                                .show();
                    }
                    callback.onResult("发现新版本 " + name, update);
                });
            } catch (Exception error) {
                UI.post(() -> {
                    if (manual) Toast.makeText(activity, "检查更新失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
                    callback.onResult("检查更新失败", null);
                });
            }
        });
    }

    public static void download(Activity activity, JSONObject update) {
        AlertDialog progress = new AlertDialog.Builder(activity)
                .setTitle("在线升级")
                .setMessage("正在下载并校验安装包…")
                .setCancelable(false)
                .create();
        progress.show();
        WORKER.execute(() -> {
            try {
                String version = update.optString("versionName", "new");
                String apkUrl = update.optString("apkUrl", "");
                String expectedSha = update.optString("sha256", "").toLowerCase(Locale.US);
                long expectedSize = update.optLong("size", 0L);
                if (apkUrl.isEmpty()) throw new IllegalStateException("升级地址为空");
                File directory = activity.getExternalFilesDir("downloads");
                if (directory == null) directory = new File(activity.getFilesDir(), "downloads");
                if (!directory.exists() && !directory.mkdirs()) throw new IllegalStateException("无法创建下载目录");
                String safeVersion = version.replaceAll("[^0-9A-Za-z._-]", "_");
                File part = new File(directory, "ARCH-SDR-Satellite-" + safeVersion + ".apk.part");
                File apk = new File(directory, "ARCH-SDR-Satellite-" + safeVersion + ".apk");
                downloadFile(apkUrl, part);
                String actualSha = sha256(part);
                if (!expectedSha.isEmpty() && !expectedSha.equalsIgnoreCase(actualSha)) {
                    throw new IllegalStateException("SHA-256 校验失败");
                }
                if (expectedSize > 0 && part.length() != expectedSize) throw new IllegalStateException("安装包大小校验失败");
                if (apk.exists() && !apk.delete()) throw new IllegalStateException("无法替换旧安装包");
                if (!part.renameTo(apk)) throw new IllegalStateException("无法保存安装包");
                UI.post(() -> {
                    progress.dismiss();
                    install(activity, apk);
                });
            } catch (Exception error) {
                UI.post(() -> {
                    progress.dismiss();
                    Toast.makeText(activity, "升级失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private static void install(Activity activity, File apk) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(activity, "请先允许本应用安装未知来源应用", Toast.LENGTH_LONG).show();
            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())));
            return;
        }
        Uri uri = Uri.parse("content://" + activity.getPackageName() + ".files/" + apk.getName());
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(intent);
    }

    private static String httpGet(String urlText) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(urlText).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(12000);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "ARCH-SDR-Satellite/0.1.0");
        try {
            int code = connection.getResponseCode();
            InputStream input = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            String text = new String(readAll(input), StandardCharsets.UTF_8);
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            return text;
        } finally {
            connection.disconnect();
        }
    }

    private static void downloadFile(String urlText, File outputFile) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(urlText).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(30000);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "ARCH-SDR-Satellite/0.1.0");
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(outputFile)) {
                byte[] buffer = new byte[32768];
                int read;
                while ((read = input.read(buffer)) >= 0) if (read > 0) output.write(buffer, 0, read);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static byte[] readAll(InputStream input) throws Exception {
        if (input == null) return new byte[0];
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) >= 0) if (read > 0) out.write(buffer, 0, read);
            return out.toByteArray();
        }
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[32768];
            int read;
            while ((read = input.read(buffer)) >= 0) if (read > 0) digest.update(buffer, 0, read);
        }
        StringBuilder result = new StringBuilder();
        for (byte b : digest.digest()) result.append(String.format(Locale.US, "%02x", b));
        return result.toString();
    }
}
