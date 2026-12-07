package cn.mlcia.archsdr.pnc380;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.text.InputType;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements SdrPlayer.Listener {
    private static final int BG = Color.rgb(238, 244, 250);
    private static final int CARD = Color.WHITE;
    private static final int TEXT = Color.rgb(23, 43, 58);
    private static final int SUB = Color.rgb(91, 112, 128);
    private static final int ACCENT = Color.rgb(15, 118, 178);
    private static final int FOCUS = Color.rgb(255, 133, 20);
    private static final int GREEN = Color.rgb(15, 145, 85);
    private static final int BORDER = Color.rgb(198, 215, 228);
    private static final long SCAN_PROBE_MS = 180L;
    private static final long SCAN_STEP_GAP_MS = 50L;
    private static final long SCAN_LOST_WAIT_MS = 3000L;
    private static final long SCAN_MONITOR_INTERVAL_MS = 250L;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService pollWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService presetWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService spectrumWorker = Executors.newSingleThreadExecutor();
    private final List<Preset> presets = new ArrayList<>();
    private final List<Preset> sourcePresets = new ArrayList<>();
    private final List<View> presetCards = new ArrayList<>();
    private final String[] categoryIds = {"shortwave", "broadcast", "air", "vhf", "uhf"};
    private final String[] categoryNames = {"短波", "收音", "航空", "VHF", "UHF"};
    private final String[] uhfSubIds = {"amateur", "amateur_digital", "railway", "commercial", "digital"};
    private final String[] uhfSubNames = {"业余频率", "业余数字", "铁路调度", "商业频率", "数字频率"};

    private LinearLayout root;
    private LinearLayout categoryBar;
    private LinearLayout uhfSubBar;
    private LinearLayout grid;
    private ScrollView scroll;
    private TextView connectionText;
    private ImageView settingsButton;
    private TextView stateText;
    private TextView dmrSummary;
    private TextView nrButton;
    private TextView recordButton;
    private TextView tuneButton;
    private TextView channelButton;
    private TextView scanButton;
    private TextView toneButton;
    private TextView dmrButton;
    private TextView spectrumButton;
    private TextView exitButton;
    private String category = "shortwave";
    private String uhfSubcategory = "amateur";
    private String currentPresetId = "";
    private String currentLabel = "";
    private String playbackStatus = "未选择";
    private String signalDbText = "";
    private String signalSText = "";
    private String currentMode = "";
    private boolean currentSquelchEnabled;
    private int nrLevel;
    private boolean toneEnabled;
    private JSONObject latestDmr = new JSONObject();
    private JSONObject dmrSlots = new JSONObject();
    private JSONObject latestTone = new JSONObject();
    private boolean dmrEnabled;
    private boolean recordingEnabled;
    private boolean loading;
    private boolean spectrumEnabled;
    private boolean activityResumed;
    private volatile boolean spectrumStreaming;
    private volatile int spectrumStreamGeneration;
    private volatile HttpURLConnection spectrumConnection;
    private boolean resumeSpectrumAfterTune;
    private LinearLayout spectrumPanel;
    private SpectrumView spectrumView;
    private TextView spectrumZoomLabel;
    private TextView waterfallButton;
    private WaterfallView waterfallView;
    private boolean waterfallEnabled;
    private boolean spectrumFullscreen;
    private LinearLayout decoderPanel;
    private TextView decoderHeader;
    private TextView decoderOutput;
    private String activeDecoder = "";
    private String decoderSnapshotKey = "";
    private AlertDialog decoderDialog;
    private TextView decoderDialogText;
    private LinearLayout titleBar;
    private LinearLayout bottomBar;
    private volatile boolean statePollInFlight;
    private volatile boolean selectionInFlight;
    private int selectionGeneration;
    private int retryCount;
    private Preset pendingPreset;
    private SharedPreferences preferences;
    private DeviceProfile profile;
    private boolean authScreen;
    private boolean exitRequested;
    private boolean scanning;
    private boolean scanMonitoring;
    private boolean scanPlaybackStarted;
    private int scanPosition = -1;
    private int scanGeneration;
    private long scanSignalLostAt;
    private boolean currentPresetLocal;
    private String scanProgressText = "";
    private SdrPlayer sdrPlayer;
    private EditText loginUser;
    private EditText loginPass;
    private TextView loginError;
    private Button loginButton;
    private final ExecutorService scanWorker = Executors.newSingleThreadExecutor();
    private final Runnable scanMonitorRunnable = () -> {
        if (scanning && scanMonitoring) monitorScanSignal();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        profile = DeviceProfile.detect(this);
        DeviceProfile.applyOrientation(this, profile);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(Color.rgb(8, 24, 39));
            getWindow().setNavigationBarColor(Color.rgb(8, 24, 39));
        }
        preferences = getSharedPreferences("arch_sdr_pnc", MODE_PRIVATE);
                String savedUser = preferences.getString("user", "");
        String savedPass = preferences.getString("password", "");
        if (!savedUser.isEmpty() && !savedPass.isEmpty()) {
            GatewayClient.setAuth(savedUser, savedPass);
        }
        buildUi();
        sdrPlayer = new SdrPlayer(this);
        sdrPlayer.setListener(this);
        sdrPlayer.setGainDb(preferences.getInt("audio_gain_db", 0));
        loadPresets();
    }

    private void buildUi() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        setContentView(root);
        buildMainContent();
    }

    private void buildMainContent() {
        authScreen = false;
        root.removeAllViews();
        root.setPadding(d(4, 10), d(2, 5), d(4, 10), d(2, 5));

        boolean touchLayout = profile != null && profile.isTouchOptimized();
        titleBar = new LinearLayout(this);
        titleBar.setOrientation(LinearLayout.HORIZONTAL);
        titleBar.setGravity(Gravity.CENTER_VERTICAL);
        titleBar.setPadding(d(3, 8), 0, d(3, 8), 0);
        root.addView(titleBar, new LinearLayout.LayoutParams(-1, d(28, 50)));

        TextView title;
        if (touchLayout) {
            FitTextView fittedTitle = new FitTextView(this, 13f, 19f);
            fittedTitle.setText("ARCH-SDR");
            fittedTitle.setTextColor(TEXT);
            fittedTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            fittedTitle.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            fittedTitle.setSingleLine(true);
            fittedTitle.setIncludeFontPadding(false);
            title = fittedTitle;
        } else {
            title = text("ARCH-SDR", ts(17, 17), TEXT, true);
        }
        titleBar.addView(title, new LinearLayout.LayoutParams(0, -1, 1f));

        if (touchLayout) {
            stateText = new FitTextView(this, 13f, 17f);
            stateText.setTextColor(TEXT);
            stateText.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            stateText.setIncludeFontPadding(false);
        } else {
            stateText = text("未选择", ts(15, 15), TEXT, true);
        }
        stateText.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        stateText.setSingleLine(true);
        stateText.setEllipsize(TextUtils.TruncateAt.END);
        if (!touchLayout) {
            titleBar.addView(stateText, new LinearLayout.LayoutParams(0, -1, 1f));
        }

        connectionText = text(touchLayout ? "连接中" : "正在连接", ts(15, 18), ACCENT, true);
        connectionText.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        connectionText.setIncludeFontPadding(false);
        connectionText.setPadding(0, 0, d(1, 6), 0);
        titleBar.addView(connectionText, new LinearLayout.LayoutParams(d(44, 64), -1));

        settingsButton = new ImageView(this);
        settingsButton.setId(View.generateViewId());
        settingsButton.setImageResource(R.drawable.ic_settings);
        settingsButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        settingsButton.setPadding(d(3, 8), d(3, 8), d(3, 8), d(3, 8));
        settingsButton.setFocusable(true);
        settingsButton.setClickable(true);
        settingsButton.setContentDescription("设置");
        settingsButton.setBackground(categoryBackground(false));
        settingsButton.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(d(28, 42), d(26, 42));
        settingsParams.setMargins(d(4, 8), d(1, 4), 0, d(1, 4));
        titleBar.addView(settingsButton, settingsParams);

        if (touchLayout) {
            stateText.setGravity(Gravity.CENTER);
            stateText.setPadding(d(0, 12), 0, d(0, 12), 0);
            stateText.setBackground(rounded(Color.rgb(249, 252, 254), 7, BORDER, 1));
            LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, d(0, 36));
            statusParams.setMargins(d(0, 1), d(0, 4), d(0, 1), d(0, 4));
            root.addView(stateText, statusParams);
        }

        spectrumPanel = new LinearLayout(this);
        spectrumPanel.setOrientation(LinearLayout.VERTICAL);
        spectrumPanel.setVisibility(View.GONE);
        LinearLayout.LayoutParams spectrumParams = new LinearLayout.LayoutParams(-1, d(0, 150));
        spectrumParams.setMargins(d(0, 1), d(0, 4), d(0, 1), d(0, 4));
        root.addView(spectrumPanel, spectrumParams);

        spectrumView = new SpectrumView(this);
        spectrumPanel.addView(spectrumView, new LinearLayout.LayoutParams(-1, 0, 1f));

        waterfallView = new WaterfallView(this);
        waterfallView.setVisibility(View.GONE);
        spectrumPanel.addView(waterfallView, new LinearLayout.LayoutParams(-1, 0, 1.35f));

        LinearLayout zoomBar = new LinearLayout(this);
        zoomBar.setOrientation(LinearLayout.HORIZONTAL);
        zoomBar.setGravity(Gravity.CENTER_VERTICAL);
        TextView zoomOut = manualPadButton("缩小", 14);
        zoomOut.setOnClickListener(v -> spectrumView.zoomOut());
        spectrumZoomLabel = manualPadButton("1×", 14);
        spectrumZoomLabel.setOnClickListener(v -> spectrumView.resetZoom());
        TextView zoomIn = manualPadButton("放大", 14);
        zoomIn.setOnClickListener(v -> spectrumView.zoomIn());
        waterfallButton = manualPadButton("瀑布图", 13);
        waterfallButton.setOnClickListener(v -> toggleWaterfall());
        LinearLayout.LayoutParams zoomLp = new LinearLayout.LayoutParams(0, d(24, 32), 1f);
        zoomLp.setMargins(dp(2), dp(2), dp(2), 0);
        zoomBar.addView(zoomOut, zoomLp);
        LinearLayout.LayoutParams zoomCenterLp = new LinearLayout.LayoutParams(0, d(24, 32), 1.1f);
        zoomCenterLp.setMargins(dp(2), dp(2), dp(2), 0);
        zoomBar.addView(spectrumZoomLabel, zoomCenterLp);
        LinearLayout.LayoutParams zoomInLp = new LinearLayout.LayoutParams(0, d(24, 32), 1f);
        zoomInLp.setMargins(dp(2), dp(2), dp(2), 0);
        zoomBar.addView(zoomIn, zoomInLp);
        LinearLayout.LayoutParams waterfallLp = new LinearLayout.LayoutParams(0, d(24, 32), 1.15f);
        waterfallLp.setMargins(dp(2), dp(2), dp(2), 0);
        zoomBar.addView(waterfallButton, waterfallLp);
        spectrumPanel.addView(zoomBar, new LinearLayout.LayoutParams(-1, d(28, 36)));

        decoderPanel = new LinearLayout(this);
        decoderPanel.setOrientation(LinearLayout.VERTICAL);
        decoderPanel.setVisibility(View.GONE);
        decoderPanel.setBackground(rounded(Color.rgb(10, 24, 34), 7, BORDER, 1));
        decoderPanel.setPadding(d(4, 10), d(2, 5), d(4, 10), d(2, 5));
        decoderHeader = text("解码结果", ts(12, 14), Color.rgb(94, 225, 164), true);
        decoderHeader.setOnClickListener(v -> showDecoderFullscreen());
        decoderPanel.addView(decoderHeader, new LinearLayout.LayoutParams(-1, d(20, 26)));
        ScrollView decoderScroll = new ScrollView(this);
        decoderScroll.setFillViewport(true);
        decoderOutput = text("等待解码…", ts(12, 15), Color.WHITE, false);
        decoderOutput.setTextIsSelectable(true);
        decoderOutput.setIncludeFontPadding(false);
        decoderOutput.setOnClickListener(v -> showDecoderFullscreen());
        decoderScroll.addView(decoderOutput, new ScrollView.LayoutParams(-1, -2));
        decoderPanel.addView(decoderScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        decoderPanel.setOnClickListener(v -> showDecoderFullscreen());
        LinearLayout.LayoutParams decoderParams = new LinearLayout.LayoutParams(-1, d(58, 160));
        decoderParams.setMargins(d(0, 1), d(0, 3), d(0, 1), d(0, 3));
        root.addView(decoderPanel, decoderParams);

        categoryBar = new LinearLayout(this);
        categoryBar.setOrientation(LinearLayout.HORIZONTAL);
        categoryBar.setGravity(Gravity.CENTER);
        root.addView(categoryBar, new LinearLayout.LayoutParams(-1, d(31, 46)));

        uhfSubBar = new LinearLayout(this);
        uhfSubBar.setOrientation(LinearLayout.HORIZONTAL);
        uhfSubBar.setGravity(Gravity.CENTER);
        uhfSubBar.setVisibility(View.GONE);
        root.addView(uhfSubBar, new LinearLayout.LayoutParams(-1, d(31, 46)));

        dmrSummary = text("DMR：等待信号…", ts(11, 14), Color.WHITE, true);
        dmrSummary.setGravity(Gravity.CENTER_VERTICAL);
        dmrSummary.setSingleLine(true);
        dmrSummary.setEllipsize(TextUtils.TruncateAt.END);
        dmrSummary.setPadding(dp(6), 0, dp(6), 0);
        dmrSummary.setBackgroundColor(Color.rgb(36, 63, 86));
        dmrSummary.setVisibility(View.GONE);
        root.addView(dmrSummary, new LinearLayout.LayoutParams(-1, d(25, 34)));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setFocusable(false);
        scroll.setFocusableInTouchMode(false);
        scroll.setBackgroundColor(BG);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(d(1, 4), d(1, 4), d(1, 4), d(1, 4));
        scroll.addView(grid, new ScrollView.LayoutParams(-1, -2));

        LinearLayout bottom = new LinearLayout(this);
        bottomBar = bottom;
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(d(2, 5), d(2, 5), d(2, 5), d(2, 5));
        bottom.setBackgroundColor(Color.rgb(217, 230, 240));
        root.addView(bottom, new LinearLayout.LayoutParams(-1, d(40, 58)));

        nrButton = functionButton("降噪");
        nrButton.setId(View.generateViewId());
        nrButton.setOnClickListener(v -> showNrDialog());
        bottom.addView(nrButton, weightedButtonParams());

        recordButton = functionButton("录音");
        recordButton.setId(View.generateViewId());
        recordButton.setOnClickListener(v -> toggleRecording());
        bottom.addView(recordButton, weightedButtonParams());

        tuneButton = functionButton("频率");
        tuneButton.setId(View.generateViewId());
        tuneButton.setOnClickListener(v -> {
            stopScan(null);
            showManualTuneDialog();
        });
        bottom.addView(tuneButton, weightedButtonParams());

        channelButton = functionButton("频道");
        channelButton.setId(View.generateViewId());
        channelButton.setOnClickListener(v -> showChannelManagerDialog());
        bottom.addView(channelButton, weightedButtonParams());

        scanButton = functionButton("扫描");
        scanButton.setId(View.generateViewId());
        scanButton.setOnClickListener(v -> toggleScan());
        bottom.addView(scanButton, weightedButtonParams());

        toneButton = functionButton("哑音");
        toneButton.setId(View.generateViewId());
        toneButton.setOnClickListener(v -> { stopScan(null); showToneDialog(); });
        bottom.addView(toneButton, weightedButtonParams());

        dmrButton = functionButton("DMR");
        dmrButton.setId(View.generateViewId());
        dmrButton.setOnClickListener(v -> { stopScan(null); showDmrDialog(); });
        bottom.addView(dmrButton, weightedButtonParams(1.18f));

        spectrumButton = functionButton("频谱");
        spectrumButton.setId(View.generateViewId());
        spectrumButton.setOnClickListener(v -> toggleSpectrum());
        bottom.addView(spectrumButton, weightedButtonParams());

        exitButton = functionButton("退出");
        exitButton.setId(View.generateViewId());
        exitButton.setOnClickListener(v -> { stopScan(null); confirmExit(); });
        bottom.addView(exitButton, weightedButtonParams());

        updateRecordButton();
        updateScanButton();
        wireBottomNavigation();
        buildCategories();
        buildUhfSubBar();
        renderPresets(false);
    }

    private void showLogin(String message) {
        authScreen = true;
        loading = false;
        root.removeAllViews();
        root.setPadding(d(8, 18), d(4, 12), d(8, 18), d(4, 12));

        TextView title = text("ARCH-SDR 登录", ts(20, 25), TEXT, true);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, d(29, 48)));

        TextView hint = text("首次输入一次，之后自动登录", ts(12, 16), SUB, false);
        hint.setGravity(Gravity.CENTER);
        root.addView(hint, new LinearLayout.LayoutParams(-1, d(18, 28)));

        TextView userLabel = text("用户名", ts(14, 18), SUB, true);
        root.addView(userLabel, new LinearLayout.LayoutParams(-1, d(18, 28)));
        loginUser = new EditText(this);
        loginUser.setSingleLine(true);
        loginUser.setTextSize(ts(18, 21));
        loginUser.setPadding(dp(7), 0, dp(7), 0);
        String savedUser = preferences == null ? "" : preferences.getString("user", "");
        loginUser.setText(savedUser.isEmpty() ? "bg2ga" : savedUser);
        loginUser.setInputType(InputType.TYPE_CLASS_TEXT);
        root.addView(loginUser, new LinearLayout.LayoutParams(-1, d(34, 50)));

        TextView passLabel = text("APP 访问密码", ts(14, 18), SUB, true);
        passLabel.setPadding(0, d(3, 8), 0, 0);
        root.addView(passLabel, new LinearLayout.LayoutParams(-1, d(20, 30)));
        loginPass = new EditText(this);
        loginPass.setSingleLine(true);
        loginPass.setTextSize(ts(18, 21));
        loginPass.setPadding(dp(7), 0, dp(7), 0);
        loginPass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(loginPass, new LinearLayout.LayoutParams(-1, d(34, 50)));

        loginError = text(message == null ? "" : message, ts(13, 16),
                Color.rgb(190, 48, 48), false);
        loginError.setSingleLine(true);
        loginError.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(loginError, new LinearLayout.LayoutParams(-1, d(18, 26)));

        loginButton = new Button(this);
        loginButton.setText("登录并连接");
        loginButton.setTextSize(ts(17, 20));
        loginButton.setAllCaps(false);
        loginButton.setFocusable(true);
        loginButton.setOnClickListener(v -> handleLogin());
        root.addView(loginButton, new LinearLayout.LayoutParams(-1, d(38, 52)));

        loginPass.requestFocus();
        loginPass.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(loginPass, InputMethodManager.SHOW_IMPLICIT);
        }, 300);
    }

    private void handleLogin() {
        if (authScreen == false) return;
        String user = loginUser == null ? "" : loginUser.getText().toString().trim();
        String pass = loginPass == null ? "" : loginPass.getText().toString();
        if (user.isEmpty() || pass.isEmpty()) {
            if (loginError != null) loginError.setText("请输入用户名和密码");
            if (loginPass != null) loginPass.requestFocus();
            return;
        }
        preferences.edit().putString("user", user).putString("password", pass).apply();
        GatewayClient.setAuth(user, pass);
        buildMainContent();
        sdrPlayer.setListener(this);
        loadPresets();
    }

    private void buildCategories() {
        categoryBar.removeAllViews();
        for (int i = 0; i < categoryIds.length; i++) {
            final String id = categoryIds[i];
            TextView chip = text(categoryNames[i], ts(16, 19), TEXT, true);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setId(View.generateViewId());
            chip.setFocusable(true);
            chip.setClickable(true);
            chip.setBackground(categoryBackground(id.equals(category)));
            chip.setOnClickListener(v -> {
                stopScan(null);
                category = id;
                buildCategories();
                updateUhfSubBarVisibility();
                updateDmrUi();
                renderPresets(true);
                if ("uhf".equals(category)) {
                    ui.postDelayed(() -> {
                        View sub = currentUhfSubChip();
                        if (sub != null) sub.requestFocus();
                    }, 500);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, d(29, 42), 1f);
            lp.setMargins(dp(1), dp(1), dp(1), dp(1));
            categoryBar.addView(chip, lp);
        }
        wireCategoryNavigation();
    }

    private void buildUhfSubBar() {
        uhfSubBar.removeAllViews();
        for (int i = 0; i < uhfSubIds.length; i++) {
            final String id = uhfSubIds[i];
            TextView chip = text(uhfSubNames[i], ts(13, 12), TEXT, true);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setId(View.generateViewId());
            chip.setFocusable(true);
            chip.setClickable(true);
            chip.setBackground(categoryBackground(id.equals(uhfSubcategory)));
            chip.setOnClickListener(v -> {
                stopScan(null);
                uhfSubcategory = id;
                buildUhfSubBar();
                renderPresets(true);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(29), 1f);
            lp.setMargins(dp(1), dp(1), dp(1), dp(1));
            uhfSubBar.addView(chip, lp);
        }
        int count = uhfSubBar.getChildCount();
        for (int i = 0; i < count; i++) {
            View chip = uhfSubBar.getChildAt(i);
            chip.setNextFocusLeftId(i > 0 ? uhfSubBar.getChildAt(i - 1).getId() : chip.getId());
            chip.setNextFocusRightId(i + 1 < count ? uhfSubBar.getChildAt(i + 1).getId() : chip.getId());
            TextView categoryChip = currentCategoryChip();
            if (categoryChip != null) chip.setNextFocusUpId(categoryChip.getId());
        }
        updateCategoryDownTarget();
        wireBottomNavigation();
    }

    private void updateUhfSubBarVisibility() {
        if (uhfSubBar != null) uhfSubBar.setVisibility("uhf".equals(category) ? View.VISIBLE : View.GONE);
    }

    private TextView currentUhfSubChip() {
        for (int i = 0; i < uhfSubIds.length; i++) {
            if (uhfSubIds[i].equals(uhfSubcategory) && i < uhfSubBar.getChildCount()) {
                return (TextView) uhfSubBar.getChildAt(i);
            }
        }
        return null;
    }

    private void renderPresets(boolean focusFirst) {
        grid.removeAllViews();
        presetCards.clear();
        List<Preset> visible = visiblePresets();
        if (visible.isEmpty()) {
            TextView empty = text(loading ? "正在加载频道…" : "这个分类暂无频道", 12, SUB, false);
            empty.setGravity(Gravity.CENTER);
            grid.addView(empty, new LinearLayout.LayoutParams(-1, dp(48)));
            return;
        }
        LinearLayout row = null;
        for (int i = 0; i < visible.size(); i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, d(64, presetRowHeightDp()));
                rowLp.setMargins(0, dp(1), 0, dp(1));
                grid.addView(row, rowLp);
            }
            Preset preset = visible.get(i);
            View card = presetCard(preset);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
            lp.setMargins(dp(1), 0, dp(1), 0);
            row.addView(card, lp);
            presetCards.add(card);
            if (i % 2 == 1 || i == visible.size() - 1) {
                while (row.getChildCount() < 2) {
                    row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
                }
            }
        }
        wireCardNavigation();
        wireBottomNavigation();
        if (focusFirst) {
            View first = findCard(currentPresetId);
            if (first == null && !presetCards.isEmpty()) first = presetCards.get(0);
            if (first != null) {
                View target = first;
                target.post(() -> { target.requestFocus(); ensureVisible(target); });
            }
        }
    }

    private String compactBroadcastDescription(String value) {
        if (value == null) return "";
        return value.replace("中央人民广播电台", "")
                .replace("黑龙江", "")
                .replace("哈尔滨", "")
                .trim();
    }

    private int presetRowHeightDp() {
        if (profile == null || !profile.isTouchOptimized()) return 64;
        // Radio keeps a taller card for its two-line description. Every other
        // mode uses the VHF card height as the single visual baseline.
        return "broadcast".equals(category) ? 90 : 64;
    }

    private View presetCard(Preset preset) {
        LinearLayout card = new LinearLayout(this);
        card.setId(View.generateViewId());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(d(4, 7), d(2, 3), d(4, 7), d(2, 3));
        card.setFocusable(true);
        card.setClickable(true);
        String description = cleanDescription(preset.description);
        if ("broadcast".equals(category)) {
            description = compactBroadcastDescription(description);
        }
        card.setContentDescription(preset.name + (description.isEmpty() ? "" : " " + description));
        card.setBackground(cardBackground(preset.id.equals(currentPresetId)));
        card.setOnClickListener(v -> { stopScan(null); selectPreset(preset); });

        boolean touch = profile != null && profile.isTouchOptimized();
        TextView name;
        if (touch) {
            float nameMaxSp = "broadcast".equals(category) ? 19f : 20f;
            FitTextView fittedName = new FitTextView(this, 13f, nameMaxSp);
            fittedName.setText(preset.shortName);
            fittedName.setTextColor(TEXT);
            fittedName.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            fittedName.setIncludeFontPadding(false);
            fittedName.setSingleLine(true);
            name = fittedName;
        } else {
            name = text(preset.shortName, ts(22, 20), TEXT, true);
            name.setSingleLine(true);
        }
        name.setGravity(Gravity.CENTER);
        name.setEllipsize(TextUtils.TruncateAt.END);
        if (description.isEmpty()) {
            card.addView(name, new LinearLayout.LayoutParams(-1, -1));
        } else {
            card.addView(name, new LinearLayout.LayoutParams(-1, 0, 1f));
            TextView sub;
            if (touch) {
                float descMaxSp = "broadcast".equals(category) ? 13f : 14f;
                FitTextView fittedSub = new FitTextView(this, 9f, descMaxSp);
                fittedSub.setText(description);
                fittedSub.setTextColor(SUB);
                fittedSub.setIncludeFontPadding(false);
                fittedSub.setSingleLine(true);
                sub = fittedSub;
            } else {
                sub = text(description, ts(14, 14), SUB, false);
                sub.setSingleLine(true);
            }
            sub.setGravity(Gravity.CENTER);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(sub, new LinearLayout.LayoutParams(-1, 0, 0.9f));
        }
        return card;
    }

    private void wireCategoryNavigation() {
        int count = categoryBar.getChildCount();
        for (int i = 0; i < count; i++) {
            View chip = categoryBar.getChildAt(i);
            chip.setNextFocusLeftId(i > 0 ? categoryBar.getChildAt(i - 1).getId() : chip.getId());
            chip.setNextFocusRightId(i + 1 < count ? categoryBar.getChildAt(i + 1).getId() : chip.getId());
            chip.setNextFocusUpId(settingsButton == null ? chip.getId() : settingsButton.getId());
        }
        if (settingsButton != null) {
            TextView current = currentCategoryChip();
            settingsButton.setNextFocusLeftId(settingsButton.getId());
            settingsButton.setNextFocusRightId(settingsButton.getId());
            settingsButton.setNextFocusUpId(settingsButton.getId());
            if (current != null) settingsButton.setNextFocusDownId(current.getId());
        }
        updateCategoryDownTarget();
    }

    private void wireCardNavigation() {
        int count = presetCards.size();
        for (int i = 0; i < count; i++) {
            View card = presetCards.get(i);
            int col = i % 2;
            int row = i / 2;
            if (col > 0) card.setNextFocusLeftId(presetCards.get(i - 1).getId());
            if (col == 0 && i + 1 < count) card.setNextFocusRightId(presetCards.get(i + 1).getId());
            if (row > 0) card.setNextFocusUpId(presetCards.get(i - (col == 0 && i > 0 ? 2 : (col == 1 ? 2 : 2))).getId());
            if (i + 2 < count) {
                card.setNextFocusDownId(presetCards.get(i + 2).getId());
            } else if (nrButton != null) {
                card.setNextFocusDownId(nrButton.getId());
            }
            if (row == 0) {
                TextView tab = "uhf".equals(category) ? currentUhfSubChip() : currentCategoryChip();
                if (tab != null) card.setNextFocusUpId(tab.getId());
            }
        }
        updateCategoryDownTarget();
    }

    private void updateCategoryDownTarget() {
        int tabIndex = indexOfCategory(category);
        if (tabIndex < 0 || tabIndex >= categoryBar.getChildCount()) return;
        View tab = categoryBar.getChildAt(tabIndex);
        View downTarget = "uhf".equals(category) ? currentUhfSubChip() : null;
        if (downTarget == null && !presetCards.isEmpty()) downTarget = presetCards.get(0);
        if (downTarget != null) tab.setNextFocusDownId(downTarget.getId());
    }

    private TextView currentCategoryChip() {
        int index = indexOfCategory(category);
        return index >= 0 && index < categoryBar.getChildCount()
                ? (TextView) categoryBar.getChildAt(index) : null;
    }

    private int indexOfCategory(String id) {
        for (int i = 0; i < categoryIds.length; i++) if (categoryIds[i].equals(id)) return i;
        return -1;
    }

    private List<Preset> visiblePresets() {
        List<Preset> out = new ArrayList<>();
        for (Preset p : presets) {
            if (!category.equals(p.category)) continue;
            if ("uhf".equals(category) && !uhfSubcategory.equals(p.subcategory)) continue;
            out.add(p);
        }
        out.sort(Comparator.comparingLong(p -> p.freq));
        return out;
    }

    private View findCard(String presetId) {
        List<Preset> visible = visiblePresets();
        for (int i = 0; i < visible.size() && i < presetCards.size(); i++) {
            if (visible.get(i).id.equals(presetId)) return presetCards.get(i);
        }
        return null;
    }

    private void loadPresets() {
        if (loading) return;
        loading = true;
        connectionText.setText(profile != null && profile.isTouchOptimized() ? "连接中" : "正在连接");
        connectionText.setTextColor(ACCENT);
        renderPresets(false);
        if (presets.isEmpty()) {
            try {
                List<Preset> bundled = GatewayClient.loadBundledPresets(this);
                if (!bundled.isEmpty()) {
                    sourcePresets.clear();
                    sourcePresets.addAll(bundled);
                    reloadEffectivePresets(true);
                }
            } catch (Exception ignored) {}
        }
        presetWorker.execute(() -> {
            try {
                List<Preset> loaded = GatewayClient.loadPresets();
                try { GatewayClient.setSquelchOffset(preferences.getInt("squelch_offset_db", 0)); }
                catch (Exception ignored) {}
                ui.post(() -> {
                    loading = false;
                    retryCount = 0;
                    sourcePresets.clear();
                    sourcePresets.addAll(loaded);
                    reloadEffectivePresets(true);
                    connectionText.setText("在线");
                    connectionText.setTextColor(GREEN);
                    pollState();
                    if (pendingPreset != null && !selectionInFlight) {
                        Preset retry = pendingPreset;
                        ui.postDelayed(() -> selectPreset(retry), 350);
                    }
                });
            } catch (Exception e) {
                String error = e.getMessage() == null ? e.toString() : e.getMessage();
                ui.post(() -> {
                    loading = false;
                    String auth = GatewayClient.authHeader();
                    if (auth == null || auth.isEmpty() || error.contains("401")) {
                        String message = error.contains("401")
                                ? "用户名或密码错误" : "需要连接 APP 访问账号";
                        showLogin(message);
                        return;
                    }
                    retryCount++;
                    connectionText.setText("离线");
                    connectionText.setTextColor(Color.rgb(196, 52, 52));
                    playbackStatus = "连接失败"; updateTopStatus();
                    renderPresets(false);
                    ui.postDelayed(this::loadPresets, Math.min(10000, 2000 + retryCount * 1000));
                });
            }
        });
    }

    private void reloadEffectivePresets(boolean focusFirst) {
        presets.clear();
        presets.addAll(ChannelStore.apply(this, sourcePresets));
        renderPresets(focusFirst);
    }

    private void pollState() {
        if (authScreen || presets.isEmpty()) return;
        if (selectionInFlight) {
            ui.postDelayed(this::pollState, 250);
            return;
        }
        if (statePollInFlight) {
            ui.postDelayed(this::pollState, 1000);
            return;
        }
        statePollInFlight = true;
        pollWorker.execute(() -> {
            JSONObject fetched = null;
            try {
                fetched = GatewayClient.state();
            } catch (Exception ignored) {
            }
            final JSONObject state = fetched;
            ui.post(() -> {
                statePollInFlight = false;
                if (state != null && !selectionInFlight) updateServerState(state);
                ui.postDelayed(this::pollState, 1000);
            });
        });
    }

    private void updateServerState(JSONObject state) {
        String id = state.optString("presetId", "");
        if (!currentPresetLocal && !id.isEmpty() && !"manual".equals(id)) currentPresetId = id;
        // The UHF submenu is user-selected. Do not let a poll from the old
        // server preset snap it back while the user is choosing another group.
        String name = state.optString("name", "");
        if (!currentPresetLocal && !name.isEmpty()) currentLabel = name;
        currentMode = state.optString("mode", currentMode);
        currentSquelchEnabled = "auto".equalsIgnoreCase(state.optString("squelchMode", "off"));
        if (sdrPlayer != null) sdrPlayer.setSquelchEnabled(currentSquelchEnabled);
        nrLevel = state.optInt("nrLevel", nrLevel);
        latestTone = state.optJSONObject("tone");
        if (latestTone == null) latestTone = new JSONObject();
        toneEnabled = latestTone.optBoolean("enabled", toneEnabled);
        double power = state.optDouble("signal", 0.0);
        updateSignalText(power);
        if (spectrumView != null) {
            spectrumView.setSignalText(signalDbText.isEmpty() ? "场强 --" : "场强 " + signalDbText);
        }
        latestDmr = state.optJSONObject("dmr");
        if (latestDmr == null) latestDmr = new JSONObject();
        dmrSlots = state.optJSONObject("dmrSlots");
        if (dmrSlots == null) dmrSlots = new JSONObject();
        dmrEnabled = state.optBoolean("dmrEnabled", false);
        activeDecoder = state.optString("decoder", "");
        updateDecoderPanel(state);
        updateNrButton();
        updateDmrUi();
        updateTopStatus();
    }

    private void selectPreset(Preset preset) {
        final int requestGeneration = ++selectionGeneration;
        selectionInFlight = true;
        pendingPreset = preset;
        currentPresetId = preset.id;
        currentPresetLocal = preset.local;
        currentLabel = preset.name;
        currentMode = preset.mode;
        currentSquelchEnabled = "auto".equalsIgnoreCase(preset.squelchMode);
        playbackStatus = scanning ? "扫描切换" : "正在切换";
        for (int i = 0; i < presetCards.size(); i++) {
            List<Preset> visible = visiblePresets();
            if (i < visible.size()) {
                presetCards.get(i).setBackground(cardBackground(visible.get(i).id.equals(currentPresetId)));
            }
        }
        updateRecordButton();
        updateDmrUi();
        updateTopStatus();
        pauseSpectrumForTuning();
        worker.execute(() -> {
            try {
                if (requestGeneration != selectionGeneration) return;
                if (preset.local) {
                    GatewayClient.tune(preset.freq, serverMode(preset),
                            "auto".equalsIgnoreCase(preset.squelchMode));
                } else {
                    GatewayClient.select(preset.id);
                }
                ui.post(() -> {
                    if (requestGeneration != selectionGeneration) return;
                    selectionInFlight = false;
                    pendingPreset = null;
                    playbackStatus = scanning ? scanProgressText : "正在启动音频";
                    updateTopStatus();
                    startPlayback(preset);
                    resumeSpectrumAfterTuning();
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (requestGeneration != selectionGeneration) return;
                    selectionInFlight = false;
                    playbackStatus = networkFailure(e) ? "网络未连接" : "切换失败";
                    updateTopStatus();
                    resumeSpectrumAfterTuning();
                    Toast.makeText(this, "切换失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private boolean networkFailure(Exception error) {
        String text = error == null ? "" : String.valueOf(error.getMessage()).toLowerCase(Locale.US);
        return text.contains("network is unreachable") || text.contains("failed to connect")
                || text.contains("connect timed out") || text.contains("socket")
                || text.contains("econn") || text.contains("unable to resolve host");
    }

    private String serverMode(Preset preset) {
        String mode = preset.mode == null ? "" : preset.mode.toUpperCase(Locale.US);
        if ("NFM".equals(mode) || "WFM".equals(mode)) return "FM";
        if ("DMR".equals(mode)) return "DMR";
        return mode.isEmpty() ? "USB" : mode;
    }

    private List<Preset> scannablePresets() {
        List<Preset> out = new ArrayList<>();
        for (Preset preset : visiblePresets()) {
            if ("auto".equalsIgnoreCase(preset.squelchMode)
                    && !"dmr".equalsIgnoreCase(preset.mode)) {
                out.add(preset);
            }
        }
        return out;
    }

    private void toggleScan() {
        if (scanning) {
            stopScan(sdrPlayer != null && sdrPlayer.isPlaying() ? "播放中" : "扫描停止");
            return;
        }
        List<Preset> scanList = scannablePresets();
        if (scanList.isEmpty()) {
            Toast.makeText(this, "当前页面没有可扫描的静噪频道", Toast.LENGTH_SHORT).show();
            return;
        }
        scanning = true;
        scanMonitoring = false;
        scanPlaybackStarted = sdrPlayer != null && sdrPlayer.isPlaying();
        scanSignalLostAt = 0;
        scanGeneration++;
        scanPosition = -1;
        for (int i = 0; i < scanList.size(); i++) {
            if (scanList.get(i).id.equals(currentPresetId)) {
                scanPosition = i;
                break;
            }
        }
        updateScanButton();
        scanNext();
    }

    private void scanNext() {
        if (!scanning || scanMonitoring) return;
        List<Preset> scanList = scannablePresets();
        if (scanList.isEmpty()) {
            stopScan("扫描停止");
            return;
        }
        scanPosition = (scanPosition + 1) % scanList.size();
        final Preset preset = scanList.get(scanPosition);
        final int token = scanGeneration;
        scanProgressText = String.format(Locale.US, "扫描%d/%d", scanPosition + 1, scanList.size());
        playbackStatus = scanProgressText;
        applyScanPresetUi(preset);
        scanWorker.execute(() -> {
            JSONObject latest = null;
            try {
                if (token != scanGeneration) return;
                tunePresetForScan(preset);
                Thread.sleep(SCAN_PROBE_MS);
                latest = GatewayClient.state();
            } catch (Throwable error) {
                latest = null;
            }
            final JSONObject state = latest;
            ui.post(() -> {
                if (token != scanGeneration || !scanning || scanMonitoring) return;
                if (state == null) {
                    playbackStatus = "扫描跳过";
                    updateTopStatus();
                    ui.postDelayed(this::scanNext, 120L);
                    return;
                }
                updateServerState(state);
                if (!scanPlaybackStarted) {
                    startPlayback(preset);
                    scanPlaybackStarted = true;
                }
                if (state.optBoolean("squelchOpen", false)) {
                    beginScanHold();
                } else {
                    ui.postDelayed(this::scanNext, SCAN_STEP_GAP_MS);
                }
            });
        });
    }

    private JSONObject tunePresetForScan(Preset preset) throws Exception {
        if (preset.local) {
            return GatewayClient.tune(preset.freq, serverMode(preset),
                    "auto".equalsIgnoreCase(preset.squelchMode));
        }
        return GatewayClient.select(preset.id);
    }

    private void applyScanPresetUi(Preset preset) {
        currentPresetId = preset.id;
        currentPresetLocal = preset.local;
        currentLabel = preset.name;
        currentMode = preset.mode;
        currentSquelchEnabled = "auto".equalsIgnoreCase(preset.squelchMode);
        List<Preset> visible = visiblePresets();
        for (int i = 0; i < presetCards.size() && i < visible.size(); i++) {
            presetCards.get(i).setBackground(cardBackground(visible.get(i).id.equals(currentPresetId)));
        }
        if (scanPlaybackStarted && sdrPlayer != null) {
            sdrPlayer.setSquelchEnabled(currentSquelchEnabled);
            sdrPlayer.setRecordingContext(formatFrequency(preset.freq), preset.name,
                    preset.mode == null ? "" : preset.mode.toUpperCase(Locale.US), false);
            sdrPlayer.prepareForTuning();
        }
        updateRecordButton();
        updateDmrUi();
        updateTopStatus();
        pauseSpectrumForTuning();
    }

    private void beginScanHold() {
        scanMonitoring = true;
        scanSignalLostAt = 0;
        scanProgressText = "";
        playbackStatus = "信号停留";
        updateTopStatus();
        ui.removeCallbacks(scanMonitorRunnable);
        ui.postDelayed(scanMonitorRunnable, SCAN_MONITOR_INTERVAL_MS);
    }

    private void monitorScanSignal() {
        if (!scanning || !scanMonitoring) return;
        final int token = scanGeneration;
        scanWorker.execute(() -> {
            JSONObject latest = null;
            try {
                latest = GatewayClient.state();
            } catch (Throwable ignored) {
            }
            final JSONObject state = latest;
            ui.post(() -> {
                if (token != scanGeneration || !scanning || !scanMonitoring) return;
                if (state == null) {
                    ui.postDelayed(scanMonitorRunnable, 500L);
                    return;
                }
                updateServerState(state);
                boolean open = state.optBoolean("squelchOpen", false);
                long now = SystemClock.elapsedRealtime();
                if (open) {
                    scanSignalLostAt = 0;
                    playbackStatus = "信号停留";
                    updateTopStatus();
                    ui.postDelayed(scanMonitorRunnable, SCAN_MONITOR_INTERVAL_MS);
                } else if (scanSignalLostAt == 0) {
                    scanSignalLostAt = now;
                    playbackStatus = "等待3秒";
                    updateTopStatus();
                    ui.postDelayed(scanMonitorRunnable, SCAN_MONITOR_INTERVAL_MS);
                } else if (now - scanSignalLostAt >= SCAN_LOST_WAIT_MS) {
                    scanMonitoring = false;
                    scanSignalLostAt = 0;
                    playbackStatus = "继续扫描";
                    updateTopStatus();
                    scanNext();
                } else {
                    ui.postDelayed(scanMonitorRunnable, SCAN_MONITOR_INTERVAL_MS);
                }
            });
        });
    }

    private void stopScan(String status) {
        if (!scanning) return;
        scanning = false;
        scanMonitoring = false;
        scanPlaybackStarted = false;
        scanSignalLostAt = 0;
        scanPosition = -1;
        scanProgressText = "";
        scanGeneration++;
        ui.removeCallbacks(scanMonitorRunnable);
        updateScanButton();
        resumeSpectrumAfterTuning();
        if (status != null) {
            playbackStatus = status;
            updateTopStatus();
        }
    }

    private void updateScanButton() {
        if (scanButton == null) return;
        scanButton.setText(scanning ? "停止" : "扫描");
        scanButton.setTextColor(scanning ? ACCENT : TEXT);
        scanButton.setContentDescription(scanning ? "停止扫描" : "扫描当前页面");
    }

    private String modeDisplay(Preset preset) {
        String mode = preset.mode == null ? "" : preset.mode.toUpperCase(Locale.US);
        if ("NFM".equals(mode)) return "NFM";
        if ("WFM".equals(mode)) return "FM";
        return mode;
    }

    private String frequencyShort(long frequency) {
        return String.format(Locale.US, "%.3f", frequency / 1000000.0);
    }

    private String editableFrequency(long frequency) {
        String value = String.format(Locale.US, "%.6f", frequency / 1000000.0);
        while (value.contains(".") && value.endsWith("0")) value = value.substring(0, value.length() - 1);
        if (value.endsWith(".")) value = value.substring(0, value.length() - 1);
        return value;
    }

    private String cleanDescription(String value) {
        if (value == null) return "";
        return value.replaceAll("\\s*[（(][^）)]*[）)]", "").trim();
    }

    private void wireBottomNavigation() {
        TextView[] buttons = {nrButton, recordButton, tuneButton, channelButton,
                scanButton, toneButton, dmrButton, spectrumButton, exitButton};
        View upTarget = findCard(currentPresetId);
        if (upTarget == null && !presetCards.isEmpty()) upTarget = presetCards.get(0);
        for (int i = 0; i < buttons.length; i++) {
            TextView button = buttons[i];
            if (button == null) continue;
            button.setNextFocusLeftId(i > 0 ? buttons[i - 1].getId() : button.getId());
            button.setNextFocusRightId(i + 1 < buttons.length ? buttons[i + 1].getId() : button.getId());
            button.setNextFocusDownId(button.getId());
            if (upTarget != null) button.setNextFocusUpId(upTarget.getId());
        }
        if ("uhf".equals(category)) {
            for (int i = 0; i < uhfSubBar.getChildCount(); i++) {
                View chip = uhfSubBar.getChildAt(i);
                if (!presetCards.isEmpty()) chip.setNextFocusDownId(presetCards.get(0).getId());
            }
        }
    }

    private TextView functionButton(String label) {
        // All function keys share one narrow row. Fit each label to its own
        // width instead of using a fixed size that clips Chinese glyph edges.
        boolean dmr = "DMR".equals(label);
        FitTextView view = new FitTextView(this,
                ts(8, 9), dmr ? ts(11, 13) : ts(11, 13));
        view.setText(label);
        view.setTextColor(TEXT);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setContentDescription(label);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setIncludeFontPadding(false);
        view.setFocusable(true);
        view.setClickable(true);
        view.setBackground(categoryBackground(false));
        view.setPadding(d(2, 4), 0, d(2, 4), 0);
        return view;
    }

    private LinearLayout.LayoutParams weightedButtonParams() {
        return weightedButtonParams(1f);
    }

    private LinearLayout.LayoutParams weightedButtonParams(float weight) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, d(34, 50), weight);
        params.setMargins(dp(1), 0, dp(1), 0);
        return params;
    }

    private void updateTopStatus() {
        if (stateText == null) return;
        String label = currentLabel == null || currentLabel.isEmpty() ? "未选择" : currentLabel;
        String status = playbackStatus == null ? "" : playbackStatus;
        SpannableStringBuilder value = new SpannableStringBuilder(label);
        if (!status.isEmpty() && !status.equals(label)) value.append(" ").append(status);
        if (!signalDbText.isEmpty()) {
            value.append(" ");
            int start = value.length();
            value.append(signalDbText);
            value.setSpan(new ForegroundColorSpan(GREEN), start, value.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (!signalSText.isEmpty()) {
            value.append(" ");
            int start = value.length();
            value.append(signalSText);
            value.setSpan(new ForegroundColorSpan(Color.rgb(205, 42, 42)), start, value.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        stateText.setText(value);
    }

    private void updateSignalText(double power) {
        if (!(power > 0.0)) {
            signalDbText = "";
            signalSText = "";
            return;
        }
        double db = 10.0 * Math.log10(power);
        double points = 9.0 + (db + 73.0) / 6.0;
        if (points >= 9.0) {
            int over = (int) (Math.round((db + 73.0) / 10.0) * 10.0);
            over = Math.max(0, Math.min(60, over));
            signalSText = over == 0 ? "S9" : "S9+" + over;
        } else {
            int unit = (int) Math.round(points);
            unit = Math.max(1, Math.min(8, unit));
            signalSText = "S" + unit;
        }
        signalDbText = Math.round(db) + "dB";
    }

    private void pauseSpectrumForTuning() {
        resumeSpectrumAfterTune = spectrumEnabled && spectrumStreaming;
        if (resumeSpectrumAfterTune) stopSpectrumStream();
    }

    private void resumeSpectrumAfterTuning() {
        boolean restart = resumeSpectrumAfterTune;
        resumeSpectrumAfterTune = false;
        if (restart && spectrumEnabled && activityResumed) {
            ui.postDelayed(this::startSpectrumStream, 650);
        }
    }

    private void toggleSpectrum() {
        spectrumEnabled = !spectrumEnabled;
        if (spectrumPanel != null) {
            spectrumPanel.setVisibility(spectrumEnabled ? View.VISIBLE : View.GONE);
            if (spectrumEnabled) {
                spectrumView.setWaiting("正在连接频谱…");
                if (waterfallView != null) waterfallView.clear();
            }
        }
        updateSpectrumButton();
        if (spectrumEnabled) startSpectrumStream();
        else stopSpectrumStream();
    }

    private void updateSpectrumButton() {
        if (spectrumButton == null) return;
        spectrumButton.setBackground(categoryBackground(spectrumEnabled));
        spectrumButton.setTextColor(spectrumEnabled ? ACCENT : TEXT);
    }

    private void toggleSpectrumFullscreen() {
        if (spectrumFullscreen) exitSpectrumFullscreen();
        else enterSpectrumFullscreen();
    }

    private void enterSpectrumFullscreen() {
        if (!spectrumEnabled || spectrumPanel == null) return;
        spectrumFullscreen = true;
        spectrumPanel.setVisibility(View.VISIBLE);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) spectrumPanel.getLayoutParams();
        lp.width = -1;
        lp.height = -1;
        lp.setMargins(0, 0, 0, 0);
        spectrumPanel.setLayoutParams(lp);
        if (titleBar != null) titleBar.setVisibility(View.GONE);
        if (stateText != null) stateText.setVisibility(View.GONE);
        if (categoryBar != null) categoryBar.setVisibility(View.GONE);
        if (uhfSubBar != null) uhfSubBar.setVisibility(View.GONE);
        if (dmrSummary != null) dmrSummary.setVisibility(View.GONE);
        if (decoderPanel != null) decoderPanel.setVisibility(View.GONE);
        if (scroll != null) scroll.setVisibility(View.GONE);
        if (bottomBar != null) bottomBar.setVisibility(View.GONE);
        if (spectrumView != null) spectrumView.setFullscreen(true);
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private void exitSpectrumFullscreen() {
        spectrumFullscreen = false;
        if (titleBar != null) titleBar.setVisibility(View.VISIBLE);
        if (stateText != null) stateText.setVisibility(View.VISIBLE);
        if (categoryBar != null) categoryBar.setVisibility(View.VISIBLE);
        if (scroll != null) scroll.setVisibility(View.VISIBLE);
        if (bottomBar != null) bottomBar.setVisibility(View.VISIBLE);
        updateUhfSubBarVisibility();
        updateDmrUi();
        if (decoderPanel != null && activeDecoder != null && !activeDecoder.isEmpty()) {
            decoderPanel.setVisibility(View.VISIBLE);
        }
        if (spectrumPanel != null) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) spectrumPanel.getLayoutParams();
            lp.width = -1;
            lp.height = d(0, waterfallEnabled ? 180 : 150);
            lp.setMargins(d(0, 1), d(0, 4), d(0, 1), d(0, 4));
            spectrumPanel.setLayoutParams(lp);
        }
        if (spectrumView != null) spectrumView.setFullscreen(false);
        DeviceProfile.applyOrientation(this, profile);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
    }

    private void toggleWaterfall() {
        if (waterfallView == null) return;
        waterfallEnabled = !waterfallEnabled;
        waterfallView.setVisibility(waterfallEnabled ? View.VISIBLE : View.GONE);
        if (!waterfallEnabled) waterfallView.clear();
        waterfallButton.setBackground(categoryBackground(waterfallEnabled));
        waterfallButton.setTextColor(waterfallEnabled ? ACCENT : TEXT);
        if (spectrumPanel != null) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) spectrumPanel.getLayoutParams();
            lp.height = d(0, waterfallEnabled ? 180 : 150);
            spectrumPanel.setLayoutParams(lp);
        }
    }

    private void startSpectrumStream() {
        if (!spectrumEnabled || !activityResumed || spectrumStreaming) return;
        spectrumStreaming = true;
        final int generation = ++spectrumStreamGeneration;
        spectrumWorker.execute(() -> spectrumStreamLoop(generation));
    }

    private void stopSpectrumStream() {
        spectrumStreaming = false;
        spectrumStreamGeneration++;
        HttpURLConnection connection = spectrumConnection;
        spectrumConnection = null;
        if (connection != null) {
            try { connection.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private void spectrumStreamLoop(int generation) {
        while (spectrumEnabled && activityResumed && generation == spectrumStreamGeneration) {
            HttpURLConnection connection = null;
            try {
                connection = GatewayClient.openSpectrumStream();
                spectrumConnection = connection;
                int code = connection.getResponseCode();
                if (code != 200) throw new Exception("HTTP " + code);
                DataInputStream input = new DataInputStream(
                        new BufferedInputStream(connection.getInputStream(), 32768));
                while (spectrumEnabled && activityResumed && generation == spectrumStreamGeneration) {
                    int headerLength = input.readInt();
                    if (headerLength <= 0 || headerLength > 4096) throw new Exception("频谱头无效");
                    byte[] headerBytes = new byte[headerLength];
                    input.readFully(headerBytes);
                    JSONObject header = new JSONObject(new String(headerBytes, StandardCharsets.UTF_8));

                    int dataLength = input.readInt();
                    if (dataLength <= 0 || dataLength > 262144) throw new Exception("频谱长度无效");
                    byte[] data = new byte[dataLength];
                    input.readFully(data);

                    SpectrumFrame frame = SpectrumFrame.decode(
                            data,
                            header.optString("compression", "adpcm"),
                            header.optLong("center", 0L),
                            header.optInt("sampleRate", 0),
                            header.optInt("fftSize", 16384));
                    ui.post(() -> {
                        if (spectrumEnabled && generation == spectrumStreamGeneration && spectrumView != null) {
                            spectrumView.setFrame(frame);
                        }
                    });
                }
            } catch (Throwable error) {
                if (spectrumEnabled && activityResumed && generation == spectrumStreamGeneration) {
                    ui.post(() -> {
                        if (spectrumView != null) spectrumView.setWaiting("频谱重连中…");
                    });
                    try { Thread.sleep(400); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); break; }
                }
            } finally {
                if (spectrumConnection == connection) spectrumConnection = null;
                if (connection != null) try { connection.disconnect(); } catch (Throwable ignored) {}
            }
        }
        if (generation == spectrumStreamGeneration) spectrumStreaming = false;
    }

    private void selectSpectrumFrequency(long frequency) {
        if (frequency <= 0L) return;
        String normalized = currentMode == null ? "" : currentMode.toLowerCase(Locale.US);
        String mode;
        if ("lsb".equals(normalized) || "usb".equals(normalized) || "cw".equals(normalized)) {
            mode = normalized.toUpperCase(Locale.US);
        } else if ("am".equals(normalized)) {
            mode = "AM";
        } else if ("nfm".equals(normalized) || "wfm".equals(normalized) || "fm".equals(normalized)) {
            mode = "FM";
        } else if (frequency < 30000000L) {
            mode = "USB";
        } else {
            mode = "FM";
        }
        boolean broadcast = frequency >= 87500000L && frequency <= 108000000L;
        currentSquelchEnabled = frequency >= 118000000L && !broadcast;
        tuneManual(frequency, mode);
        Toast.makeText(this, String.format(Locale.US, "频谱选频 %.3f MHz · %s",
                frequency / 1000000.0, mode), Toast.LENGTH_SHORT).show();
    }

    private void updateDecoderPanel(JSONObject state) {
        if (decoderPanel == null) return;
        if (activeDecoder == null || activeDecoder.isEmpty()) {
            decoderPanel.setVisibility(View.GONE);
            decoderSnapshotKey = "";
            return;
        }
        decoderPanel.setVisibility(View.VISIBLE);
        String title;
        if ("ft8".equals(activeDecoder)) title = "FT8 解码 · UTC";
        else if ("cwdecoder".equals(activeDecoder)) title = "CW 解码";
        else if ("packet".equals(activeDecoder)) title = "APRS · UTC";
        else title = activeDecoder.toUpperCase(Locale.US) + " 解码";

        JSONArray messages = state.optJSONArray("decoderMessages");
        JSONObject newest = messages != null && messages.length() > 0
                ? messages.optJSONObject(messages.length() - 1) : null;
        String snapshot = activeDecoder + "|" + (messages == null ? 0 : messages.length()) + "|"
                + (newest == null ? "" : newest.optDouble("at", 0.0) + "|" + newest.toString().hashCode())
                + "|" + preferences.getString("station_callsign", "")
                + "|" + preferences.getString("station_grid", "");
        if (snapshot.equals(decoderSnapshotKey)) return;
        decoderSnapshotKey = snapshot;

        boolean cw = "cwdecoder".equals(activeDecoder);
        decoderHeader.setText(title + (cw ? " · 点击放大" : " · 最新在前 · 点击放大"));
        StringBuilder output = new StringBuilder();
        StringBuilder cwStream = new StringBuilder();
        boolean firstItem = true;
        if (messages != null) {
            int limit = cw ? messages.length() : Math.min(messages.length(), 24);
            for (int n = 0; n < limit; n++) {
                int index = cw ? n : messages.length() - 1 - n;
                JSONObject entry = messages.optJSONObject(index);
                if (entry == null) continue;
                Object value = entry.opt("value");
                if (value == null || value == JSONObject.NULL) continue;
                String line = DecoderFormatter.format(this, activeDecoder, entry);
                if (cw) {
                    cwStream.append(line);
                } else if (!line.isEmpty()) {
                    if (!firstItem) output.append("\n\n");
                    output.append(line);
                    firstItem = false;
                }
            }
        }
        if (cw) output.append(wrapText(cwStream.toString(), 48));
        String text = output.length() == 0 ? "等待解码…" : output.toString().trim();
        decoderOutput.setText(text);
        if (decoderDialog != null && decoderDialog.isShowing() && decoderDialogText != null) {
            decoderDialogText.setText(text);
        }
    }
    private String wrapText(String value, int width) {
        if (value == null || value.isEmpty()) return "";
        StringBuilder wrapped = new StringBuilder();
        for (int i = 0; i < value.length(); i += width) {
            if (wrapped.length() > 0) wrapped.append('\n');
            wrapped.append(value, i, Math.min(value.length(), i + width));
        }
        return wrapped.toString();
    }

    private void showDecoderFullscreen() {
        if (activeDecoder == null || activeDecoder.isEmpty()) return;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(10, 24, 34));
        decoderDialogText = text(decoderOutput.getText().toString(), ts(13, 16), Color.WHITE, false);
        decoderDialogText.setTextIsSelectable(true);
        decoderDialogText.setPadding(dp(10), dp(8), dp(10), dp(8));
        scroll.addView(decoderDialogText, new ScrollView.LayoutParams(-1, -2));
        decoderDialog = new AlertDialog.Builder(this)
                .setTitle(decoderHeader.getText().toString().replace(" · 点击放大", ""))
                .setView(scroll)
                .setNegativeButton("关闭", null)
                .create();
        decoderDialog.setOnDismissListener(ignored -> {
            decoderDialog = null;
            decoderDialogText = null;
        });
        decoderDialog.setOnShowListener(ignored -> {
            android.view.Window window = decoderDialog.getWindow();
            if (window != null) {
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.width = Math.round(getResources().getDisplayMetrics().widthPixels * 0.94f);
                lp.height = Math.round(getResources().getDisplayMetrics().heightPixels * 0.78f);
                window.setAttributes(lp);
            }
        });
        decoderDialog.show();
    }

    private void updateRecordButton() {
        if (recordButton == null) return;
        recordButton.setText("录音");
        recordButton.setTextColor(recordingEnabled ? Color.WHITE : TEXT);
        recordButton.setBackground(recordBackground(recordingEnabled));
    }

    private void toggleRecording() {
        if (currentLabel == null || currentLabel.isEmpty()) {
            Toast.makeText(this, "请先选择频率", Toast.LENGTH_SHORT).show();
            return;
        }
        if (sdrPlayer == null) {
            sdrPlayer = new SdrPlayer(this);
            sdrPlayer.setListener(this);
        }
        recordingEnabled = !recordingEnabled;
        if (recordingEnabled) configureRecordingContextFromCurrent();
        sdrPlayer.setRecordingEnabled(recordingEnabled);
        updateRecordButton();
        playbackStatus = recordingEnabled ? "录音已开启" : "录音已关闭";
        updateTopStatus();
    }

    private void configureRecordingContextFromCurrent() {
        if (sdrPlayer == null) return;
        Preset selected = null;
        for (Preset preset : presets) {
            if (preset.id.equals(currentPresetId)) {
                selected = preset;
                break;
            }
        }
        if (selected != null) {
            boolean continuous = "shortwave".equals(selected.category)
                    || "broadcast".equals(selected.category);
            sdrPlayer.setRecordingContext(formatFrequency(selected.freq), selected.name,
                    selected.mode == null ? "" : selected.mode.toUpperCase(Locale.US), continuous);
        }
    }

    private String formatFrequency(long frequency) {
        if (frequency <= 0L) return "未知频率";
        if (frequency < 1000000L) return String.format(Locale.US, "%.3fkHz", frequency / 1000.0);
        return String.format(Locale.US, "%.3fMHz", frequency / 1000000.0);
    }

    private void updateNrButton() {
        if (nrButton != null) nrButton.setText("降噪"); if (nrButton != null) nrButton.setBackground(categoryBackground(nrLevel > 0));
    }

    private void showNrDialog() {
        final String[] choices = {"关闭", "1", "2", "3", "4", "5", "6", "7"};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("NR 降噪级别")
                .setSingleChoiceItems(choices, Math.max(0, Math.min(7, nrLevel)), null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getListView().setOnItemClickListener((parent, view, position, id) -> {
            dialog.dismiss();
            worker.execute(() -> {
                try {
                    JSONObject state = GatewayClient.setNr(position);
                    ui.post(() -> updateServerState(state));
                } catch (Exception e) {
                    ui.post(() -> Toast.makeText(this, "NR 设置失败", Toast.LENGTH_SHORT).show());
                }
            });
        }));
        dialog.show();
    }

    private void showToneDialog() {
        String message = toneSummaryText();
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("CTCSS / DCS 亚音解码")
                .setMessage(message)
                .setNegativeButton("关闭窗口", null);
        if (toneEnabled) builder.setPositiveButton("关闭解码", (d, w) -> setToneEnabled(false));
        else builder.setPositiveButton("开启解码", (d, w) -> setToneEnabled(true));
        builder.show();
    }

    private String toneSummaryText() {
        if (!toneEnabled) return "亚音解码未开启";
        if (latestTone == null || !latestTone.optBoolean("available", false)) {
            return "当前模式不支持亚音解码";
        }
        String dcs = latestTone.optString("dcs", "");
        if (!dcs.isEmpty()) return dcs;
        double ctcss = latestTone.optDouble("ctcss", 0.0);
        if (ctcss > 0.0) {
            double snr = latestTone.optDouble("ctcssSnr", 0.0);
            return String.format(Locale.US, "CTCSS %.1f Hz%s", ctcss,
                    snr > 0.0 ? String.format(Locale.US, "  SNR %.1f dB", snr) : "");
        }
        return "等待亚音信号…";
    }

    private void setToneEnabled(boolean enabled) {
        worker.execute(() -> {
            try {
                JSONObject state = GatewayClient.setToneDecoder(enabled);
                ui.post(() -> updateServerState(state));
            } catch (Exception e) {
                ui.post(() -> Toast.makeText(this, "亚音设置失败", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private String dmrSlotText(JSONObject dmr) {
        String value = dmr == null ? "" : dmr.optString("slot", "");
        if ("0".equals(value)) return "1";
        if ("1".equals(value)) return "2";
        return value.isEmpty() ? "--" : value;
    }

    private String dmrTypeText(JSONObject dmr) {
        String type = dmr == null ? "" : dmr.optString("type", "");
        if ("group".equalsIgnoreCase(type)) return "组呼";
        if ("direct".equalsIgnoreCase(type)) return "直呼";
        return type.isEmpty() ? "--" : type;
    }

    private String dmrColorCode(JSONObject dmr) {
        String value = dmrField(dmr, "colorcode", "color_code", "colourcode", "cc");
        return value.isEmpty() ? "--" : value;
    }

    private String dmrField(JSONObject object, String... names) {
        if (object == null) return "";
        for (String name : names) {
            Object raw = object.opt(name);
            if (raw == null || raw == JSONObject.NULL) continue;
            String value = String.valueOf(raw).trim();
            if (!value.isEmpty() && !"null".equalsIgnoreCase(value)) return value;
        }
        String[] nestedNames = {"additional", "data", "metadata", "info", "details"};
        for (String nestedName : nestedNames) {
            JSONObject nested = object.optJSONObject(nestedName);
            if (nested != null) {
                String value = dmrField(nested, names);
                if (!value.isEmpty()) return value;
            }
        }
        return "";
    }

    private String dmrSlotSummary(int slot) {
        JSONObject dmr = dmrSlots == null ? null : dmrSlots.optJSONObject(String.valueOf(slot));
        if (dmr == null || dmr.length() == 0) return "TS" + (slot + 1) + " 等待";
        String source = dmr.optString("source", "--");
        String target = dmr.optString("target", "--");
        String type = dmrTypeText(dmr);
        String targetLabel = "组呼".equals(type) ? "TG " : "目标 ";
        return "TS" + (slot + 1) + " " + type + " " + targetLabel + target
                + " CC " + dmrColorCode(dmr) + " ID " + source;
    }

    private String dmrSlotDetail(int slot) {
        JSONObject dmr = dmrSlots == null ? null : dmrSlots.optJSONObject(String.valueOf(slot));
        if (dmr == null || dmr.length() == 0) return "时隙 " + (slot + 1) + "：等待解码…";
        JSONObject additional = dmr.optJSONObject("additional");
        String callsign = additional == null ? "" : additional.optString("callsign", "");
        String alias = dmr.optString("talkeralias", callsign);
        String type = dmrTypeText(dmr);
        String targetLabel = "组呼".equals(type) ? "组号：" : "目标：";
        return "时隙 " + (slot + 1)
                + "\n  类型：" + type
                + "  色码：" + dmrColorCode(dmr)
                + "\n  源 ID：" + dmr.optString("source", "--")
                + "  " + targetLabel + dmr.optString("target", "--")
                + "\n  呼号/别名：" + (alias.isEmpty() ? "--" : alias)
                + "  同步：" + dmr.optString("sync", "--");
    }

    private boolean isDmrAvailable() {
        return "vhf".equals(category) || "uhf".equals(category);
    }

    private void updateDmrUi() {
        boolean available = isDmrAvailable();
        boolean actionable = available || dmrEnabled;
        boolean toneInfo = toneEnabled && latestTone != null && latestTone.optBoolean("available", false);
        boolean showInfo = available && (dmrEnabled || toneInfo);
        if (dmrSummary != null) dmrSummary.setVisibility(showInfo ? View.VISIBLE : View.GONE);
        if (dmrButton != null) {
            dmrButton.setText("DMR");
            dmrButton.setEnabled(actionable);
            dmrButton.setAlpha(actionable ? 1f : 0.35f);
            dmrButton.setBackground(categoryBackground(dmrEnabled));
        }
        if (toneButton != null) { toneButton.setText("哑音"); toneButton.setBackground(categoryBackground(toneEnabled)); }
        if (!showInfo || dmrSummary == null) return;
        if (dmrEnabled) dmrSummary.setText(dmrSlotSummary(0) + "  |  " + dmrSlotSummary(1));
        else dmrSummary.setText(toneSummaryText());
    }

    private void showDmrDialog() {
        if (!isDmrAvailable() && !dmrEnabled) {
            Toast.makeText(this, "DMR 仅适用于 VHF/UHF", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!dmrEnabled) {
            new AlertDialog.Builder(this)
                    .setTitle("DMR 解码")
                    .setMessage("仅 VHF/UHF 可用。开启后由 OpenWebRX 自动切换 DMR 解调、带宽和双时隙音频。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("开启DMR", (d, w) -> setDmrEnabled(true))
                    .show();
            return;
        }
        String message = dmrSlotDetail(0) + "\n\n" + dmrSlotDetail(1);
        new AlertDialog.Builder(this)
                .setTitle("DMR 双时隙解码")
                .setMessage(message)
                .setNegativeButton("关闭窗口", null)
                .setPositiveButton("关闭DMR", (d, w) -> setDmrEnabled(false))
                .show();
    }

    private void setDmrEnabled(boolean enabled) {
        if (enabled && !isDmrAvailable()) {
            Toast.makeText(this, "DMR 仅适用于 VHF/UHF", Toast.LENGTH_SHORT).show();
            return;
        }
        worker.execute(() -> {
            try {
                JSONObject state = GatewayClient.setDmrDecode(enabled);
                ui.post(() -> {
                    updateServerState(state);
                    playbackStatus = "正在启动音频";
                    updateTopStatus();
                    if (sdrPlayer == null) {
                        sdrPlayer = new SdrPlayer(this);
                        sdrPlayer.setListener(this);
                    }
                    sdrPlayer.setSquelchEnabled(currentSquelchEnabled);
                    sdrPlayer.prepareForTuning();
                    sdrPlayer.play(GatewayClient.adpcmStreamUrl(), currentLabel, "DMR 解码");
                });
            } catch (Exception e) {
                ui.post(() -> Toast.makeText(this, "DMR 设置失败：" + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void showChannelManagerDialog() {
        stopScan(null);
        final List<Preset> visible = new ArrayList<>(visiblePresets());
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("频道管理")
                .setNegativeButton("关闭", null)
                .setPositiveButton("新增频道", (dialog, which) -> {
                    stopScan(null);
                    showChannelEditorDialog(null, true);
                });
        if (visible.isEmpty()) {
            builder.setMessage("当前页面暂无频道，可以新增一个自定义频道。");
        } else {
            String[] labels = new String[visible.size()];
            for (int i = 0; i < visible.size(); i++) {
                Preset preset = visible.get(i);
                labels[i] = frequencyShort(preset.freq) + " MHz  "
                        + modeDisplay(preset) + "  " + displayChannelName(preset);
            }
            builder.setItems(labels, (dialog, which) -> {
                stopScan(null);
                showChannelEditorDialog(visible.get(which), false);
            });
        }
        builder.show();
    }

    private void showChannelEditorDialog(Preset original, boolean isNew) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(4), dp(12), dp(2));

        TextView nameLabel = text("频道名称", 14, SUB, true);
        box.addView(nameLabel, new LinearLayout.LayoutParams(-1, dp(22)));
        EditText nameInput = new EditText(this);
        nameInput.setId(View.generateViewId());
        nameInput.setSingleLine(true);
        nameInput.setTextSize(18);
        nameInput.setHint("例如：哈尔滨中继");
        if (original != null) nameInput.setText(displayChannelName(original));
        box.addView(nameInput, new LinearLayout.LayoutParams(-1, dp(44)));

        TextView freqLabel = text("频率（整数按 kHz，小数点按 MHz）", 14, SUB, true);
        box.addView(freqLabel, new LinearLayout.LayoutParams(-1, dp(22)));
        EditText freqInput = new EditText(this);
        freqInput.setId(View.generateViewId());
        freqInput.setSingleLine(true);
        freqInput.setTextSize(20);
        freqInput.setHint("例如：438500 或 438.500");
        freqInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if (original != null) freqInput.setText(editableFrequency(original.freq));
        box.addView(freqInput, new LinearLayout.LayoutParams(-1, dp(44)));

        TextView modeLabel = text("模式", 14, SUB, true);
        box.addView(modeLabel, new LinearLayout.LayoutParams(-1, dp(22)));
        final String[] modes = {"LSB", "USB", "CW", "AM", "FM", "NFM", "DMR"};
        Spinner modeSpinner = new Spinner(this);
        modeSpinner.setId(View.generateViewId());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, modes);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        modeSpinner.setAdapter(adapter);
        modeSpinner.setSelection(modeIndexFor(original));
        box.addView(modeSpinner, new LinearLayout.LayoutParams(-1, dp(46)));

        nameInput.setOnKeyListener((view, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) freqInput.requestFocus();
                return true;
            }
            return false;
        });
        freqInput.setOnKeyListener((view, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) modeSpinner.requestFocus();
                return true;
            }
            return false;
        });

        TextView errorText = text("", 13, Color.rgb(190, 48, 48), true);
        errorText.setSingleLine(false);
        box.addView(errorText, new LinearLayout.LayoutParams(-1, dp(32)));

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(isNew ? "新增频道" : "编辑频道")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null);
        if (!isNew) builder.setNeutralButton("删除", null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            WindowManager.LayoutParams lp = dialog.getWindow() == null ? null : dialog.getWindow().getAttributes();
            if (lp != null) {
                lp.width = Math.round(getResources().getDisplayMetrics().widthPixels * 0.94f);
                lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
                dialog.getWindow().setAttributes(lp);
            }
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            Button negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            Button neutral = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            nameInput.setNextFocusDownId(freqInput.getId());
            freqInput.setNextFocusUpId(nameInput.getId());
            freqInput.setNextFocusDownId(modeSpinner.getId());
            modeSpinner.setNextFocusUpId(freqInput.getId());
            modeSpinner.setNextFocusDownId(positive.getId());
            positive.setNextFocusUpId(modeSpinner.getId());
            negative.setNextFocusUpId(modeSpinner.getId());
            if (neutral != null) neutral.setNextFocusUpId(modeSpinner.getId());
            positive.setOnClickListener(v -> {
                try {
                    String name = nameInput.getText().toString().trim();
                    long frequency = parseManualFrequency(freqInput.getText().toString());
                    String mode = modes[modeSpinner.getSelectedItemPosition()];
                    if ("DMR".equals(mode) && !isDmrFrequency(frequency)) {
                        throw new Exception("DMR 仅适用于 VHF/UHF");
                    }
                    Preset saved = buildLocalPreset(original, isNew, name, frequency, mode);
                    ChannelStore.save(this, saved);
                    if (isNew) currentPresetId = saved.id;
                    dialog.dismiss();
                    reloadEffectivePresets(true);
                    playbackStatus = "频道已保存";
                    updateTopStatus();
                    Toast.makeText(this, "频道已保存", Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    errorText.setText(e.getMessage() == null ? "无法保存频道" : e.getMessage());
                }
            });
            if (!isNew && neutral != null) {
                neutral.setOnClickListener(v -> new AlertDialog.Builder(this)
                        .setTitle("删除频道")
                        .setMessage("确定删除“" + displayChannelName(original) + "”吗？")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (confirm, which) -> {
                            ChannelStore.delete(this, original);
                            if (original.id.equals(currentPresetId)) {
                                currentPresetId = "";
                                currentPresetLocal = false;
                            }
                            dialog.dismiss();
                            reloadEffectivePresets(true);
                            Toast.makeText(this, "频道已删除", Toast.LENGTH_SHORT).show();
                        }).show());
            }
            nameInput.requestFocus();
        });
        dialog.show();
    }

    private Preset buildLocalPreset(Preset original, boolean isNew, String requestedName,
                                    long frequency, String selectedMode) {
        String cat = original == null ? category : original.category;
        String catName = original == null ? categoryNameFor(cat) : original.categoryName;
        String sub = original == null
                ? ("uhf".equals(cat) ? uhfSubcategory : "")
                : original.subcategory;
        String subName = subcategoryNameFor(sub);
        String name = requestedName == null ? "" : requestedName.trim();
        if (name.isEmpty()) name = frequencyShort(frequency);
        String mode = selectedMode.toLowerCase(Locale.US);
        if ("fm".equals(mode)) mode = frequency >= 87500000L && frequency <= 108000000L ? "wfm" : "nfm";
        boolean autoSquelch = !"DMR".equals(selectedMode)
                && !"shortwave".equals(cat) && !"broadcast".equals(cat);
        int lowCut;
        int highCut;
        if ("lsb".equals(mode)) {
            lowCut = -2750; highCut = -150;
        } else if ("usb".equals(mode)) {
            lowCut = 150; highCut = 2750;
        } else if ("cw".equals(mode)) {
            lowCut = 700; highCut = 900;
        } else if ("wfm".equals(mode)) {
            lowCut = -75000; highCut = 75000;
        } else {
            lowCut = -4000; highCut = 4000;
        }
        String id = isNew ? ChannelStore.newId() : original.id;
        String profile = original == null ? "" : original.profile;
        return new Preset(id, name, frequencyShort(frequency), cat, catName, sub, name,
                profile, frequency, mode, lowCut, highCut,
                autoSquelch ? "auto" : "off", autoSquelch ? -38 : -150, true);
    }

    private String displayChannelName(Preset preset) {
        if (preset.description != null && !preset.description.trim().isEmpty()) {
            return preset.description;
        }
        return preset.name == null ? frequencyShort(preset.freq) : preset.name;
    }

    private int modeIndexFor(Preset preset) {
        String mode = preset == null || preset.mode == null ? "usb" : preset.mode.toLowerCase(Locale.US);
        if ("lsb".equals(mode)) return 0;
        if ("usb".equals(mode)) return 1;
        if ("cw".equals(mode)) return 2;
        if ("am".equals(mode)) return 3;
        if ("wfm".equals(mode)) return 4;
        if ("nfm".equals(mode)) return 5;
        if ("dmr".equals(mode)) return 6;
        return 1;
    }

    private String categoryNameFor(String id) {
        for (int i = 0; i < categoryIds.length; i++) {
            if (categoryIds[i].equals(id)) return categoryNames[i];
        }
        return id;
    }

    private String subcategoryNameFor(String id) {
        for (int i = 0; i < uhfSubIds.length; i++) {
            if (uhfSubIds[i].equals(id)) return uhfSubNames[i];
        }
        return "";
    }

    private boolean isDmrFrequency(long frequency) {
        return (frequency >= 136000000L && frequency <= 174000000L)
                || (frequency >= 420000000L && frequency <= 470000000L);
    }

    private void showManualTuneDialog() {
        if (profile != null && profile.isTouchOptimized()) {
            showTouchManualTuneDialog();
        } else {
            showCompactManualTuneDialog();
        }
    }

    private void showTouchManualTuneDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(10), dp(2), dp(10), dp(2));

        TextView dialogTitle = text("手动输入频率", 21, TEXT, true);
        dialogTitle.setGravity(Gravity.CENTER);
        dialogTitle.setIncludeFontPadding(false);
        box.addView(dialogTitle, new LinearLayout.LayoutParams(-1, dp(30)));

        LinearLayout inputTitleRow = new LinearLayout(this);
        inputTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        inputTitleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView inputTitle = text("频率输入", 16, SUB, true);
        inputTitleRow.addView(inputTitle, new LinearLayout.LayoutParams(0, dp(22), 1f));
        TextView autoHint = text("自动识别 kHz / MHz", 13, ACCENT, true);
        autoHint.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        inputTitleRow.addView(autoHint, new LinearLayout.LayoutParams(dp(190), dp(22)));
        box.addView(inputTitleRow, new LinearLayout.LayoutParams(-1, dp(22)));

        final StringBuilder entered = new StringBuilder();
        LinearLayout displayRow = new LinearLayout(this);
        displayRow.setOrientation(LinearLayout.HORIZONTAL);
        displayRow.setGravity(Gravity.CENTER_VERTICAL);

        final TextView display = text("输入频率", 28, SUB, true);
        display.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        display.setSingleLine(true);
        display.setIncludeFontPadding(false);
        display.setPadding(dp(12), 0, dp(12), 0);
        display.setBackground(cardBackground(false));
        displayRow.addView(display, new LinearLayout.LayoutParams(0, dp(46), 1f));

        TextView clear = manualPadButton("清空", 15);
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(dp(76), dp(46));
        clearParams.setMargins(dp(8), 0, 0, 0);
        displayRow.addView(clear, clearParams);
        box.addView(displayRow, new LinearLayout.LayoutParams(-1, dp(46)));

        final Runnable refresh = () -> {
            String value = entered.toString();
            if (value.isEmpty()) {
                display.setText("输入频率");
                display.setTextColor(SUB);
            } else {
                display.setText(value);
                display.setTextColor(TEXT);
            }
        };

        TextView errorText = text("", 13, Color.rgb(190, 48, 48), true);
        errorText.setSingleLine(true);
        errorText.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(errorText, new LinearLayout.LayoutParams(-1, dp(18)));

        LinearLayout mainRow = new LinearLayout(this);
        mainRow.setOrientation(LinearLayout.HORIZONTAL);
        mainRow.setGravity(Gravity.TOP);

        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        String[][] keys = {
                {"1", "2", "3"}, {"4", "5", "6"},
                {"7", "8", "9"}, {".", "0", "⌫"}
        };
        for (String[] keyRow : keys) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (String key : keyRow) {
                TextView keyView = manualPadButton(key, 25);
                keyView.setOnClickListener(v -> {
                    errorText.setText("");
                    if ("⌫".equals(key)) {
                        if (entered.length() > 0) entered.deleteCharAt(entered.length() - 1);
                    } else if (".".equals(key)) {
                        if (entered.indexOf(".") < 0 && entered.length() < 12) {
                            if (entered.length() == 0) entered.append('0');
                            entered.append('.');
                        }
                    } else if (entered.length() < 12) {
                        entered.append(key);
                    }
                    refresh.run();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
                lp.setMargins(dp(2), dp(2), dp(2), dp(2));
                row.addView(keyView, lp);
            }
            pad.addView(row, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        mainRow.addView(pad, new LinearLayout.LayoutParams(0, dp(184), 1.32f));

        LinearLayout modePanel = new LinearLayout(this);
        modePanel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams modePanelParams = new LinearLayout.LayoutParams(0, dp(184), 0.82f);
        modePanelParams.setMargins(dp(10), 0, 0, 0);
        TextView modeTitle = text("常用模式", 16, SUB, true);
        modeTitle.setGravity(Gravity.CENTER);
        modePanel.addView(modeTitle, new LinearLayout.LayoutParams(-1, dp(26)));

        final String[] modes = {"CW", "LSB", "USB", "FM", "AM"};
        String normalized = currentMode == null ? "" : currentMode.toLowerCase(Locale.US);
        int selectedMode = "cw".equals(normalized) ? 0 : "lsb".equals(normalized) ? 1
                : "usb".equals(normalized) ? 2
                : ("nfm".equals(normalized) || "wfm".equals(normalized)) ? 3
                : "am".equals(normalized) ? 4 : 2;
        final String[] selected = {modes[selectedMode]};
        final TextView[] modeButtons = new TextView[modes.length];
        for (int i = 0; i < modes.length; i++) {
            final int modeIndex = i;
            TextView modeButton = manualPadButton(modes[i], 19);
            modeButton.setOnClickListener(v -> {
                selected[0] = modes[modeIndex];
                errorText.setText("");
                for (int j = 0; j < modeButtons.length; j++) {
                    boolean active = modes[j].equals(selected[0]);
                    modeButtons[j].setBackground(categoryBackground(active));
                    modeButtons[j].setTextColor(active ? ACCENT : TEXT);
                }
            });
            modeButtons[i] = modeButton;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1f);
            lp.setMargins(dp(2), dp(2), dp(2), dp(2));
            modePanel.addView(modeButton, lp);
        }
        for (int i = 0; i < modeButtons.length; i++) {
            boolean active = modes[i].equals(selected[0]);
            modeButtons[i].setBackground(categoryBackground(active));
            modeButtons[i].setTextColor(active ? ACCENT : TEXT);
        }
        mainRow.addView(modePanel, modePanelParams);
        box.addView(mainRow, new LinearLayout.LayoutParams(-1, dp(184)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        TextView cancel = manualPadButton("取消", 18);
        TextView tune = manualPadButton("调谐", 18);
        tune.setTextColor(Color.WHITE);
        tune.setBackground(categoryBackground(true));
        LinearLayout.LayoutParams actionLeft = new LinearLayout.LayoutParams(0, dp(42), 1f);
        actionLeft.setMargins(0, dp(8), dp(4), 0);
        LinearLayout.LayoutParams actionRight = new LinearLayout.LayoutParams(0, dp(42), 1f);
        actionRight.setMargins(dp(4), dp(8), 0, 0);
        actions.addView(cancel, actionLeft);
        actions.addView(tune, actionRight);
        box.addView(actions, new LinearLayout.LayoutParams(-1, dp(50)));

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(box)
                .create();
        clear.setOnClickListener(v -> {
            entered.setLength(0);
            errorText.setText("");
            refresh.run();
        });
        cancel.setOnClickListener(v -> dialog.dismiss());
        tune.setOnClickListener(v -> {
            try {
                long frequency = parseManualFrequency(entered.toString());
                String mode = selected[0];
                dialog.dismiss();
                tuneManual(frequency, mode);
            } catch (Exception e) {
                errorText.setText(e.getMessage() == null ? "请输入有效频率" : e.getMessage());
            }
        });
        dialog.setOnShowListener(ignored -> {
            android.view.Window window = dialog.getWindow();
            if (window != null) {
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.width = Math.round(getResources().getDisplayMetrics().widthPixels * 0.96f);
                lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
                lp.gravity = Gravity.CENTER;
                window.setGravity(Gravity.CENTER);
                window.setAttributes(lp);
            }
        });
        dialog.show();
    }

    private void showCompactManualTuneDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(10), dp(2), dp(10), 0);

        TextView hint = text("整数按 KHz，带小数点按 MHz", 12, SUB, false);
        box.addView(hint, new LinearLayout.LayoutParams(-1, dp(18)));

        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(20);
        input.setHint("例：14150 或 14.150");
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setSelectAllOnFocus(true);
        input.setPadding(dp(7), 0, dp(7), 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, dp(38)));

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView modeLabel = text("模式", 15, SUB, true);
        modeLabel.setGravity(Gravity.CENTER_VERTICAL);
        modeLabel.setIncludeFontPadding(false);
        modeRow.addView(modeLabel, new LinearLayout.LayoutParams(dp(52), -1));
        final String[] modes = {"CW", "LSB", "USB", "FM", "AM"};
        Spinner modeSpinner = new Spinner(this);
        modeSpinner.setGravity(Gravity.CENTER_VERTICAL);
        modeSpinner.setPadding(0, 0, 0, 0);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, modes);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        modeSpinner.setAdapter(adapter);
        String normalized = currentMode == null ? "" : currentMode.toLowerCase(Locale.US);
        int selectedMode = "cw".equals(normalized) ? 0 : "lsb".equals(normalized) ? 1
                : "usb".equals(normalized) ? 2 : ("nfm".equals(normalized) || "wfm".equals(normalized)) ? 3
                : "am".equals(normalized) ? 4 : 2;
        modeSpinner.setSelection(selectedMode);
        modeRow.addView(modeSpinner, new LinearLayout.LayoutParams(0, -1, 1f));
        box.addView(modeRow, new LinearLayout.LayoutParams(-1, dp(42)));

        TextView errorText = text("", 12, Color.rgb(190, 48, 48), true);
        errorText.setSingleLine(true);
        box.addView(errorText, new LinearLayout.LayoutParams(-1, dp(18)));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("手动输入频率")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("调谐", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            Button negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            input.setId(View.generateViewId());
            modeSpinner.setId(View.generateViewId());
            negative.setId(View.generateViewId());
            positive.setId(View.generateViewId());
            input.setNextFocusDownId(modeSpinner.getId());
            modeSpinner.setNextFocusUpId(input.getId());
            modeSpinner.setNextFocusDownId(positive.getId());
            negative.setNextFocusUpId(input.getId());
            negative.setNextFocusRightId(positive.getId());
            positive.setNextFocusUpId(modeSpinner.getId());
            positive.setNextFocusLeftId(negative.getId());
            negative.setNextFocusDownId(negative.getId());
            positive.setNextFocusDownId(positive.getId());
            positive.setOnClickListener(v -> {
                try {
                    long frequency = parseManualFrequency(input.getText().toString());
                    String mode = String.valueOf(modeSpinner.getSelectedItem());
                    dialog.dismiss();
                    tuneManual(frequency, mode);
                } catch (Exception e) {
                    errorText.setText(e.getMessage() == null ? "请输入有效频率" : e.getMessage());
                    input.requestFocus();
                }
            });
            input.requestFocus();
        });
        dialog.show();
    }

    private long parseManualFrequency(String rawValue) throws Exception {
        String raw = rawValue == null ? "" : rawValue.trim().replace(',', '.');
        if (raw.isEmpty()) throw new Exception("请输入频率");
        boolean useMhz = raw.contains(".");
        double value = Double.parseDouble(raw);
        long frequency = Math.round(value * (useMhz ? 1000000.0 : 1000.0));
        if (frequency < 100000L || frequency > 2000000000L) {
            throw new Exception("频率超出范围");
        }
        return frequency;
    }

    private TextView manualPadButton(String label, float textSize) {
        TextView view = text(label, textSize, TEXT, true);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setIncludeFontPadding(false);
        view.setFocusable(true);
        view.setClickable(true);
        view.setBackground(categoryBackground(false));
        view.setPadding(dp(2), 0, dp(2), 0);
        return view;
    }

    private void tuneManual(long frequency, String mode) {
        final int requestGeneration = ++selectionGeneration;
        selectionInFlight = true;
        currentPresetId = "manual";
        currentPresetLocal = true;
        currentLabel = String.format(Locale.US, "%.3f %s", frequency / 1000000.0, mode);
        playbackStatus = "正在调谐";
        updateTopStatus();
        pauseSpectrumForTuning();
        worker.execute(() -> {
            try {
                if (requestGeneration != selectionGeneration) return;
                JSONObject state = GatewayClient.tune(frequency, mode, currentSquelchEnabled);
                ui.post(() -> {
                    if (requestGeneration != selectionGeneration) return;
                    selectionInFlight = false;
                    updateServerState(state);
                    playbackStatus = "正在启动音频";
                    updateTopStatus();
                    if (sdrPlayer == null) {
                        sdrPlayer = new SdrPlayer(this);
                        sdrPlayer.setListener(this);
                    }
                    sdrPlayer.setSquelchEnabled(currentSquelchEnabled);
                    boolean continuous = frequency < 30000000L
                            || (frequency >= 87500000L && frequency <= 108000000L);
                    sdrPlayer.setRecordingContext(formatFrequency(frequency), "手动调谐",
                            mode == null ? "" : mode.toUpperCase(Locale.US), continuous);
                    sdrPlayer.prepareForTuning();
                    sdrPlayer.play(GatewayClient.adpcmStreamUrl(), currentLabel, "手动输入频率");
                    resumeSpectrumAfterTuning();
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (requestGeneration != selectionGeneration) return;
                    selectionInFlight = false;
                    playbackStatus = "调谐失败";
                    updateTopStatus();
                    resumeSpectrumAfterTuning();
                    Toast.makeText(this, "调谐失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void startPlayback(Preset preset) {
        if (sdrPlayer == null) {
            sdrPlayer = new SdrPlayer(this);
            sdrPlayer.setListener(this);
        }
        sdrPlayer.setSquelchEnabled("auto".equalsIgnoreCase(preset.squelchMode));
        boolean continuous = "shortwave".equals(preset.category) || "broadcast".equals(preset.category);
        sdrPlayer.setRecordingContext(formatFrequency(preset.freq), preset.name,
                preset.mode == null ? "" : preset.mode.toUpperCase(Locale.US), continuous);
        sdrPlayer.prepareForTuning();
        sdrPlayer.play(GatewayClient.adpcmStreamUrl(), preset.name, cleanDescription(preset.description));
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_F12) return true;
        View authFocus = getCurrentFocus();
        if (authScreen && authFocus instanceof EditText) {
            if (event.getAction() == KeyEvent.ACTION_UP
                    && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                    || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_F1
                    || code == KeyEvent.KEYCODE_F2 || code == KeyEvent.KEYCODE_F3)) {
                handleLogin();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
        // Let hardware number keys type into any dialog input instead of being
        // interpreted as global channel shortcuts.
        if (authFocus instanceof EditText) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            if (code >= KeyEvent.KEYCODE_1 && code <= KeyEvent.KEYCODE_9) {
                int index = code - KeyEvent.KEYCODE_1;
                List<Preset> visible = visiblePresets();
                if (index < visible.size()) {
                    stopScan(null);
                    selectPreset(visible.get(index));
                    return true;
                }
            }
            if (code == KeyEvent.KEYCODE_SOFT_LEFT || code == KeyEvent.KEYCODE_F1
                    || code == KeyEvent.KEYCODE_F2 || code == KeyEvent.KEYCODE_F3) {
                activateFocused();
                return true;
            }
        }
        if (event.getAction() == KeyEvent.ACTION_UP
                && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
            activateFocused();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void activateFocused() {
        View focused = getCurrentFocus();
        if (focused != null && focused.isClickable()) focused.performClick();
    }

    private void ensureVisible(View view) {
        if (scroll == null || grid == null || view == null) return;
        view.post(() -> {
            if (scroll == null || grid == null || view.getParent() == null) return;
            try {
                Rect rect = new Rect();
                view.getDrawingRect(rect);
                grid.offsetDescendantRectToMyCoords(view, rect);
                scroll.requestChildRectangleOnScreen(grid, rect, true);
            } catch (IllegalArgumentException ignored) {
                // The card can be replaced while its queued focus callback runs.
            }
        });
    }

    private void confirmExit() {
        if (exitRequested) return;
        stopScan(null);
        new AlertDialog.Builder(this)
                .setTitle("退出 ARCH-SDR")
                .setMessage("将停止收音、通知和后台播放。")
                .setNegativeButton("取消", null)
                .setPositiveButton("退出", (dialog, which) -> exitApplication())
                .show();
    }

    private void exitApplication() {
        if (exitRequested) return;
        exitRequested = true;
        playbackStatus = "正在退出";
        updateTopStatus();
        ui.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        pollWorker.shutdownNow();
        presetWorker.shutdownNow();
        stopSpectrumStream();
        spectrumWorker.shutdownNow();
        // Clear the recovery record synchronously before tearing down the
        // service. Otherwise a START_STICKY recreation can resurrect playback.
        getSharedPreferences("arch_sdr_pnc", MODE_PRIVATE).edit()
                .remove("playback_stream_url")
                .remove("playback_stream_title")
                .remove("playback_stream_subtitle")
                .commit();
        if (sdrPlayer != null) sdrPlayer.shutdown();
        try {
            startService(new Intent(this, SdrPlaybackService.class)
                    .setAction(SdrPlaybackService.ACTION_STOP));
        } catch (Throwable ignored) {}
        try { stopService(new Intent(this, SdrPlaybackService.class)); } catch (Throwable ignored) {}
        NotificationManager notifications = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (notifications != null) notifications.cancelAll();
        finishAndRemoveTask();
        // Let Android commit foreground-service shutdown and notification
        // removal before the process is terminated. Use a separate thread so
        // Activity.onDestroy() cannot cancel this final cleanup callback.
        new Thread(() -> {
            try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
            Process.killProcess(Process.myPid());
            System.exit(0);
        }, "ARCH-SDR-Shutdown").start();
    }

    @Override
    public void onBackPressed() {
        if (spectrumFullscreen) {
            exitSpectrumFullscreen();
            return;
        }
        if (scanning) {
            stopScan(sdrPlayer != null && sdrPlayer.isPlaying() ? "播放中" : "扫描停止");
            return;
        }
        if (authScreen || "shortwave".equals(category)) {
            confirmExit();
            return;
        }
        category = "shortwave";
        buildCategories();
        updateUhfSubBarVisibility();
        renderPresets(true);
    }

    @Override
    public void onPlaybackState(String message, boolean playing) {
        runOnUiThread(() -> {
            if (scanning) {
                if (!scanMonitoring) {
                    playbackStatus = scanProgressText.isEmpty()
                            ? (playing ? "扫描中" : "扫描连接") : scanProgressText;
                }
            } else if (recordingEnabled && playing) playbackStatus = "播放中·录音中";
            else playbackStatus = message == null ? "" : message;
            updateTopStatus();
        });
    }

    @Override
    public void onRecordingState(boolean recording, String message) {
        runOnUiThread(() -> {
            recordingEnabled = recording;
            updateRecordButton();
            if (message != null && !message.isEmpty()
                    && (message.contains("失败") || message.contains("不可用") || message.contains("内部"))) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            }
            if (!recording) {
                playbackStatus = message == null || message.isEmpty() ? "录音已关闭" : message;
                updateTopStatus();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (sdrPlayer != null) {
            sdrPlayer.setListener(this);
            sdrPlayer.setGainDb(preferences.getInt("audio_gain_db", 0));
        }
        if (spectrumEnabled) startSpectrumStream();
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        stopSpectrumStream();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopScan(null);
        ui.removeCallbacks(scanMonitorRunnable);
        scanWorker.shutdownNow();
        if (sdrPlayer != null) { sdrPlayer.setListener(null); sdrPlayer.release(); }
        worker.shutdownNow();
        pollWorker.shutdownNow();
        presetWorker.shutdownNow();
        stopSpectrumStream();
        spectrumWorker.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private StateListDrawable cardBackground(boolean selected) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, rounded(CARD, 6, FOCUS, 2));
        states.addState(new int[]{android.R.attr.state_selected}, rounded(Color.rgb(221, 241, 252), 6, ACCENT, 1));
        states.addState(new int[]{}, rounded(selected ? Color.rgb(221, 241, 252) : CARD, 6,
                selected ? ACCENT : BORDER, 1));
        return states;
    }

    private StateListDrawable recordBackground(boolean active) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                rounded(active ? Color.rgb(196, 32, 32) : Color.rgb(255, 239, 215),
                        6, FOCUS, 2));
        states.addState(new int[]{},
                rounded(active ? Color.rgb(205, 38, 38) : Color.rgb(249, 252, 254),
                        6, active ? Color.rgb(205, 38, 38) : BORDER, 1));
        return states;
    }

    private StateListDrawable categoryBackground(boolean selected) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, rounded(Color.rgb(255, 239, 215), 6, FOCUS, 2));
        states.addState(new int[]{android.R.attr.state_selected}, rounded(Color.rgb(218, 239, 252), 6, ACCENT, 1));
        states.addState(new int[]{}, rounded(selected ? Color.rgb(218, 239, 252) : Color.rgb(249, 252, 254), 6,
                selected ? ACCENT : BORDER, 1));
        return states;
    }

    private GradientDrawable rounded(int fill, float radius, int stroke, float strokeWidth) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        d.setStroke(Math.max(1, dp(strokeWidth)), stroke);
        return d;
    }

    private final class SpectrumView extends View {
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint buttonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path linePath = new Path();
        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector gestureDetector;
        private SpectrumFrame frame;
        private String waiting = "频谱未开启";
        private float zoom = 1f;
        private long selectedFrequency;
        private String signalText = "场强 --";
        private boolean fullscreen;
        private boolean fullscreenPressed;

        SpectrumView(Context context) {
            super(context);
            setBackground(rounded(Color.rgb(12, 25, 35), 7, BORDER, 1));
            gridPaint.setColor(Color.rgb(45, 70, 87));
            gridPaint.setStrokeWidth(dp(1));
            linePaint.setColor(Color.rgb(49, 210, 151));
            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeWidth(dp(2));
            markerPaint.setColor(Color.rgb(255, 170, 55));
            markerPaint.setStrokeWidth(dp(2));
            textPaint.setColor(Color.rgb(185, 207, 220));
            textPaint.setTextSize(dp(11));
            buttonPaint.setColor(Color.rgb(27, 78, 107));
            scaleDetector = new ScaleGestureDetector(context,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override public boolean onScale(ScaleGestureDetector detector) {
                            setZoom(zoom * detector.getScaleFactor());
                            return true;
                        }
                    });
            gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent event) { return true; }
                @Override public boolean onSingleTapUp(MotionEvent event) {
                    selectFrequencyAt(event.getX());
                    return true;
                }
            });
        }

        void setFrame(SpectrumFrame value) {
            frame = value;
            if (waterfallView != null) waterfallView.addFrame(value);
            invalidate();
        }

        void setWaiting(String value) {
            waiting = value == null ? "" : value;
            frame = null;
            invalidate();
        }

        void zoomIn() { setZoom(zoom * 1.5f); }
        void zoomOut() { setZoom(zoom / 1.5f); }
        void resetZoom() { setZoom(1f); }
        void setSignalText(String value) { signalText = value == null ? "场强 --" : value; invalidate(); }
        void setFullscreen(boolean value) { fullscreen = value; fullscreenPressed = false; invalidate(); }

        private void setZoom(float value) {
            zoom = Math.max(1f, Math.min(16f, value));
            if (spectrumZoomLabel != null) {
                spectrumZoomLabel.setText(String.format(Locale.US, "%.1f×", zoom));
            }
            if (waterfallView != null) waterfallView.setZoom(zoom);
            invalidate();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                fullscreenPressed = fullscreenButtonHit(event.getX(), event.getY());
                if (fullscreenPressed) return true;
            }
            if (fullscreenPressed) {
                if (event.getAction() == MotionEvent.ACTION_UP) {
                    if (fullscreenButtonHit(event.getX(), event.getY())) {
                        MainActivity.this.toggleSpectrumFullscreen();
                    }
                    fullscreenPressed = false;
                } else if (event.getAction() == MotionEvent.ACTION_CANCEL) {
                    fullscreenPressed = false;
                }
                return true;
            }
            scaleDetector.onTouchEvent(event);
            gestureDetector.onTouchEvent(event);
            return true;
        }

        private boolean fullscreenButtonHit(float x, float y) {
            float width = dp(62);
            float height = dp(24);
            float left = getWidth() - width - dp(6);
            float top = dp(4);
            return x >= left && x <= left + width && y >= top && y <= top + height;
        }

        private void drawFullscreenButton(Canvas canvas, int width) {
            float buttonWidth = dp(62);
            float buttonHeight = dp(24);
            float left = width - buttonWidth - dp(6);
            float top = dp(4);
            android.graphics.RectF rect = new android.graphics.RectF(
                    left, top, left + buttonWidth, top + buttonHeight);
            canvas.drawRoundRect(rect, dp(6), dp(6), buttonPaint);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(Color.WHITE);
            canvas.drawText(fullscreen ? "返回" : "全屏", left + buttonWidth / 2f,
                    top + buttonHeight / 2f + dp(4), textPaint);
            textPaint.setColor(Color.rgb(185, 207, 220));
        }

        private void selectFrequencyAt(float x) {
            if (frame == null || frame.sampleRate <= 0 || frame.centerFrequency <= 0 || getWidth() <= 0) return;
            double visibleSpan = frame.sampleRate / zoom;
            double fraction = x / getWidth() - 0.5;
            long frequency = Math.round((frame.centerFrequency + fraction * visibleSpan) / 1000.0) * 1000L;
            selectedFrequency = frequency;
            invalidate();
            MainActivity.this.selectSpectrumFrequency(frequency);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int width = getWidth();
            int height = getHeight();
            if (width <= 0 || height <= 0) return;
            float top = dp(8);
            float bottom = height - dp(22);
            for (int i = 0; i <= 4; i++) {
                float y = top + (bottom - top) * i / 4f;
                canvas.drawLine(0, y, width, y, gridPaint);
            }
            for (int i = 0; i <= 4; i++) {
                float x = width * i / 4f;
                canvas.drawLine(x, top, x, bottom, gridPaint);
            }
            if (frame == null || frame.levels.length == 0) {
                textPaint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(waiting, width / 2f, height / 2f, textPaint);
                return;
            }

            int count = frame.levels.length;
            int visibleCount = Math.max(64, (int) (count / zoom));
            visibleCount = Math.min(count, visibleCount);
            int startIndex = Math.max(0, (count - visibleCount) / 2);
            linePath.reset();
            float minDb = -120f;
            float maxDb = -30f;
            for (int x = 0; x < width; x++) {
                int start = startIndex + (int) ((long) x * visibleCount / width);
                int end = startIndex + (int) ((long) (x + 1) * visibleCount / width);
                if (end <= start) end = start + 1;
                end = Math.min(count, end);
                float value = -140f;
                for (int i = start; i < end; i++) value = Math.max(value, frame.levels[i]);
                float normalized = (value - minDb) / (maxDb - minDb);
                normalized = Math.max(0f, Math.min(1f, normalized));
                float y = bottom - normalized * (bottom - top);
                if (x == 0) linePath.moveTo(x, y);
                else linePath.lineTo(x, y);
            }
            canvas.drawPath(linePath, linePaint);

            double halfSpan = frame.sampleRate / (2.0 * zoom);
            if (selectedFrequency >= frame.centerFrequency - halfSpan
                    && selectedFrequency <= frame.centerFrequency + halfSpan) {
                float markerX = (float) ((selectedFrequency - (frame.centerFrequency - halfSpan))
                        / (2.0 * halfSpan) * width);
                canvas.drawLine(markerX, top, markerX, bottom, markerPaint);
            }
            canvas.drawLine(width / 2f, top, width / 2f, bottom, gridPaint);

            textPaint.setTextAlign(Paint.Align.LEFT);
            textPaint.setColor(Color.rgb(94, 225, 164));
            canvas.drawText(signalText, dp(7), dp(16), textPaint);
            textPaint.setColor(Color.rgb(185, 207, 220));
            drawFullscreenButton(canvas, width);

            textPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("-50", width - dp(5), top + (bottom - top) * 0.25f + dp(4), textPaint);
            canvas.drawText("-75", width - dp(5), top + (bottom - top) * 0.50f + dp(4), textPaint);
            canvas.drawText("-100", width - dp(5), top + (bottom - top) * 0.75f + dp(4), textPaint);
            canvas.drawText("-120", width - dp(5), bottom - dp(3), textPaint);

            String leftFreq = frame.sampleRate > 0
                    ? formatSpectrumMhz((long) (frame.centerFrequency - halfSpan)) : "";
            textPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(leftFreq, dp(7), height - dp(6), textPaint);
            textPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(formatSpectrumMhz(frame.centerFrequency), width / 2f, height - dp(6), textPaint);
            textPaint.setTextAlign(Paint.Align.RIGHT);
            String rightFreq = frame.sampleRate > 0
                    ? formatSpectrumMhz((long) (frame.centerFrequency + halfSpan)) : "";
            canvas.drawText(rightFreq, width - dp(7), height - dp(6), textPaint);
        }

        private String formatSpectrumMhz(long frequency) {
            return frequency <= 0 ? "" : String.format(Locale.US, "%.3f MHz", frequency / 1000000.0);
        }
    }

    private static final class FitTextView extends TextView {
        private final float minTextSp;
        private final float maxTextSp;

        FitTextView(Context context, float minTextSp, float maxTextSp) {
            super(context);
            this.minTextSp = Math.max(8f, minTextSp);
            this.maxTextSp = Math.max(this.minTextSp, maxTextSp);
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            fitToWidth(w);
        }

        @Override public void setText(CharSequence text, BufferType type) {
            super.setText(text, type);
            if (getWidth() > 0) post(() -> fitToWidth(getWidth()));
        }

        private void fitToWidth(int width) {
            if (width <= 0 || getText() == null) return;
            float available = width - getCompoundPaddingLeft() - getCompoundPaddingRight();
            if (available <= 0f) return;
            float scaledDensity = getResources().getDisplayMetrics().scaledDensity;
            float sizePx = maxTextSp * scaledDensity;
            float minPx = minTextSp * scaledDensity;
            getPaint().setTextSize(sizePx);
            while (sizePx > minPx && getPaint().measureText(getText().toString()) > available) {
                sizePx = Math.max(minPx, sizePx - scaledDensity * 0.25f);
                getPaint().setTextSize(sizePx);
            }
            setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx);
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








