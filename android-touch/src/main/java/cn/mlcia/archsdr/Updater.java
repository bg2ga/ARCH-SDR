package cn.mlcia.archsdr;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** 启动时检查在线版本，经 SHA-256 和签名校验后交给安卓系统安装。 */
public final class Updater {
    public static final String UPDATE_BASE = "https://hljrsa.cn:50113/releases/ota";
    private static final String VERSION_URL = UPDATE_BASE + "/arch-sdr-version.json";
    private static final String USER_AGENT = "ARCH-SDR-Android";

    private final Activity activity;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean checking;
    private volatile boolean downloadCancelled;
    private File pendingApk;

    public Updater(Activity activity) {
        this.activity = activity;
    }

    /** silent=true 用于启动检查：没有更新或网络失败时都不打扰用户。 */
    public void check(final boolean silent) {
        if (checking) return;
        checking = true;
        new Thread(() -> {
            JSONObject manifest = null;
            String error = null;
            try {
                manifest = fetchManifest();
            } catch (Exception e) {
                error = messageOf(e);
            }
            final JSONObject found = manifest;
            final String failure = error;
            ui.post(() -> {
                checking = false;
                handleManifest(silent, found, failure);
            });
        }, "arch-sdr-update-check").start();
    }

    private void handleManifest(boolean silent, JSONObject manifest, String error) {
        if (isActivityGone()) return;
        if (manifest == null) {
            if (!silent) toast("检查更新失败：" + error);
            return;
        }

        int latestCode = manifest.optInt("versionCode", 0);
        String latestName = manifest.optString("versionName", String.valueOf(latestCode));
        String apkUrl = manifest.optString("apkUrl", "");
        String expectedSha = manifest.optString("sha256", "");
        long expectedSize = manifest.optLong("size", -1L);
        String notes = manifest.optString("notes", "");
        PackageInfo current = currentPackageInfo();

        if (latestCode <= 0 || latestCode <= current.versionCode) {
            if (!silent) toast("当前已是最新版本 " + current.versionName);
            return;
        }
        if (!isHttpUrl(apkUrl) || expectedSha.length() != 64 || expectedSize <= 0) {
            if (!silent) toast("更新清单不完整，已拒绝更新");
            return;
        }

        String message = "当前版本：" + current.versionName + "（" + current.versionCode + "）\n"
                + "最新版本：" + latestName + "（" + latestCode + "）\n";
        if (notes.length() > 0) message += "\n更新内容：\n" + notes + "\n";
        message += "\n是否现在下载并安装？";

        final String downloadUrl = apkUrl;
        final String sha = expectedSha;
        final long size = expectedSize;
        final int versionCode = latestCode;
        try {
            new AlertDialog.Builder(activity)
                    .setTitle("发现新版本 " + latestName)
                    .setMessage(message)
                    .setNegativeButton("以后再说", null)
                    .setPositiveButton("下载并安装", (dialog, which) ->
                            download(downloadUrl, sha, size, versionCode))
                    .show();
        } catch (Throwable ignored) {
        }
    }

