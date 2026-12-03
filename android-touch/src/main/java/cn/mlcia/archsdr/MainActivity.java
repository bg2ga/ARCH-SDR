package cn.mlcia.archsdr;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.HttpAuthHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebViewDatabase;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {
    private static final String REMOTE_BASE = "http://mlcia.cn:8073";
    private static final String LOCAL_BASE = "http://192.168.7.16:8073";
    private static final String AUTH_PATH = "/__auth/check";

    private static final int BG = Color.rgb(7, 17, 31);
    private static final int SURFACE = Color.rgb(13, 27, 45);
    private static final int RAISED = Color.rgb(19, 36, 58);
    private static final int INK = Color.rgb(234, 245, 255);
    private static final int MUTED = Color.rgb(159, 181, 202);
    private static final int CYAN = Color.rgb(56, 189, 248);
    private static final int GREEN = Color.rgb(52, 211, 153);
    private static final int RED = Color.rgb(251, 113, 133);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SecureStore secureStore;

    private FrameLayout root;
    private ScrollView loginPanel;
    private LinearLayout webContainer;
    private FrameLayout loadingPanel;
    private FrameLayout errorPanel;
    private TextView loadingText;
    private TextView loginError;
    private TextView errorTitle;
    private TextView errorMessage;
    private EditText usernameInput;
    private EditText passwordInput;
    private Button loginButton;
    private Button retryButton;
    private Button errorLoginButton;
    private WebView webView;
    private Updater updater;

    private String authUser;
    private String authPassword;
    private String activeBaseUrl;
    private Runnable errorAction;
    private boolean loginBusy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setupEdgeToEdge();
        secureStore = new SecureStore(this);
        buildUi();
        applySystemBarInsets();
        updater = new Updater(this);
        updater.check(true);
        String[] saved = secureStore.load();
        if (saved != null) {
            authUser = saved[0];
            authPassword = saved[1];
            showLoading("正在验证已保存账号…");
            verifyCredentials(true);
        } else {
            showLogin(null);
        }
    }

    /** Android 15 强制 edge-to-edge，因此统一按系统栏 inset 给根布局留出空间。 */
    private void setupEdgeToEdge() {
        Window window = getWindow();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            if (Build.VERSION.SDK_INT >= 29) {
                window.setNavigationBarContrastEnforced(false);
            }
        } else {
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    private void applySystemBarInsets() {
        final int baseLeft = root.getPaddingLeft();
        final int baseTop = root.getPaddingTop();
        final int baseRight = root.getPaddingRight();
        final int baseBottom = root.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left;
            int top;
            int right;
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.displayCutout()
                                | WindowInsets.Type.ime());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(baseLeft + left, baseTop + top,
                    baseRight + right, baseBottom + bottom);
            return insets;
        });
        root.requestApplyInsets();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable shape(int color, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != Color.TRANSPARENT) d.setStroke(dp(strokeDp), strokeColor);
        return d;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }

    private LinearLayout.LayoutParams matchWrap(int topMargin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(topMargin);
        return p;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        setContentView(root);

        buildLoginPanel();
        buildWebPanel();
        buildLoadingPanel();
        buildErrorPanel();
    }

    private void buildLoginPanel() {
        loginPanel = new ScrollView(this);
        loginPanel.setFillViewport(true);
        loginPanel.setBackgroundColor(BG);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(28), dp(42), dp(28), dp(36));
        loginPanel.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(96), dp(96));
        content.addView(icon, iconLp);

        TextView title = text("ARCH-SDR", 30, INK, true);
        title.setGravity(Gravity.CENTER);
        content.addView(title, matchWrap(18));

        TextView subtitle = text("登录后使用树莓派 RSP1 在线 SDR", 14, MUTED, false);
        subtitle.setGravity(Gravity.CENTER);
        content.addView(subtitle, matchWrap(7));

        TextView userLabel = text("用户名", 12, MUTED, true);
        content.addView(userLabel, matchWrap(34));

        usernameInput = new EditText(this);
        usernameInput.setText("bg2ga");
        usernameInput.setSingleLine(true);
        usernameInput.setTextColor(INK);
        usernameInput.setHintTextColor(MUTED);
        usernameInput.setTextSize(16);
        usernameInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        usernameInput.setBackground(shape(RAISED, 9, Color.rgb(36, 70, 95), 1));
        usernameInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        content.addView(usernameInput, matchWrap(8));

        TextView passLabel = text("密码", 12, MUTED, true);
        content.addView(passLabel, matchWrap(18));

        passwordInput = new EditText(this);
        passwordInput.setSingleLine(true);
        passwordInput.setHint("请输入 APP 访问密码");
        passwordInput.setTextColor(INK);
        passwordInput.setHintTextColor(MUTED);
        passwordInput.setTextSize(16);
        passwordInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        passwordInput.setBackground(shape(RAISED, 9, Color.rgb(36, 70, 95), 1));
        passwordInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        content.addView(passwordInput, matchWrap(8));

        loginError = text("", 12, RED, false);
        loginError.setVisibility(View.GONE);
        content.addView(loginError, matchWrap(12));

        loginButton = new Button(this);
        loginButton.setText("登录并使用 SDR");
        loginButton.setTextSize(15);
        loginButton.setTextColor(BG);
        loginButton.setAllCaps(false);
        loginButton.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        loginButton.setBackground(shape(CYAN, 10, Color.TRANSPARENT, 0));
        loginButton.setOnClickListener(v -> submitLogin());
        content.addView(loginButton, matchWrap(16));

        TextView note = text("首次验证后，账号会加密保存在本机，以后自动登录。", 11, MUTED, false);
        note.setGravity(Gravity.CENTER);
        content.addView(note, matchWrap(15));

        root.addView(loginPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void buildWebPanel() {
        webContainer = new LinearLayout(this);
        webContainer.setOrientation(LinearLayout.VERTICAL);
        webContainer.setBackgroundColor(BG);
        webContainer.setVisibility(View.GONE);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(16), 0, dp(10), 0);
        topBar.setBackgroundColor(SURFACE);
        webContainer.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        TextView appName = text("ARCH-SDR", 17, INK, true);
        topBar.addView(appName, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button update = new Button(this);
        update.setText("检查更新");
        update.setTextSize(11);
        update.setTextColor(MUTED);
        update.setAllCaps(false);
        update.setBackgroundColor(Color.TRANSPARENT);
        update.setOnClickListener(v -> updater.check(false));
        topBar.addView(update, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Button logout = new Button(this);
        logout.setText("退出登录");
        logout.setTextSize(12);
        logout.setTextColor(CYAN);
        logout.setAllCaps(false);
        logout.setBackgroundColor(Color.TRANSPARENT);
        logout.setOnClickListener(v -> logout());
        topBar.addView(logout, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        webView = new WebView(this);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, false);

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int progress) {
                if (progress < 100 && loadingPanel.getVisibility() == View.VISIBLE) {
                    loadingText.setText("正在打开 OpenWebRX+… " + progress + "%");
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (loadingPanel.getVisibility() == View.VISIBLE) hideLoading();
            }

            @Override
            public void onReceivedHttpAuthRequest(WebView view, HttpAuthHandler handler,
                                                   String host, String realm) {
                if (authUser != null && authPassword != null) {
                    handler.proceed(authUser, authPassword);
                } else {
                    handler.cancel();
                    showLogin("登录状态已失效，请重新输入密码。");
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    showError("OpenWebRX+ 加载失败",
                            String.valueOf(error.getDescription()),
                            () -> loadWeb(activeBaseUrl));
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
                if (scheme.equals("http") || scheme.equals("https")) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) { }
                return true;
            }
        });

        webContainer.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(webContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void buildLoadingPanel() {
        loadingPanel = new FrameLayout(this);
        loadingPanel.setBackgroundColor(BG);
        loadingPanel.setClickable(true);
        loadingPanel.setVisibility(View.GONE);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(dp(28), dp(28), dp(28), dp(28));

        ProgressBar progress = new ProgressBar(this);
        content.addView(progress, new LinearLayout.LayoutParams(dp(44), dp(44)));

        loadingText = text("正在连接…", 14, MUTED, false);
        loadingText.setGravity(Gravity.CENTER);
        content.addView(loadingText, matchWrap(16));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        loadingPanel.addView(content, lp);
        root.addView(loadingPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void buildErrorPanel() {
        errorPanel = new FrameLayout(this);
        errorPanel.setBackgroundColor(BG);
        errorPanel.setClickable(true);
        errorPanel.setVisibility(View.GONE);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(30), dp(30), dp(30), dp(30));

        errorTitle = text("暂时无法连接", 22, INK, true);
        errorTitle.setGravity(Gravity.CENTER);
        content.addView(errorTitle, matchWrap(0));

        errorMessage = text("", 13, MUTED, false);
        errorMessage.setGravity(Gravity.CENTER);
        errorMessage.setLineSpacing(0, 1.35f);
        content.addView(errorMessage, matchWrap(12));

        retryButton = new Button(this);
        retryButton.setText("重新连接");
        retryButton.setTextSize(14);
        retryButton.setTextColor(BG);
        retryButton.setAllCaps(false);
        retryButton.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        retryButton.setBackground(shape(CYAN, 10, Color.TRANSPARENT, 0));
        retryButton.setOnClickListener(v -> {
            if (errorAction != null) errorAction.run();
        });
        content.addView(retryButton, matchWrap(20));

        errorLoginButton = new Button(this);
        errorLoginButton.setText("重新登录");
        errorLoginButton.setTextSize(14);
        errorLoginButton.setTextColor(CYAN);
        errorLoginButton.setAllCaps(false);
        errorLoginButton.setBackground(shape(Color.TRANSPARENT, 10, Color.rgb(36, 70, 95), 1));
        errorLoginButton.setOnClickListener(v -> logout());
        content.addView(errorLoginButton, matchWrap(10));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        errorPanel.addView(content, lp);
        root.addView(errorPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void submitLogin() {
        if (loginBusy) return;
        String user = usernameInput.getText().toString().trim();
        String pass = passwordInput.getText().toString();
        loginError.setVisibility(View.GONE);
        if (user.length() == 0 || pass.length() == 0) {
            loginError.setText("请输入用户名和密码。");
            loginError.setVisibility(View.VISIBLE);
            return;
        }
        authUser = user;
        authPassword = pass;
        hideKeyboard();
        showLoading("正在验证账号…");
        verifyCredentials(false);
    }

    private void verifyCredentials(boolean automatic) {
        final String user = authUser;
        final String pass = authPassword;
        final boolean auto = automatic;
        if (user == null || pass == null) {
            showLogin(null);
            return;
        }
        loginBusy = true;
        worker.execute(() -> {
            AuthResult result = checkCredentials(user, pass);
            mainHandler.post(() -> {
                loginBusy = false;
                if (result.ok) {
                    if (auto && !secureStore.hasCredentials()) secureStore.save(user, pass);
                    else if (!auto) secureStore.save(user, pass);
                    activeBaseUrl = result.baseUrl;
                    showWeb();
                    return;
                }
                if (result.invalid) {
                    secureStore.clear();
                    authPassword = null;
                    if (auto) showLogin("保存的登录信息已失效，请重新输入密码。");
                    else {
                        hideLoading();
                        loginPanel.setVisibility(View.VISIBLE);
                        loginError.setText("用户名或密码错误。");
                        loginError.setVisibility(View.VISIBLE);
                    }
                    return;
                }
                if (auto) {
                    showError("暂时无法连接",
                            "无法连接 mlcia.cn:8073 或局域网地址。\n请检查树莓派、OpenWebRX+ 和 8073 端口映射。",
                            () -> {
                                showLoading("正在重试连接…");
                                verifyCredentials(true);
                            });
                } else {
                    hideLoading();
                    loginPanel.setVisibility(View.VISIBLE);
                    loginError.setText("服务器暂时无法连接，请检查树莓派和端口映射。");
                    loginError.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private AuthResult checkCredentials(String user, String pass) {
        AuthResult remote = requestCheck(REMOTE_BASE, user, pass);
        if (remote.ok || remote.invalid) return remote;
        return requestCheck(LOCAL_BASE, user, pass);
    }

    private AuthResult requestCheck(String baseUrl, String user, String pass) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(baseUrl + AUTH_PATH);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(3500);
            connection.setReadTimeout(4500);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Authorization", basicHeader(user, pass));
            connection.setRequestProperty("Cache-Control", "no-store");
            int code = connection.getResponseCode();
            if (code == HttpURLConnection.HTTP_OK) return AuthResult.ok(baseUrl);
            if (code == HttpURLConnection.HTTP_UNAUTHORIZED) return AuthResult.invalid();
            return AuthResult.unreachable();
        } catch (Exception e) {
            return AuthResult.unreachable();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private String basicHeader(String user, String pass) {
        String token = user + ":" + pass;
        return "Basic " + Base64.encodeToString(token.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    private void showWeb() {
        if (loginPanel != null) loginPanel.setVisibility(View.GONE);
        errorPanel.setVisibility(View.GONE);
        webContainer.setVisibility(View.VISIBLE);
        loadWeb(activeBaseUrl);
    }

    private void loadWeb(String baseUrl) {
        if (baseUrl == null) baseUrl = activeBaseUrl;
        if (baseUrl == null || webView == null) return;
        showLoading("正在打开 OpenWebRX+…");
        webView.loadUrl(baseUrl);
    }

    private void logout() {
        secureStore.clear();
        authUser = null;
        authPassword = null;
        activeBaseUrl = null;
        if (webView != null) {
            webView.stopLoading();
            webView.loadUrl("about:blank");
            WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword();
            CookieManager.getInstance().removeAllCookies(value -> CookieManager.getInstance().flush());
        }
        if (webContainer != null) webContainer.setVisibility(View.GONE);
        hideLoading();
        errorPanel.setVisibility(View.GONE);
        showLogin(null);
    }

    private void showLogin(String message) {
        if (loginPanel == null) return;
        hideLoading();
        if (errorPanel != null) errorPanel.setVisibility(View.GONE);
        if (webContainer != null) webContainer.setVisibility(View.GONE);
        loginPanel.setVisibility(View.VISIBLE);
        if (authUser != null) usernameInput.setText(authUser);
        passwordInput.setText("");
        if (message != null) {
            loginError.setText(message);
            loginError.setVisibility(View.VISIBLE);
        } else {
            loginError.setVisibility(View.GONE);
        }
        passwordInput.requestFocus();
    }

    private void showLoading(String message) {
        loadingText.setText(message);
        loadingPanel.setVisibility(View.VISIBLE);
        loadingPanel.bringToFront();
    }

    private void hideLoading() {
        loadingPanel.setVisibility(View.GONE);
    }

    private void showError(String title, String message, Runnable retry) {
        hideLoading();
        errorAction = retry;
        errorTitle.setText(title);
        errorMessage.setText(message);
        errorPanel.setVisibility(View.VISIBLE);
        errorPanel.bringToFront();
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (updater != null) updater.check(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (updater != null) updater.resumePendingInstall();
    }

    @Override
    public void onBackPressed() {
        if (webContainer != null && webContainer.getVisibility() == View.VISIBLE
                && webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
        }
        super.onDestroy();
    }

    private static final class AuthResult {
        final boolean ok;
        final boolean invalid;
        final String baseUrl;

        AuthResult(boolean ok, boolean invalid, String baseUrl) {
            this.ok = ok;
            this.invalid = invalid;
            this.baseUrl = baseUrl;
        }

        static AuthResult ok(String baseUrl) { return new AuthResult(true, false, baseUrl); }
        static AuthResult invalid() { return new AuthResult(false, true, null); }
        static AuthResult unreachable() { return new AuthResult(false, false, null); }
    }

    private static final class SecureStore {
        private static final String PREFS = "arch_sdr_auth";
        private static final String KEY_ALIAS = "arch_sdr_credentials_v1";
        private static final String KEY_DATA = "credentials";
        private final SharedPreferences preferences;

        SecureStore(Context context) {
            preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        }

        boolean hasCredentials() {
            return preferences.contains(KEY_DATA);
        }

        void save(String user, String password) {
            try {
                SecretKey key = getOrCreateKey();
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, key);
                String plain = user + "\n" + password;
                byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
                String payload = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)
                        + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP);
                preferences.edit().putString(KEY_DATA, payload).apply();
            } catch (Exception ignored) {
                preferences.edit().remove(KEY_DATA).apply();
            }
        }

        String[] load() {
            try {
                String payload = preferences.getString(KEY_DATA, null);
                if (payload == null) return null;
                String[] parts = payload.split(":", 2);
                if (parts.length != 2) return null;
                byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
                byte[] data = Base64.decode(parts[1], Base64.NO_WRAP);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));
                String plain = new String(cipher.doFinal(data), StandardCharsets.UTF_8);
                int split = plain.indexOf('\n');
                if (split <= 0) return null;
                return new String[] { plain.substring(0, split), plain.substring(split + 1) };
            } catch (Exception ignored) {
                clear();
                return null;
            }
        }

        void clear() {
            preferences.edit().remove(KEY_DATA).apply();
        }

        private SecretKey getOrCreateKey() throws Exception {
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (store.containsAlias(KEY_ALIAS)) {
                return (SecretKey) store.getKey(KEY_ALIAS, null);
            }
            KeyGenerator generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build());
            return generator.generateKey();
        }
    }
}
