package cn.mlcia.archsdr.pnc380.probe;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String TAG = "ARCH-PNC-KEY";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView lastKey;
    private TextView keyLog;
    private final StringBuilder history = new StringBuilder();
    private long lastBackAt;
    private int eventCount;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(buildUi());
        Log.i(TAG, "Key probe started");
        append("READY - 请依次测试方向键、OK、返回、数字键和侧键");
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(10), dp(12), dp(10));
        root.setBackgroundColor(Color.rgb(7, 17, 31));

        TextView title = text("ARCH-SDR Key Probe", 20, Color.rgb(234, 245, 255), true);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView info = text(deviceInfo(), 12, Color.rgb(159, 181, 202), false);
        info.setGravity(Gravity.CENTER_HORIZONTAL);
        info.setPadding(0, dp(4), 0, dp(6));
        root.addView(info, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        lastKey = text("等待按键…", 19, Color.rgb(56, 189, 248), true);
        lastKey.setGravity(Gravity.CENTER);
        lastKey.setPadding(dp(8), dp(8), dp(8), dp(8));
        lastKey.setBackgroundColor(Color.rgb(19, 36, 58));
        root.addView(lastKey, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = text("方向键移动   OK选择   数字键测试   BACK 连按两次退出", 11,
                Color.rgb(159, 181, 202), false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(5), 0, dp(4));
        root.addView(hint);

        keyLog = text("", 11, Color.rgb(210, 230, 245), false);
        keyLog.setTypeface(Typeface.MONOSPACE);
        keyLog.setTextIsSelectable(false);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(13, 27, 45));
        scroll.setPadding(dp(6), dp(6), dp(6), dp(6));
        scroll.addView(keyLog, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView footer = text("日志也会写入 Logcat 标签 ARCH-PNC-KEY", 10,
                Color.rgb(127, 155, 177), false);
        footer.setGravity(Gravity.CENTER);
        root.addView(footer);
        return root;
    }

    private String deviceInfo() {
        DisplayMetrics m = getResources().getDisplayMetrics();
        int widthDp = Math.round(m.widthPixels / m.density);
        int heightDp = Math.round(m.heightPixels / m.density);
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        return "型号 " + Build.MANUFACTURER + " " + Build.MODEL
                + "\nAndroid " + Build.VERSION.RELEASE + "  SDK " + Build.VERSION.SDK_INT
                + "\n屏幕 " + m.widthPixels + "x" + m.heightPixels + " px  "
                + widthDp + "x" + heightDp + " dp  density " + m.density
                + "\n旋转 " + rotation;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            recordKey(event);
            if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                long now = System.currentTimeMillis();
                if (now - lastBackAt < 1800) {
                    append("BACK twice -> exit");
                    finish();
                } else {
                    lastBackAt = now;
                    append("BACK: 再按一次退出");
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void recordKey(KeyEvent event) {
        eventCount++;
        String name = keyName(event.getKeyCode());
        String line = String.format(Locale.US,
                "#%03d  %s  code=%d  scan=%d  repeat=%d  device=%d",
                eventCount, name, event.getKeyCode(), event.getScanCode(),
                event.getRepeatCount(), event.getDeviceId());
        lastKey.setText(name + "\ncode " + event.getKeyCode()
                + "   scan " + event.getScanCode());
        append(line);
        Log.i(TAG, line + " unicode=" + event.getUnicodeChar());
        try {
            File file = new File(getFilesDir(), "key-probe.log");
            try (FileOutputStream out = new FileOutputStream(file, true)) {
                String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                        .format(new Date());
                out.write((time + "  " + line + " unicode=" + event.getUnicodeChar() + "\n")
                        .getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    private void append(String line) {
        history.append(line).append('\n');
        int max = 24;
        String[] lines = history.toString().split("\n");
        if (lines.length > max) {
            StringBuilder trimmed = new StringBuilder();
            for (int i = lines.length - max; i < lines.length; i++) {
                trimmed.append(lines[i]).append('\n');
            }
            history.setLength(0);
            history.append(trimmed);
        }
        if (keyLog != null) keyLog.setText(history.toString());
    }

    private String keyName(int code) {
        try {
            return KeyEvent.keyCodeToString(code);
        } catch (Throwable ignored) {
            return "KEYCODE_" + code;
        }
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