    private JSONObject fetchManifest() throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                VERSION_URL + "?t=" + System.currentTimeMillis()).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(10000);
        connection.setUseCaches(false);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("Accept-Encoding", "identity");
        connection.setRequestProperty("Cache-Control", "no-cache");
        connection.setRequestProperty("Pragma", "no-cache");
        connection.setRequestProperty("User-Agent", USER_AGENT);
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new Exception("HTTP " + connection.getResponseCode());
            }
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) > 0) {
                    output.write(buffer, 0, count);
                    if (output.size() > 128 * 1024) throw new Exception("版本清单过大");
                }
                return new JSONObject(output.toString("UTF-8"));
            }
        } finally {
            connection.disconnect();
        }
    }

    private void download(String url, String expectedSha, long expectedSize, int expectedVersionCode) {
        File directory = new File(activity.getCacheDir(), "upgrade");
        if (!directory.exists() && !directory.mkdirs()) {
            toast("无法创建下载目录");
            return;
        }
        final File apk = new File(directory, "ARCH-SDR-update.apk");
        final File partial = new File(directory, "ARCH-SDR-update.apk.part");
        if (apk.exists() && !apk.delete()) apk.deleteOnExit();
        if (partial.exists()) partial.delete();

        downloadCancelled = false;
        final TextView progressText = new TextView(activity);
        progressText.setPadding(48, 36, 48, 36);
        progressText.setTextSize(15);
        progressText.setText("正在下载 0%");
        final AlertDialog progressDialog = new AlertDialog.Builder(activity)
                .setTitle("正在下载新版本")
                .setView(progressText)
                .setCancelable(false)
                .setNegativeButton("取消", (dialog, which) -> downloadCancelled = true)
                .create();
        progressDialog.show();

        new Thread(() -> {
            String error = null;
            try {
                HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(60000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("User-Agent", USER_AGENT);
                try {
                    if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                        throw new Exception("HTTP " + connection.getResponseCode());
                    }
                    int contentLength = connection.getContentLength();
                    long total = contentLength > 0 ? contentLength : expectedSize;
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    long received = 0;
                    long lastUpdate = 0;
                    try (InputStream input = connection.getInputStream();
                         FileOutputStream output = new FileOutputStream(partial)) {
                        byte[] buffer = new byte[65536];
                        int count;
                        while ((count = input.read(buffer)) > 0) {
                            if (downloadCancelled) throw new InterruptedException("已取消");
                            output.write(buffer, 0, count);
                            digest.update(buffer, 0, count);
                            received += count;
                            long now = System.currentTimeMillis();
                            if (now - lastUpdate > 250) {
                                lastUpdate = now;
                                final int percent = total > 0 ? (int) (received * 100 / total) : -1;
                                final long downloaded = received;
                                ui.post(() -> progressText.setText(percent >= 0
                                        ? "正在下载 " + Math.min(percent, 100) + "%"
                                        : "正在下载 " + (downloaded / 1024) + " KB"));
                            }
                        }
                    }
                    if (received != expectedSize) throw new Exception("安装包大小校验失败");
                    String actualSha = toHex(digest.digest());
                    if (!actualSha.equalsIgnoreCase(expectedSha)) {
                        throw new Exception("安装包 SHA-256 校验失败");
                    }
                    verifyDownloadedPackage(partial, expectedVersionCode);
                    if (!partial.renameTo(apk)) throw new Exception("无法保存安装包");
                } finally {
                    connection.disconnect();
                }
            } catch (InterruptedException e) {
                error = null;
            } catch (Exception e) {
                error = messageOf(e);
            }

            final String failure = error;
            final boolean cancelled = downloadCancelled;
            ui.post(() -> {
                if (progressDialog.isShowing()) progressDialog.dismiss();
                if (cancelled) {
                    partial.delete();
                    toast("已取消更新");
                    return;
                }
                if (failure != null) {
                    partial.delete();
                    toast("下载失败：" + failure);
                    return;
                }
                install(apk);
            });
        }, "arch-sdr-update-download").start();
    }

    private void verifyDownloadedPackage(File apk, int expectedVersionCode) throws Exception {
        PackageManager manager = activity.getPackageManager();
        PackageInfo archive = manager.getPackageArchiveInfo(
                apk.getAbsolutePath(), PackageManager.GET_SIGNATURES);
        PackageInfo installed = installedPackageInfo(manager);
        if (archive == null || !activity.getPackageName().equals(archive.packageName)) {
            throw new Exception("安装包包名不匹配");
        }
        if (archive.versionCode != expectedVersionCode || archive.versionCode <= installed.versionCode) {
            throw new Exception("安装包版本不匹配");
        }
        if (!signatureFingerprint(archive).equals(signatureFingerprint(installed))) {
            throw new Exception("安装包签名与当前 APP 不一致");
        }
    }

    private void install(File apk) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            pendingApk = apk;
            new AlertDialog.Builder(activity)
                    .setTitle("需要安装权限")
                    .setMessage("请允许 ARCH-SDR 安装应用；返回 APP 后会自动继续安装。")
                    .setPositiveButton("去设置", (dialog, which) -> {
                        try {
                            activity.startActivity(new Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName())));
                        } catch (Exception e) {
                            toast("请到系统设置中允许 ARCH-SDR 安装应用");
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }
        installNow(apk);
    }

    /** MainActivity.onResume() 调用；从“安装未知应用”设置返回后继续。 */
    public void resumePendingInstall() {
        if (pendingApk == null || isActivityGone()) return;
        if (Build.VERSION.SDK_INT >= 26
                && !activity.getPackageManager().canRequestPackageInstalls()) return;
        File apk = pendingApk;
        pendingApk = null;
        installNow(apk);
    }

    private void installNow(File apk) {
        if (Build.VERSION.SDK_INT >= 21 && installViaPackageSession(apk)) {
            toast("正在打开系统安装器");
            return;
        }
        try {
            Uri uri;
            if (Build.VERSION.SDK_INT < 24) {
                try {
                    apk.setReadable(true, false);
                } catch (Throwable ignored) {
                }
                uri = Uri.fromFile(apk);
            } else {
                uri = Uri.parse("content://" + ApkProvider.AUTHORITY + "/" + Uri.encode(apk.getName()));
            }
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if ("content".equals(uri.getScheme())) {
                intent.setClipData(android.content.ClipData.newRawUri("", uri));
            }
            activity.startActivity(intent);
            toast("正在打开系统安装器");
        } catch (Exception e) {
            toast("无法启动安装器：" + messageOf(e));
        }
    }

    private boolean installViaPackageSession(File apk) {
        PackageInstaller.Session session = null;
        try {
            PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            int sessionId = installer.createSession(params);
            session = installer.openSession(sessionId);
            try (FileInputStream input = new FileInputStream(apk);
                 java.io.OutputStream output = session.openWrite("base.apk", 0, apk.length())) {
                byte[] buffer = new byte[65536];
                int count;
                while ((count = input.read(buffer)) > 0) output.write(buffer, 0, count);
                session.fsync(output);
            }
            Intent result = new Intent(activity, MainActivity.class)
                    .setAction("cn.mlcia.archsdr.INSTALL_RESULT");
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pending = PendingIntent.getActivity(activity, sessionId, result, flags);
            session.commit(pending.getIntentSender());
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (session != null) {
                try {
                    session.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private PackageInfo currentPackageInfo() {
        try {
            return installedPackageInfo(activity.getPackageManager());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private PackageInfo installedPackageInfo(PackageManager manager) throws Exception {
        return manager.getPackageInfo(activity.getPackageName(), PackageManager.GET_SIGNATURES);
    }

    private String signatureFingerprint(PackageInfo info) throws Exception {
        Signature[] signatures = info.signatures;
        if (signatures == null || signatures.length == 0) throw new Exception("无法读取签名");
        List<String> hashes = new ArrayList<>();
        for (Signature signature : signatures) {
            hashes.add(toHex(MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())));
        }
        Collections.sort(hashes);
        StringBuilder combined = new StringBuilder();
        for (String hash : hashes) combined.append(hash);
        return toHex(MessageDigest.getInstance("SHA-256")
                .digest(combined.toString().getBytes("UTF-8")));
    }

    private boolean isHttpUrl(String url) {
        String value = url == null ? "" : url.toLowerCase(Locale.US);
        return value.startsWith("http://") || value.startsWith("https://");
    }

    private boolean isActivityGone() {
        return activity.isFinishing()
                || (Build.VERSION.SDK_INT >= 17 && activity.isDestroyed());
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) builder.append(String.format(Locale.US, "%02x", value));
        return builder.toString();
    }

    private static String messageOf(Throwable error) {
        String message = error.getMessage();
        return message == null || message.length() == 0
                ? error.getClass().getSimpleName() : message;
    }

    private void toast(String text) {
        try {
            Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
        }
    }
}
