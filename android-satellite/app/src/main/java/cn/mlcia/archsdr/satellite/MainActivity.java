package cn.mlcia.archsdr.satellite;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements SensorEventListener, LocationListener {
    private static final String ACTION_USB_PERMISSION = "cn.mlcia.archsdr.satellite.USB_PERMISSION";
    private static final int AIRSPY_VID = 0x1d50;
    private static final int AIRSPY_PID = 0x60a1;
    private static final Set<String> ENABLED_PLUGINS = new HashSet<>(Arrays.asList(
            "libairspy_sdr_support.so",
            "libgk2a_support.so",
            "libnoaa_metop_support.so",
            "libmeteor_support.so",
            "libfengyun2_support.so",
            "libfengyun3_support.so",
            "libfengyun4_support.so",
            "libgoes_support.so",
            "libhimawari_support.so",
            "libelektro_arktika_support.so",
            "libmeteosat_support.so",
            "libinmarsat_support.so",
            "liborbcomm_support.so",
            "libanalog_support.so",
            "libjpss_support.so",
            "libcpp_compos_support.so",
            "libothers_support.so"
    ));
    private static final int BG = Color.rgb(0, 0, 0);
    private static final int SURFACE = Color.rgb(28, 28, 30);
    private static final int SURFACE_RAISED = Color.rgb(44, 44, 46);
    private static final int SURFACE_SOFT = Color.rgb(58, 58, 60);
    private static final int INK = Color.rgb(245, 245, 247);
    private static final int MUTED = Color.rgb(142, 142, 147);
    private static final int BLUE = Color.rgb(10, 132, 255);
    private static final int GREEN = Color.rgb(48, 209, 88);
    private static final int ORANGE = Color.rgb(255, 159, 10);
    private static final int RED = Color.rgb(255, 69, 58);

    public int SDR_FD = -1;
    public int SDR_VID = -1;
    public int SDR_PID = -1;
    public String SDR_PATH = "";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService trackerWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService engineWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService statusWorker = Executors.newSingleThreadExecutor();
    private final List<PipelineInfo> pipelines = new ArrayList<>();
    private final List<TleInfo> tles = new ArrayList<>();

    private UsbManager usbManager;
    private SensorManager sensorManager;
    private Sensor rotationSensor;
    private LocationManager locationManager;
    private Location currentLocation;
    private float phoneHeading = 0f;
    private float magneticDeclination = 0f;
    private float lastSatelliteAzimuth = 0f;
    private boolean hasSatelliteAngle;
    private boolean locationRequested;
    private UsbDeviceConnection usbConnection;
    private BroadcastReceiver usbReceiver;
    private File satRoot;
    private File outputDir;
    private SharedPreferences prefs;
    private volatile boolean assetsReady;
    private volatile boolean nativeConfigured;
    private volatile boolean running;
    private volatile boolean starting;
    private volatile boolean trackBusy;
    private volatile boolean statusBusy;
    private volatile boolean imageBusy;
    private boolean receiverRegistered;
    private int currentPage = 0;
    private int currentGain = 10;
    private long selectedFrequency = 0;
    private long selectedSampleRate = 1000000;
    private String selectedPipeline = "gk2a_lrit";
    private String selectedPipelineName = "GEO-KOMPSAT-2A LRIT";
    private int trackedNorad = -1;
    private String lastImagePath = "";

    private FrameLayout contentHost;
    private TextView pageTitle;
    private TextView devicePill;
    private LinearLayout headerBar;
    private LinearLayout navBar;
    private TextView navReceive;
    private TextView navTrack;
    private TextView navSettings;
    private ScrollView receivePage;
    private ScrollView trackPage;
    private ScrollView settingsPage;
    private ScrollView catalogPage;
    private LinearLayout catalogList;
    private EditText catalogSearch;
    private TextView catalogStatus;
    private TextView pipelineName;
    private TextView pipelineMeta;
    private TextView frequencyDisplay;
    private TextView statusText;
    private TextView statusDetail;
    private TextView imageCaption;
    private TextView tleStatus;
    private TextView trackerMain;
    private TextView trackerMeta;
    private TextView trackerPass;
    private TextView locationText;
    private CompassView compassView;
    private TextView speedLow;
    private TextView speedHigh;
    private EditText tleSearch;
    private ImageView imageView;
    private TextView primaryButton;
    private SeekBar settingsGain;
    private LinearLayout tleList;
    private TextView telemetryPipeline;
    private TextView telemetryRate;
    private TextView telemetryGain;
    private TextView telemetryTle;
    private TextView diagnosticsText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("arch_satellite", MODE_PRIVATE);
        currentGain = prefs.getInt("gain", 10);
        Window window = getWindow();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
        else window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(buildShell());
        applySafeArea();
        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        registerUsbReceiver();
        scanForAirspy();
        prepareEnvironment();
        ui.postDelayed(pollStatus, 700);
        ui.postDelayed(() -> OtaUpdater.check(this, false, (message, update) -> { if (update != null) showUpdatePrompt(update); }), 2200);
    }


    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        scanForAirspy();
    }

    @Override protected void onResume() {
        super.onResume();
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (sensorManager != null) {
            rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            if (rotationSensor == null) rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ORIENTATION);
            if (rotationSensor != null) sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_UI);
        }
        if (hasLocationPermission()) startLocationUpdates();
    }

    @Override protected void onPause() {
        if (sensorManager != null) sensorManager.unregisterListener(this);
        if (locationManager != null) locationManager.removeUpdates(this);
        super.onPause();
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void ensureLocationPermission() {
        if (hasLocationPermission()) { startLocationUpdates(); return; }
        if (locationText != null) locationText.setText("需要定位权限");
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1001);
    }

    private void startLocationUpdates() {
        if (locationManager == null) locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null || !hasLocationPermission()) return;
        locationRequested = true;
        try {
            Location last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (last == null) last = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (last != null) updateLocation(last);
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER))
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5000, 5, this);
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000, 5, this);
        } catch (SecurityException ignored) {}
        if (locationText != null && currentLocation == null) locationText.setText("正在获取位置");
    }

    private void updateLocation(Location location) {
        currentLocation = location;
        magneticDeclination = new GeomagneticField((float) location.getLatitude(), (float) location.getLongitude(), (float) (location.hasAltitude() ? location.getAltitude() : 0), System.currentTimeMillis()).getDeclination();
        if (locationText != null) {
            locationText.setText(String.format(Locale.US, "北纬 %.5f   东经 %.5f   海拔 %.0f m",
                    location.getLatitude(), location.getLongitude(), location.hasAltitude() ? location.getAltitude() : 0));
        }
        if (currentPage == 1) refreshTrack();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1001 && hasLocationPermission()) startLocationUpdates();
        else if (requestCode == 1001 && locationText != null) locationText.setText("定位权限未开启");
    }

    @Override public void onLocationChanged(Location location) { updateLocation(location); }
    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    @Override public void onProviderEnabled(String provider) {}
    @Override public void onProviderDisabled(String provider) {}

    @Override public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_ROTATION_VECTOR) {
            float[] rotation = new float[9];
            float[] orientation = new float[3];
            SensorManager.getRotationMatrixFromVector(rotation, event.values);
            SensorManager.getOrientation(rotation, orientation);
            phoneHeading = (float) ((Math.toDegrees(orientation[0]) + 360.0) % 360.0);
        } else if (event.sensor.getType() == Sensor.TYPE_ORIENTATION) {
            phoneHeading = (event.values[0] + 360f) % 360f;
        }
        if (compassView != null) compassView.setAngles(phoneHeading, magneticDeclination, lastSatelliteAzimuth, hasSatelliteAngle);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private GradientDrawable panel() {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(17, 25, 38), Color.rgb(8, 13, 21)});
        drawable.setCornerRadius(dp(20));
        drawable.setStroke(dp(1), Color.rgb(37, 55, 73));
        return drawable;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(panel());
        card.setElevation(dp(3));
        return card;
    }

    private TextView pill(String value, int background, int textColor, int size) {
        TextView view = text(value, size, textColor, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14), dp(8), dp(14), dp(8));
        view.setBackground(rounded(background, 99));
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    private EditText input(String hint, String value) {
        EditText edit = new EditText(this);
        edit.setHint(hint);
        edit.setText(value);
        edit.setTextSize(16);
        edit.setTextColor(INK);
        edit.setHintTextColor(MUTED);
        edit.setSingleLine(true);
        edit.setPadding(dp(14), 0, dp(14), 0);
        edit.setBackground(rounded(SURFACE_RAISED, 12));
        return edit;
    }

    private LinearLayout.LayoutParams lp(int width, int height) { return new LinearLayout.LayoutParams(width, height); }
    private LinearLayout.LayoutParams weighted(float weight, int height) { return new LinearLayout.LayoutParams(0, height, weight); }

    private void addSpace(LinearLayout parent, int height) {
        parent.addView(new View(this), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(height)));
    }

    private View buildShell() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{Color.rgb(9, 18, 31), Color.rgb(0, 0, 0)}));
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        root.addView(shell, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        headerBar = new LinearLayout(this);
        LinearLayout header = headerBar;
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), getStatusBarHeight() + dp(12), dp(20), dp(10));
        pageTitle = text("ARCH-SDR卫星", 27, INK, true);
        pageTitle.setSingleLine(true);
        pageTitle.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(pageTitle, weighted(1, ViewGroup.LayoutParams.WRAP_CONTENT));
        devicePill = pill("未连接", SURFACE_RAISED, MUTED, 12);
        header.addView(devicePill, lp(dp(82), dp(34)));
        shell.addView(header);
        contentHost = new FrameLayout(this);
        shell.addView(contentHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        receivePage = buildReceivePage();
        trackPage = buildTrackPage();
        settingsPage = buildSettingsPage();
        catalogPage = buildCatalogPage();
        contentHost.addView(receivePage);
        contentHost.addView(trackPage);
        contentHost.addView(settingsPage);
        contentHost.addView(catalogPage);
        trackPage.setVisibility(View.GONE);
        settingsPage.setVisibility(View.GONE);
        catalogPage.setVisibility(View.GONE);
        if (navBar != null) navBar.setVisibility(View.VISIBLE);
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setGravity(Gravity.CENTER);
        navBar.setPadding(dp(16), dp(8), dp(16), dp(8));
        navBar.setBackgroundColor(BG);
        navReceive = navItem("接收");
        navTrack = navItem("寻星");
        navSettings = navItem("设置");
        navBar.addView(navReceive, weighted(1, dp(50)));
        navBar.addView(navTrack, weighted(1, dp(50)));
        navBar.addView(navSettings, weighted(1, dp(50)));
        shell.addView(navBar);
        setPage(0);
        return root;
    }

    private TextView navItem(String label) {
        TextView item = text(label, 14, MUTED, true);
        item.setGravity(Gravity.CENTER);
        item.setClickable(true);
        item.setFocusable(true);
        item.setBackground(rounded(Color.TRANSPARENT, 14));
        return item;
    }

    private ScrollView page() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(6), dp(16), dp(24));
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private LinearLayout pageContent(ScrollView scroll) { return (LinearLayout) scroll.getChildAt(0); }

    private ScrollView buildReceivePage() {
        ScrollView page = page();
        LinearLayout content = pageContent(page);
        LinearLayout hero = card();
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text("当前接收", 14, MUTED, false), weighted(1, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView choose = pill("选择卫星", SURFACE_RAISED, INK, 13);
        choose.setOnClickListener(v -> showCatalog());
        top.addView(choose, lp(dp(92), dp(34)));
        hero.addView(top);
        pipelineName = text("GEO-KOMPSAT-2A LRIT", 23, INK, true);
        pipelineName.setSingleLine(true);
        pipelineName.setEllipsize(TextUtils.TruncateAt.END);
        hero.addView(pipelineName, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));
        pipelineMeta = text("LRIT  ·  1.0 MS/s", 14, MUTED, false);
        hero.addView(pipelineMeta);
        frequencyDisplay = text("1692.140 MHz", 34, BLUE, true);
        frequencyDisplay.setPadding(0, dp(9), 0, dp(5));
        frequencyDisplay.setOnClickListener(v -> showFrequencyEditor());
        hero.addView(frequencyDisplay);
        TextView editFrequency = pill("调整频率", SURFACE_RAISED, INK, 13);
        editFrequency.setOnClickListener(v -> showFrequencyEditor());
        hero.addView(editFrequency, lp(dp(92), dp(34)));
        LinearLayout speedRow = new LinearLayout(this);
        speedRow.setOrientation(LinearLayout.HORIZONTAL);
        speedLow = pill("低速", SURFACE_RAISED, MUTED, 13);
        speedHigh = pill("高速", SURFACE_RAISED, MUTED, 13);
        speedLow.setOnClickListener(v -> selectSpeed(false));
        speedHigh.setOnClickListener(v -> selectSpeed(true));
        speedRow.addView(speedLow, lp(dp(72), dp(34)));
        speedRow.addView(speedHigh, lp(dp(72), dp(34)));
        hero.addView(speedRow);
        primaryButton = pill("开始接收", BLUE, Color.WHITE, 18);
        primaryButton.setOnClickListener(v -> { if (running || starting) stopReceiver(); else startReceiver(); });
        LinearLayout.LayoutParams primaryParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        primaryParams.topMargin = dp(16);
        hero.addView(primaryButton, primaryParams);
        content.addView(hero);

        LinearLayout statusCard = card();
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusParams.topMargin = dp(12);
        content.addView(statusCard, statusParams);
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusText = text("待机", 19, ORANGE, true);
        statusRow.addView(statusText, weighted(1, ViewGroup.LayoutParams.WRAP_CONTENT));
        statusRow.addView(text("Airspy R2", 13, MUTED, false));
        statusCard.addView(statusRow);
        statusDetail = text("等待接收", 13, MUTED, false);
        statusCard.addView(statusDetail);

        LinearLayout telemetry = card();
        LinearLayout.LayoutParams telemetryParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        telemetryParams.topMargin = dp(12);
        content.addView(telemetry, telemetryParams);
        telemetry.addView(text("系统状态", 18, INK, true));
        LinearLayout telemetryGrid = new LinearLayout(this);
        telemetryGrid.setOrientation(LinearLayout.HORIZONTAL);
        telemetryPipeline = telemetryCell("管线", "等待目录");
        telemetryRate = telemetryCell("采样", "--");
        telemetryGain = telemetryCell("增益", currentGain + " dB");
        telemetryTle = telemetryCell("TLE", "--");
        telemetryGrid.addView(telemetryPipeline, weighted(1, dp(62)));
        telemetryGrid.addView(telemetryRate, weighted(1, dp(62)));
        telemetryGrid.addView(telemetryGain, weighted(1, dp(62)));
        telemetryGrid.addView(telemetryTle, weighted(1, dp(62)));
        telemetry.addView(telemetryGrid);

        LinearLayout imageCard = card();
        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        imageParams.topMargin = dp(12);
        content.addView(imageCard, imageParams);
        imageCard.addView(text("最新图像", 20, INK, true));
        imageCaption = text("", 13, MUTED, false);
        imageCard.addView(imageCaption);
        imageView = new ImageView(this);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageView.setBackgroundColor(Color.rgb(10, 10, 10));
        imageView.setAdjustViewBounds(true);
        LinearLayout.LayoutParams imageViewParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(250));
        imageViewParams.topMargin = dp(10);
        imageCard.addView(imageView, imageViewParams);
        return page;
    }

    private TextView telemetryCell(String label, String value) {
        TextView cell = text(label + "\n" + value, 14, INK, false);
        cell.setLineSpacing(dp(3), 1.0f);
        cell.setGravity(Gravity.CENTER_VERTICAL);
        cell.setPadding(dp(4), 0, dp(4), 0);
        return cell;
    }

    private ScrollView buildCatalogPage() {
        ScrollView page = page();
        LinearLayout content = pageContent(page);
        LinearLayout backRow = new LinearLayout(this);
        backRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView back = pill("‹  返回", SURFACE_RAISED, INK, 14);
        back.setOnClickListener(v -> setPage(0));
        backRow.addView(back, lp(dp(80), dp(38)));
        content.addView(backRow);
        content.addView(text("选择卫星", 29, INK, true));
        addSpace(content, 10);
        catalogSearch = input("搜索卫星或接收模式", "");
        catalogSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderCatalog(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        content.addView(catalogSearch, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        catalogStatus = text("加载中", 14, MUTED, false);
        catalogStatus.setOnClickListener(v -> { if (!assetsReady) prepareEnvironment(); });
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusParams.topMargin = dp(10);
        content.addView(catalogStatus, statusParams);
        catalogList = new LinearLayout(this);
        catalogList.setOrientation(LinearLayout.VERTICAL);
        content.addView(catalogList);
        return page;
    }

    private ScrollView buildTrackPage() {
        ScrollView page = page();
        LinearLayout content = pageContent(page);
        content.addView(text("寻星", 29, INK, true));
        addSpace(content, 10);
        LinearLayout location = card();
        location.addView(text("观测位置", 18, INK, true));
        locationText = text("定位中", 14, MUTED, false);
        location.addView(locationText);
        TextView locate = pill("重新定位", SURFACE_RAISED, INK, 13);
        locate.setOnClickListener(v -> ensureLocationPermission());
        location.addView(locate, lp(dp(92), dp(34)));
        compassView = new CompassView(this);
        location.addView(compassView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(230)));
        content.addView(location);

        LinearLayout trackCard = card();
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trackParams.topMargin = dp(12);
        content.addView(trackCard, trackParams);
        trackerMain = text("选择 TLE 卫星", 22, INK, true);
        trackCard.addView(trackerMain);
        trackerMeta = text("", 14, MUTED, false);
        trackCard.addView(trackerMeta);
        trackerPass = text("", 14, MUTED, false);
        trackCard.addView(trackerPass);
        TextView refreshTrack = pill("刷新轨道", SURFACE_RAISED, INK, 13);
        refreshTrack.setOnClickListener(v -> refreshTrack());
        trackCard.addView(refreshTrack, lp(dp(94), dp(34)));

        LinearLayout tleCard = card();
        LinearLayout.LayoutParams tleParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tleParams.topMargin = dp(12);
        content.addView(tleCard, tleParams);
        tleCard.addView(text("卫星目录", 18, INK, true));
        tleSearch = input("搜索 TLE", "");
        tleSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderTleList(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        tleCard.addView(tleSearch, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        tleStatus = text("尚未加载", 13, MUTED, false);
        LinearLayout.LayoutParams tleStatusParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tleStatusParams.topMargin = dp(8);
        tleCard.addView(tleStatus, tleStatusParams);
        TextView updateTle = pill("更新 TLE", SURFACE_RAISED, INK, 13);
        updateTle.setOnClickListener(v -> refreshTle());
        tleCard.addView(updateTle, lp(dp(88), dp(34)));
        tleList = new LinearLayout(this);
        tleList.setOrientation(LinearLayout.VERTICAL);
        tleCard.addView(tleList);
        return page;
    }

    private ScrollView buildSettingsPage() {
        ScrollView page = page();
        LinearLayout content = pageContent(page);
        content.addView(text("设置", 29, INK, true));
        addSpace(content, 10);
        LinearLayout device = card();
        device.addView(text("设备", 18, INK, true));
        device.addView(settingRow("设备", "Airspy R2"));
        device.addView(settingRow("USB", "未连接"));
        device.addView(settingRow("Bias-T", "关闭"));
        TextView gainLabel = text("增益  " + currentGain + " dB", 15, INK, false);
        device.addView(gainLabel);
        settingsGain = new SeekBar(this);
        settingsGain.setMax(21);
        settingsGain.setProgress(currentGain);
        settingsGain.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                currentGain = progress;
                if (telemetryGain != null) telemetryGain.setText("增益\n" + currentGain + " dB");
                gainLabel.setText("增益  " + currentGain + " dB");
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) { prefs.edit().putInt("gain", currentGain).apply(); }
        });
        device.addView(settingsGain, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));
        TextView rescan = pill("重新扫描 USB", SURFACE_RAISED, INK, 13);
        rescan.setOnClickListener(v -> scanForAirspy());
        device.addView(rescan, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
        content.addView(device);

        LinearLayout app = card();
        LinearLayout.LayoutParams appParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        appParams.topMargin = dp(12);
        content.addView(app, appParams);
        app.addView(text("应用", 18, INK, true));
        app.addView(settingRow("版本", currentVersionName()));
        app.addView(settingRow("解码引擎", "SatDump 1.2.2"));
        View update = settingRow("在线升级", "检查");
        update.setOnClickListener(v -> OtaUpdater.check(this, true, (message, info) -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show()));
        app.addView(update);
        View about = settingRow("关于", "ARCH-SDR卫星");
        about.setOnClickListener(v -> showAbout());
        app.addView(about);
        diagnosticsText = text("", 12, MUTED, false);
        diagnosticsText.setPadding(dp(4), dp(10), dp(4), 0);
        app.addView(diagnosticsText);
        updateDiagnostics();
        return page;
    }

    private View settingRow(String title, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), 0, dp(4), 0);
        row.setMinimumHeight(dp(48));
        row.setClickable(true);
        row.setFocusable(true);
        row.addView(text(title, 15, INK, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView right = text(value, 13, MUTED, false);
        right.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        row.addView(right);
        return row;
    }

    private void applySafeArea() {
        View root = getWindow().getDecorView();
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int top;
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            if (top <= 0) top = getStatusBarHeight();
            if (bottom <= 0) bottom = getNavigationBarHeight();
            if (headerBar != null) headerBar.setPadding(dp(20), top + dp(12), dp(20), dp(10));
            if (navBar != null) navBar.setPadding(dp(16), dp(8), dp(16), bottom + dp(8));
            return insets;
        });
        root.requestApplyInsets();
    }

    private int getStatusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }

    private int getNavigationBarHeight() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }

    private void setPage(int page) {
        currentPage = page;
        receivePage.setVisibility(page == 0 ? View.VISIBLE : View.GONE);
        trackPage.setVisibility(page == 1 ? View.VISIBLE : View.GONE);
        settingsPage.setVisibility(page == 2 ? View.VISIBLE : View.GONE);
        catalogPage.setVisibility(View.GONE);
        if (navBar != null) navBar.setVisibility(View.VISIBLE);
        pageTitle.setText(page == 0 ? "ARCH-SDR卫星" : page == 1 ? "寻星" : "设置");
        navReceive.setTextColor(page == 0 ? INK : MUTED);
        navTrack.setTextColor(page == 1 ? INK : MUTED);
        navSettings.setTextColor(page == 2 ? INK : MUTED);
        navReceive.setBackground(rounded(page == 0 ? SURFACE_RAISED : Color.TRANSPARENT, 14));
        navTrack.setBackground(rounded(page == 1 ? SURFACE_RAISED : Color.TRANSPARENT, 14));
        navSettings.setBackground(rounded(page == 2 ? SURFACE_RAISED : Color.TRANSPARENT, 14));
        navReceive.setOnClickListener(v -> setPage(0));
        navTrack.setOnClickListener(v -> setPage(1));
        navSettings.setOnClickListener(v -> setPage(2));
        if (page == 1) refreshTrack();
    }

    private void showCatalog() {
        receivePage.setVisibility(View.GONE);
        trackPage.setVisibility(View.GONE);
        settingsPage.setVisibility(View.GONE);
        catalogPage.setVisibility(View.VISIBLE);
        if (navBar != null) navBar.setVisibility(View.GONE);
        pageTitle.setText("选择卫星");
        renderCatalog();
    }

    private void prepareEnvironment() {
        statusDetail.setText("正在加载卫星目录");
        ui.postDelayed(() -> { if (!assetsReady && catalogStatus != null) { catalogStatus.setText("接收引擎加载超时，卫星目录可用"); catalogStatus.setTextColor(ORANGE); } }, 20000);
        worker.execute(() -> {
            String setupError = null;
            try {
                satRoot = new File(getFilesDir(), "satdump-" + currentVersionCode());
                outputDir = new File(getFilesDir(), "satdump_output");
                if (!outputDir.exists() && !outputDir.mkdirs()) throw new IllegalStateException("无法创建输出目录");
                loadStaticPipelineCatalog();
                ui.post(this::renderCatalog);
                File marker = new File(satRoot, ".ui-v4");
                if (!marker.isFile() || !validSatdumpConfig(satRoot)) {
                    AssetCopier.copyTree(this, "satdump", satRoot);
                    marker.createNewFile();
                }
                File pluginDir = new File(satRoot, "plugins");
                if (!pluginDir.exists() && !pluginDir.mkdirs()) throw new IllegalStateException("无法创建插件目录");
                copyAllPlugins(pluginDir);
                File tleFile = new File(satRoot, "satdump_tles.txt");
                if (!tleFile.isFile() || tleFile.length() < 100) AssetCopier.copyFile(this, "tle/active.tle", tleFile);
                try { SatBridge.nativeLoadTleFile(tleFile.getAbsolutePath()); } catch (Throwable ignored) {}
                loadTleCatalog();
                ui.post(this::renderTleList);
            } catch (Throwable error) {
                setupError = error.getMessage() == null ? "资源准备失败" : error.getMessage();
            }
            final String localSetupError = setupError;
            ui.post(() -> {
                updateDevicePill();
            updateDiagnostics();
                renderCatalog();
                if (localSetupError == null) statusDetail.setText("正在初始化接收引擎");
                else statusDetail.setText("卫星目录与寻星可用，接收引擎未就绪");
            });
            if (localSetupError == null) startEngine();
        });
    }

    private void startEngine() {
        engineWorker.execute(() -> {
            String engineError = null;
            try {
                SatBridge.nativeConfigure(this, satRoot.getAbsolutePath(), getApplicationInfo().nativeLibraryDir, outputDir.getAbsolutePath());
                nativeConfigured = true;
                String init = SatBridge.nativeInitialize();
                if (!new JSONObject(init).optBoolean("ok", false)) throw new IllegalStateException("SatDump 解码引擎初始化失败");
                assetsReady = true;
                loadPipelineCatalog();
                loadTleCatalog();
            } catch (Throwable error) {
                engineError = error.getMessage() == null ? "接收引擎初始化失败" : error.getMessage();
            }
            final String finalError = engineError;
            ui.post(() -> {
                updateDevicePill();
            updateDiagnostics();
                renderCatalog();
                renderTleList();
                if (finalError == null) statusDetail.setText("等待接收");
                else {
                    statusText.setText("接收未就绪");
                    statusText.setTextColor(ORANGE);
                    statusDetail.setText("卫星目录与寻星可用");
                    if (catalogStatus != null) {
                        catalogStatus.setText("卫星目录已加载 · 接收引擎未就绪");
                        catalogStatus.setTextColor(ORANGE);
                    }
                }
            });
        });
    }
    private void copyAllPlugins(File pluginDir) throws Exception {
        File sourceDir = new File(getApplicationInfo().nativeLibraryDir);
        File[] files = sourceDir.listFiles();
        if (files == null) throw new IllegalStateException("无法读取原生库目录");
        File[] existing = pluginDir.listFiles();
        if (existing != null) for (File file : existing) {
            if (file.isFile() && file.getName().endsWith(".so") && !ENABLED_PLUGINS.contains(file.getName())) file.delete();
        }
        int count = 0;
        for (File source : files) {
            String name = source.getName();
            if (!source.isFile() || !name.endsWith("_support.so") || !ENABLED_PLUGINS.contains(name)) continue;
            File target = new File(pluginDir, name);
            if (!target.exists() || target.length() != source.length()) {
                try (InputStream input = new java.io.FileInputStream(source); OutputStream output = new FileOutputStream(target)) {
                    byte[] buffer = new byte[32768];
                    int read;
                    while ((read = input.read(buffer)) >= 0) if (read > 0) output.write(buffer, 0, read);
                }
            }
            count++;
        }
        if (count == 0) throw new IllegalStateException("没有找到解码插件");
    }

    private boolean validSatdumpConfig(File root) {
        File config = new File(root, "satdump_cfg.json");
        if (!config.isFile() || config.length() < 1000) return false;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(config), "UTF-8"))) {
            StringBuilder head = new StringBuilder();
            char[] buffer = new char[8192];
            int read;
            while ((read = reader.read(buffer)) > 0) head.append(buffer, 0, read);
            return head.indexOf("\"satdump_general\"") >= 0 && head.indexOf("\"product_format\"") >= 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void loadStaticPipelineCatalog() throws Exception {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(getAssets().open("satdump/pipeline_catalog.json"), "UTF-8"))) {
            String line; while ((line = reader.readLine()) != null) builder.append(line);
        }
        JSONArray array = new JSONArray(builder.toString());
        List<PipelineInfo> loaded = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject object = array.getJSONObject(i);
            String id = object.optString("id", "");
            if (id.isEmpty()) continue;
            loaded.add(new PipelineInfo(id, object.optString("name", id), object.optLong("samplerate", 0), object.optLong("frequency", 0), object.optString("frequency_label", "")));
        }
        if (!loaded.isEmpty()) pipelines.clear();
        if (!loaded.isEmpty()) pipelines.addAll(loaded);
        if (!pipelines.isEmpty()) {
            PipelineInfo selected = null;
            String saved = prefs.getString("pipeline", selectedPipeline);
            for (PipelineInfo info : pipelines) if (info.id.equals(saved)) { selected = info; break; }
            if (selected == null) selected = pipelines.get(0);
            applyPipeline(selected);
        }
    }

    private void loadPipelineCatalog() throws Exception {
        JSONArray array = new JSONArray(SatBridge.nativePipelines());
        if (array.length() == 0) { if (pipelines.isEmpty()) throw new IllegalStateException("没有可用管线"); return; }
        pipelines.clear();
        for (int i = 0; i < array.length(); i++) {
            JSONObject object = array.getJSONObject(i);
            String id = object.optString("id", "");
            String name = object.optString("name", id);
            long rate = object.optLong("samplerate", 0);
            long hz = 0;
            String label = "";
            JSONArray frequencies = object.optJSONArray("frequencies");
            if (frequencies != null && frequencies.length() > 0) {
                JSONObject first = frequencies.getJSONObject(0);
                hz = first.optLong("hz", 0);
                label = first.optString("label", "");
            }
            if (!id.isEmpty() && object.optBoolean("live", true)) pipelines.add(new PipelineInfo(id, name, rate, hz, label));
        }
        PipelineInfo selected = null;
        String saved = prefs.getString("pipeline", selectedPipeline);
        for (PipelineInfo info : pipelines) if (info.id.equals(saved)) { selected = info; break; }
        if (selected == null && !pipelines.isEmpty()) selected = pipelines.get(0);
        if (selected != null) applyPipeline(selected);
        if (pipelines.isEmpty()) throw new IllegalStateException("没有可用管线");
    }

    private void loadTleCatalog() throws Exception {
        tles.clear();
        File local = new File(satRoot, "satdump_tles.txt");
        parseLocalTle(local);
        try {
            JSONArray array = new JSONArray(SatBridge.nativeTleList());
            if (array.length() > 0) {
                tles.clear();
                for (int i = 0; i < array.length(); i++) {
                    JSONObject object = array.getJSONObject(i);
                    tles.add(new TleInfo(object.optInt("norad", -1), object.optString("name", "")));
                }
            }
        } catch (Exception ignored) {}
        ui.post(this::renderTleList);
    }

    private void parseLocalTle(File file) {
        if (file == null || !file.isFile()) return;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"))) {
            String line;
            String name = null;
            int state = 0;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                if (state == 0) {
                    if (line.length() > 4) { name = line; state = 1; }
                } else if (state == 1) {
                    if (line.startsWith("1 ") && line.length() >= 60) state = 2;
                    else state = 0;
                } else {
                    if (line.startsWith("2 ") && line.length() >= 60) {
                        try {
                            int norad = Integer.parseInt(line.substring(2, 7).trim());
                            if (name != null) tles.add(new TleInfo(norad, name));
                        } catch (Exception ignored) {}
                    }
                    state = 0;
                }
            }
        } catch (Exception ignored) {}
    }

    private void refreshTleInternal(boolean showToast) {
        File target = new File(satRoot, "satdump_tles.txt");
        boolean online = false;
        try {
            File temp = new File(satRoot, "satdump_tles.download");
            downloadTle("https://celestrak.org/NORAD/elements/gp.php?GROUP=active&FORMAT=tle", temp);
            if (!validTle(temp)) throw new IllegalStateException("TLE 格式错误");
            JSONObject preload = new JSONObject(SatBridge.nativeLoadTleFile(temp.getAbsolutePath()));
            if (!preload.optBoolean("ok", false)) throw new IllegalStateException("TLE 解析失败");
            if (target.exists() && !target.delete()) throw new IllegalStateException("无法替换 TLE");
            if (!temp.renameTo(target)) throw new IllegalStateException("无法保存 TLE");
            online = true;
        } catch (Exception ignored) {
            try { if (!target.isFile()) AssetCopier.copyFile(this, "tle/active.tle", target); } catch (Exception ignored2) {}
        }
        try {
            JSONObject result = new JSONObject(SatBridge.nativeLoadTleFile(target.getAbsolutePath()));
            if (result.optBoolean("ok", false)) {
                loadTleCatalog();
                final boolean fromOnline = online;
                if (showToast) ui.post(() -> Toast.makeText(this, fromOnline ? "TLE 已更新" : "已使用内置 TLE", Toast.LENGTH_SHORT).show());
            } else if (showToast) {
                ui.post(() -> Toast.makeText(this, "TLE 读取失败", Toast.LENGTH_SHORT).show());
            }
        } catch (Exception error) {
            if (showToast) ui.post(() -> Toast.makeText(this, "TLE 读取失败", Toast.LENGTH_SHORT).show());
        }
    }

    private void downloadTle(String urlText, File output) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(urlText).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(20000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "ARCH-SDR-Satellite/0.2.1");
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            try (InputStream input = connection.getInputStream(); FileOutputStream outputStream = new FileOutputStream(output)) {
                byte[] buffer = new byte[32768]; int read;
                while ((read = input.read(buffer)) >= 0) if (read > 0) outputStream.write(buffer, 0, read);
            }
        } finally { connection.disconnect(); }
    }

    private boolean validTle(File file) throws Exception {
        int state = 0;
        int count = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                if (state == 0) {
                    if (line.length() > 4) state = 1;
                } else if (state == 1) {
                    if (line.startsWith("1 ") && line.length() >= 60) state = 2;
                    else state = 0;
                } else {
                    if (line.startsWith("2 ") && line.length() >= 60) count++;
                    state = 0;
                }
            }
        }
        return count >= 10;
    }

    private void refreshTle() {
        tleStatus.setText("正在更新");
        trackerWorker.execute(() -> refreshTleInternal(true));
    }

    private void applyPipeline(PipelineInfo info) {
        selectedPipeline = info.id;
        selectedPipelineName = friendlyPipeline(info);
        selectedSampleRate = info.samplerate > 0 ? info.samplerate : 1000000;
        selectedFrequency = info.frequency > 0 ? info.frequency : 0;
        prefs.edit().putString("pipeline", selectedPipeline).apply();
        if (pipelineName != null) pipelineName.setText(selectedPipelineName);
        if (pipelineMeta != null) pipelineMeta.setText(info.label.isEmpty() ? formatSampleRate(selectedSampleRate) : info.label + "  ·  " + formatSampleRate(selectedSampleRate));
        if (frequencyDisplay != null) frequencyDisplay.setText(selectedFrequency > 0 ? formatFrequency(selectedFrequency) : "手动频率");
        if (telemetryRate != null) telemetryRate.setText("采样\n" + formatSampleRate(selectedSampleRate));
        if (telemetryPipeline != null) telemetryPipeline.setText("管线\n" + pipelines.size());
        updateDiagnostics();
        boolean gk = info.id.startsWith("gk2a");
        boolean high = info.id.contains("hrit");
        if (speedLow != null) {
            speedLow.setTextColor(gk && !high ? INK : MUTED);
            speedLow.setBackground(rounded(gk && !high ? SURFACE_SOFT : SURFACE_RAISED, 99));
        }
        if (speedHigh != null) {
            speedHigh.setTextColor(gk && high ? INK : MUTED);
            speedHigh.setBackground(rounded(gk && high ? SURFACE_SOFT : SURFACE_RAISED, 99));
        }
    }

    private void selectSpeed(boolean high) {
        if (running) { Toast.makeText(this, "请先停止接收", Toast.LENGTH_SHORT).show(); return; }
        String id = high ? "gk2a_hrit" : "gk2a_lrit";
        for (PipelineInfo info : pipelines) {
            if (info.id.equals(id)) { applyPipeline(info); return; }
        }
        Toast.makeText(this, "当前没有该速度模式", Toast.LENGTH_SHORT).show();
    }

    private String friendlyPipeline(PipelineInfo info) {
        String id = info.id.toLowerCase(Locale.US);
        if (id.startsWith("gk2a")) return "GEO-KOMPSAT-2A " + (id.contains("hrit") ? "HRIT" : "LRIT");
        if (id.startsWith("noaa")) return "NOAA 气象卫星";
        if (id.startsWith("meteor")) return "Meteor-M 气象卫星";
        if (id.startsWith("fengyun")) return "风云气象卫星";
        if (id.startsWith("goes")) return "GOES 气象卫星";
        if (id.startsWith("himawari")) return "向日葵气象卫星";
        if (id.startsWith("elektro")) return "Elektro-L 气象卫星";
        if (id.startsWith("metop")) return "Metop 气象卫星";
        if (id.startsWith("jpss")) return "JPSS 气象卫星";
        if (id.startsWith("inmarsat")) return "Inmarsat 卫星";
        if (id.startsWith("orbcomm")) return "Orbcomm 卫星";
        return info.name;
    }

    private void renderCatalog() {
        if (catalogList == null) return;
        catalogList.removeAllViews();
        String query = catalogSearch == null ? "" : catalogSearch.getText().toString().trim().toLowerCase(Locale.US);
        int shown = 0;
        for (PipelineInfo info : pipelines) {
            String display = friendlyPipeline(info);
            if (!query.isEmpty() && !display.toLowerCase(Locale.US).contains(query) && !info.id.toLowerCase(Locale.US).contains(query)) continue;
            TextView row = listRow(display, info.frequency > 0 ? formatFrequency(info.frequency) : "手动频率");
            row.setOnClickListener(v -> {
                if (running) { Toast.makeText(this, "请先停止接收", Toast.LENGTH_SHORT).show(); return; }
                applyPipeline(info);
                setPage(0);
            });
            catalogList.addView(row);
            shown++;
            if (shown >= 80) break;
        }
        catalogStatus.setText(pipelines.isEmpty() ? "加载中" : (query.isEmpty() ? "SatDump 管线 " + pipelines.size() + " 个" : "匹配 " + shown + " / " + pipelines.size()));
    }

    private void renderTleList() {
        if (tleList == null) return;
        tleList.removeAllViews();
        String query = tleSearch == null ? "" : tleSearch.getText().toString().trim().toLowerCase(Locale.US);
        int shown = 0;
        for (TleInfo info : tles) {
            if (!query.isEmpty() && !info.name.toLowerCase(Locale.US).contains(query) && !String.valueOf(info.norad).contains(query)) continue;
            TextView row = listRow(info.name, "NORAD " + info.norad);
            row.setOnClickListener(v -> { trackedNorad = info.norad; trackerMain.setText(info.name); refreshTrack(); });
            tleList.addView(row);
            shown++;
            if (shown >= 100) break;
        }
        tleStatus.setText(tles.isEmpty() ? "TLE 未更新" : shown + " 颗卫星");
        if (telemetryTle != null) telemetryTle.setText("TLE\n" + tles.size());
        updateDiagnostics();
    }

    private TextView listRow(String title, String subtitle) {
        TextView row = text(title + "\n" + subtitle, 16, INK, false);
        row.setLineSpacing(dp(2), 1.0f);
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        row.setBackground(panel());
        row.setClickable(true);
        row.setFocusable(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(7);
        row.setLayoutParams(params);
        return row;
    }

    private void refreshTrack() {
        if (trackBusy || trackedNorad <= 0) return;
        if (currentLocation == null) { ensureLocationPermission(); return; }
        double lat = currentLocation.getLatitude();
        double lon = currentLocation.getLongitude();
        double alt = currentLocation.hasAltitude() ? currentLocation.getAltitude() : 0;
        trackBusy = true;
        trackerWorker.execute(() -> {
            try {
                JSONObject result = new JSONObject(SatBridge.nativeTrack(trackedNorad, lat, lon, alt));
                ui.post(() -> {
                    trackBusy = false;
                    if (!result.optBoolean("ok", false)) { trackerMeta.setText("轨道不可用"); return; }
                    trackerMain.setText(result.optString("name", ""));
                    lastSatelliteAzimuth = (float) result.optDouble("azimuth", 0);
                    hasSatelliteAngle = true;
                    if (compassView != null) compassView.setAngles(phoneHeading, magneticDeclination, lastSatelliteAzimuth, true);
                    trackerMeta.setText(String.format(Locale.US, "方位 %.1f°    仰角 %.1f°    距离 %.0f km", result.optDouble("azimuth"), result.optDouble("elevation"), result.optDouble("range")));
                    if (result.optBoolean("geostationary", false)) trackerPass.setText("静止轨道");
                    else trackerPass.setText("AOS " + formatTime(result.optLong("next_aos", 0)) + "    LOS " + formatTime(result.optLong("next_los", 0)));
                });
            } catch (Exception error) {
                ui.post(() -> { trackBusy = false; trackerMeta.setText("轨道不可用"); });
            }
        });
    }

    private void showFrequencyEditor() {
        EditText edit = input("频率 MHz", selectedFrequency > 0 ? String.format(Locale.US, "%.3f", selectedFrequency / 1000000.0) : "");
        edit.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        new AlertDialog.Builder(this).setTitle("接收频率").setView(edit).setNegativeButton("取消", null).setPositiveButton("确定", (dialog, which) -> {
            try {
                selectedFrequency = Math.round(Double.parseDouble(edit.getText().toString()) * 1000000.0);
                frequencyDisplay.setText(formatFrequency(selectedFrequency));
            } catch (Exception ignored) {}
        }).show();
    }

    private void startReceiver() {
        if (!assetsReady || !nativeConfigured) { Toast.makeText(this, "正在加载资源", Toast.LENGTH_SHORT).show(); return; }
        if (SDR_FD < 0) { Toast.makeText(this, "未检测到 Airspy R2", Toast.LENGTH_SHORT).show(); scanForAirspy(); return; }
        if (selectedFrequency <= 0) { showFrequencyEditor(); return; }
        boolean accepted = SatBridge.nativeStart(selectedPipeline, selectedFrequency, selectedSampleRate, currentGain);
        if (!accepted) return;
        starting = true;
        primaryButton.setText("启动中");
        primaryButton.setBackground(rounded(ORANGE, 99));
        primaryButton.setEnabled(false);
        statusText.setText("启动中");
        statusText.setTextColor(ORANGE);
        statusDetail.setText("正在打开 Airspy 和解码管线");
    }

    private void stopReceiver() {
        worker.execute(() -> {
            SatBridge.nativeStop();
            ui.post(() -> {
                running = false;
                starting = false;
                primaryButton.setEnabled(true);
                primaryButton.setText("开始接收");
                primaryButton.setBackground(rounded(BLUE, 99));
                statusText.setText("待机");
                statusText.setTextColor(ORANGE);
            });
        });
    }

    private final Runnable pollStatus = new Runnable() {
        @Override public void run() {
            if (statusBusy) { ui.postDelayed(this, 900); return; }
            statusBusy = true;
            statusWorker.execute(() -> {
                JSONObject status = null;
                File latest = null;
                Bitmap bitmap = null;
                try {
                    if (nativeConfigured) status = new JSONObject(SatBridge.nativeStatus());
                    if (outputDir != null) latest = findLatest(outputDir, null);
                    if (latest != null && !latest.getAbsolutePath().equals(lastImagePath)) {
                        BitmapFactory.Options options = new BitmapFactory.Options();
                        options.inSampleSize = 2;
                        bitmap = BitmapFactory.decodeFile(latest.getAbsolutePath(), options);
                    }
                } catch (Exception ignored) {}
                final JSONObject finalStatus = status;
                final File finalLatest = latest;
                final Bitmap finalBitmap = bitmap;
                ui.post(() -> {
                    if (finalStatus != null) applyStatus(finalStatus);
                    if (finalLatest != null && finalBitmap != null) {
                        lastImagePath = finalLatest.getAbsolutePath();
                        imageView.setImageBitmap(finalBitmap);
                        imageCaption.setText(finalLatest.getName());
                    }
                    if (currentPage == 1) refreshTrack();
                    statusBusy = false;
                    ui.postDelayed(this, 900);
                });
            });
        }
    };

    private void applyStatus(JSONObject status) {
        String state = status.optString("state", "idle");
        String message = status.optString("message", "等待开始");
        boolean isRunning = status.optBoolean("running", false);
        if (isRunning) {
            starting = false;
            running = true;
            primaryButton.setEnabled(true);
            primaryButton.setText("停止接收");
            primaryButton.setBackground(rounded(RED, 99));
            statusText.setText("接收中");
            statusText.setTextColor(GREEN);
        } else if ("error".equals(state)) {
            starting = false;
            running = false;
            primaryButton.setEnabled(true);
            primaryButton.setText("开始接收");
            primaryButton.setBackground(rounded(BLUE, 99));
            statusText.setText("接收失败");
            statusText.setTextColor(RED);
        } else if (starting) {
            primaryButton.setEnabled(false);
            primaryButton.setText("启动中");
            primaryButton.setBackground(rounded(ORANGE, 99));
            statusText.setText("启动中");
            statusText.setTextColor(ORANGE);
        } else if (!running) {
            primaryButton.setEnabled(true);
            primaryButton.setText("开始接收");
            primaryButton.setBackground(rounded(BLUE, 99));
            statusText.setText("待机");
            statusText.setTextColor(ORANGE);
        }
        statusDetail.setText(message + statsText(status.optJSONObject("stats")));
    }
    private String statsText(JSONObject stats) {
        if (stats == null) return "";
        java.util.Iterator<String> keys = stats.keys();
        while (keys.hasNext()) {
            JSONObject item = stats.optJSONObject(keys.next());
            if (item == null) continue;
            if (item.has("snr")) return "  ·  SNR " + String.format(Locale.US, "%.1f dB", item.optDouble("snr"));
            if (item.has("deframer_lock")) return "  ·  同步" + (item.optBoolean("deframer_lock") ? "已锁定" : "等待");
        }
        return "";
    }

    private File findLatest(File directory, File current) {
        File[] files = directory.listFiles();
        if (files == null) return current;
        for (File file : files) {
            if (file.isDirectory()) current = findLatest(file, current);
            else {
                String name = file.getName().toLowerCase(Locale.US);
                if (name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".webp")) {
                    if (current == null || file.lastModified() > current.lastModified()) current = file;
                }
            }
        }
        return current;
    }

    private String formatFrequency(long hz) { return String.format(Locale.US, "%.3f MHz", hz / 1000000.0); }
    private String formatSampleRate(long rate) { return rate >= 1000000 ? String.format(Locale.US, "%.1f MS/s", rate / 1000000.0) : String.format(Locale.US, "%.0f kS/s", rate / 1000.0); }
    private String formatTime(long seconds) { if (seconds <= 0) return "--"; return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date(seconds * 1000)); }

    private void updateDiagnostics() {
        if (diagnosticsText == null) return;
        diagnosticsText.setText("接收引擎  " + (assetsReady ? "就绪" : "未就绪") + "\n卫星管线  " + pipelines.size() + "\nTLE  " + tles.size() + "\nUSB  " + (SDR_FD >= 0 ? "已连接" : "未连接"));
    }

    private void updateDevicePill() {
        if (devicePill == null) return;
        if (SDR_FD >= 0) { devicePill.setText("已连接"); devicePill.setTextColor(GREEN); }
        else { devicePill.setText("未连接"); devicePill.setTextColor(MUTED); }
    }

    private void registerUsbReceiver() {
        usbReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                if (ACTION_USB_PERMISSION.equals(action)) {
                    UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                    boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                    if (granted && device != null) openAirspy(device); else updateDevicePill();
                } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) scanForAirspy();
                else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) { closeAirspy(); scanForAirspy(); }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_USB_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(usbReceiver, filter);
        receiverRegistered = true;
    }

    private void scanForAirspy() {
        if (usbManager == null) return;
        for (UsbDevice device : usbManager.getDeviceList().values()) {
            if (device.getVendorId() == AIRSPY_VID && device.getProductId() == AIRSPY_PID) {
                SDR_VID = device.getVendorId();
                SDR_PID = device.getProductId();
                SDR_PATH = device.getDeviceName();
                if (usbManager.hasPermission(device)) openAirspy(device); else requestPermission(device);
                return;
            }
        }
        SDR_FD = -1;
        updateDevicePill();
    }

    private void requestPermission(UsbDevice device) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent intent = PendingIntent.getBroadcast(this, 0, new Intent(ACTION_USB_PERMISSION).setPackage(getPackageName()), flags);
        usbManager.requestPermission(device, intent);
        updateDevicePill();
    }

    private void openAirspy(UsbDevice device) {
        try {
            closeAirspy();
            usbConnection = usbManager.openDevice(device);
            if (usbConnection == null) throw new IllegalStateException("无法打开 USB");
            SDR_FD = usbConnection.getFileDescriptor();
            SDR_VID = device.getVendorId();
            SDR_PID = device.getProductId();
            SDR_PATH = device.getDeviceName();
            updateDevicePill();
            updateDiagnostics();
        } catch (Exception error) {
            SDR_FD = -1;
            updateDevicePill();
            updateDiagnostics();
        }
    }

    private void closeAirspy() {
        SDR_FD = -1;
        if (usbConnection != null) { try { usbConnection.close(); } catch (Exception ignored) {} usbConnection = null; }
    }

    private void showUpdatePrompt(JSONObject update) {
        String version = update.optString("versionName", "");
        new AlertDialog.Builder(this).setTitle("发现新版本 " + version).setNegativeButton("稍后", null).setPositiveButton("下载安装", (d, w) -> OtaUpdater.download(this, update)).show();
    }

    private void showAbout() {
        new AlertDialog.Builder(this).setTitle("ARCH-SDR卫星").setMessage("版本 " + currentVersionName() + "\nSatDump 1.2.2").setPositiveButton("关闭", null).show();
    }

    private int currentVersionCode() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; }
        catch (Exception ignored) { return 7; }
    }

    private String currentVersionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception ignored) { return "0.2.4"; }
    }

    @Override public void onBackPressed() {
        if (catalogPage.getVisibility() == View.VISIBLE) { setPage(0); return; }
        if (currentPage != 0) { setPage(0); return; }
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        ui.removeCallbacks(pollStatus);
        try { SatBridge.nativeStop(); } catch (Throwable ignored) {}
        if (receiverRegistered && usbReceiver != null) unregisterReceiver(usbReceiver);
        closeAirspy();
        worker.shutdownNow();
        trackerWorker.shutdownNow();
        engineWorker.shutdownNow();
        statusWorker.shutdownNow();
        super.onDestroy();
    }

    private static final class PipelineInfo {
        final String id; final String name; final long samplerate; final long frequency; final String label;
        PipelineInfo(String id, String name, long samplerate, long frequency, String label) { this.id = id; this.name = name; this.samplerate = samplerate; this.frequency = frequency; this.label = label; }
    }

    private static final class TleInfo {
        final int norad; final String name;
        TleInfo(int norad, String name) { this.norad = norad; this.name = name; }
    }

    private static final class AssetCopier {
        static void copyFile(Context context, String assetPath, File target) throws Exception {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IllegalStateException("无法创建 " + parent);
            try (InputStream input = context.getAssets().open(assetPath); OutputStream output = new FileOutputStream(target)) {
                byte[] buffer = new byte[32768]; int read;
                while ((read = input.read(buffer)) >= 0) if (read > 0) output.write(buffer, 0, read);
            }
        }

        static void copyTree(Context context, String assetPath, File target) throws Exception {
            String[] children = context.getAssets().list(assetPath);
            if (children == null || children.length == 0) {
                if (!target.exists() && !target.mkdirs()) throw new IllegalStateException("无法创建 " + target);
                try (InputStream input = context.getAssets().open(assetPath); OutputStream output = new FileOutputStream(target)) {
                    byte[] buffer = new byte[32768]; int read;
                    while ((read = input.read(buffer)) >= 0) if (read > 0) output.write(buffer, 0, read);
                }
                return;
            }
            if (!target.exists() && !target.mkdirs()) throw new IllegalStateException("无法创建 " + target);
            for (String child : children) copyTree(context, assetPath + "/" + child, new File(target, child));
        }
    }
}























































