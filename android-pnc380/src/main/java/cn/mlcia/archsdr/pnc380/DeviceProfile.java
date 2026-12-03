package cn.mlcia.archsdr.pnc380;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.util.DisplayMetrics;
import android.view.WindowManager;

/** Runtime per-device UI and orientation profile for Hytera devices. */
final class DeviceProfile {
    enum Layout {
        COMPACT_KEYS,
        TOUCH_LARGE
    }

    final String model;
    final Layout layout;
    final int portraitOrientation;
    final float uiScale;

    private DeviceProfile(String model, Layout layout, int portraitOrientation, float uiScale) {
        this.model = model;
        this.layout = layout;
        this.portraitOrientation = portraitOrientation;
        this.uiScale = Math.max(1f, Math.min(1.18f, uiScale));
    }

    boolean isTouchOptimized() {
        return layout == Layout.TOUCH_LARGE;
    }

    int audioStreamType() {
        return isTouchOptimized() ? AudioManager.STREAM_MUSIC : AudioManager.STREAM_VOICE_CALL;
    }

    boolean usesVendorVoiceParameters() {
        return layout == Layout.COMPACT_KEYS;
    }

    double audioBaseGain() {
        return 1.0;
    }

    private static float responsiveScale(Context context) {
        DisplayMetrics metrics = new DisplayMetrics();
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm != null) wm.getDefaultDisplay().getMetrics(metrics);
        float widthDp = metrics.widthPixels / Math.max(1f, metrics.density);
        if (widthDp >= 430f) return 1.16f;
        if (widthDp >= 390f) return 1.12f;
        if (widthDp >= 350f) return 1.06f;
        return 1f;
    }

    static DeviceProfile detect(Context context) {
        String model = String.valueOf(android.os.Build.MODEL).toUpperCase(java.util.Locale.US);
        float scale = responsiveScale(context);
        if (model.contains("PNC380")) {
            return new DeviceProfile(model, Layout.COMPACT_KEYS,
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, 1f);
        }
        if (model.contains("PDC760")) {
            return new DeviceProfile(model, Layout.TOUCH_LARGE,
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, scale);
        }

        boolean touch = context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        DisplayMetrics metrics = new DisplayMetrics();
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm != null) wm.getDefaultDisplay().getMetrics(metrics);
        float heightDp = metrics.heightPixels / Math.max(1f, metrics.density);
        if (touch && heightDp >= 430f) {
            return new DeviceProfile(model, Layout.TOUCH_LARGE,
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, scale);
        }
        return new DeviceProfile(model, Layout.COMPACT_KEYS,
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, 1f);
    }

    static void applyOrientation(Activity activity, DeviceProfile profile) {
        int requested = profile.portraitOrientation;
        if (activity.getRequestedOrientation() != requested) {
            activity.setRequestedOrientation(requested);
        }
    }
}
