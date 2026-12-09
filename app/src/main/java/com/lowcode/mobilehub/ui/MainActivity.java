package com.lowcode.mobilehub.ui;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.text.TextUtils;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;

import com.lowcode.mobilehub.BuildConfig;
import com.lowcode.mobilehub.R;
import com.lowcode.mobilehub.util.Prefs;
import com.lowcode.mobilehub.util.UiUtil;
import com.lowcode.mobilehub.web.Bridge;
import com.lowcode.mobilehub.web.NetworkState;

/**
 * 主容器：承载业务页面，负责会话、扫码、上传下载、错误兜底与二级能力入口。
 */
public class MainActivity extends AppCompatActivity implements Bridge.TitleHost {

    public static final String EXTRA_CONNECTION_ID = "connection_id";

    private static final int REQ_SCAN = 3001;
    private static final int REQ_FILE_CHOOSER = 3002;
    private static final int REQ_PERMISSION_SCAN = 3003;
    private static final int REQ_PERMISSION_STORAGE = 3004;

    /** 当前连接的系统地址，由 EXTRA_CONNECTION_ID 或 Prefs 决定。 */
    private String baseUrl = "";

    private WebView webView;
    private Bridge bridge;
    private ProgressBar progress;
    private View loadingView;
    private View errorView;
    private TextView tvTitle;
    private TextView tvErrorDesc;
    private LinearLayout header;
    private View fabMenu;

    private ValueCallback<Uri[]> filePathCallback;
    private String pendingScanCallbackId;
    private long lastBackPressedAt;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiUtil.immersive(this, true);
        setContentView(R.layout.activity_main);

        header = findViewById(R.id.ll_header);
        tvTitle = findViewById(R.id.tv_title);
        progress = findViewById(R.id.progress);
        loadingView = findViewById(R.id.loading_view);
        errorView = findViewById(R.id.error_view);
        webView = findViewById(R.id.web_view);
        fabMenu = findViewById(R.id.btn_fab);
        fabMenu.setOnClickListener(this::showFabMenu);

        applyFullscreen();

        ImageButton btnBack = findViewById(R.id.btn_back);
        ImageButton btnMore = findViewById(R.id.btn_more);
        btnBack.setOnClickListener(v -> handleBack());
        btnMore.setOnClickListener(this::showMenu);

        findViewById(R.id.btn_retry).setOnClickListener(v -> reloadPage());
        findViewById(R.id.btn_check_settings).setOnClickListener(v -> openSettings());

        // 返回键统一走 OnBackPressedDispatcher：手势返回、三键返回、Android 13 预测性返回都能命中
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleBack();
            }
        });

        tvErrorDesc = findViewById(R.id.tv_error_desc);

        setupWebView();

        String cid = getIntent().getStringExtra(EXTRA_CONNECTION_ID);
        com.lowcode.mobilehub.model.Connection conn =
                com.lowcode.mobilehub.data.ConnectionStore.get(cid);
        String title;
        if (conn != null) {
            baseUrl = conn.url;
            Prefs.setServer(baseUrl);
            com.lowcode.mobilehub.data.ConnectionStore.setCurrentId(conn.id);
            title = conn.name;
        } else {
            baseUrl = Prefs.getServer();
            title = getString(R.string.app_name);
        }

        if (TextUtils.isEmpty(baseUrl)) {
            // 没有任何连接时退回首页，避免落在空白页
            startActivity(new Intent(this, HomeActivity.class));
            finish();
            return;
        }

        String path = Prefs.getLastPath();
        String startUrl = baseUrl;
        if (!TextUtils.isEmpty(path) && path.startsWith("/")) {
            startUrl = trimSlash(baseUrl) + path;
        }
        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl(startUrl);
        }
        tvTitle.setText(title);
    }

    // ---------------- WebView 配置 ----------------

    /**
     * 沉浸全屏：公共触摸屏上隐藏状态栏与导航栏，防止被误触点走。
     * 用户从屏幕边缘上滑可临时唤出系统栏（IMMERSIVE_STICKY 行为）。
     */
    private void applyFullscreen() {
        boolean fs = Prefs.isFullscreenEnabled();

        // 顶栏与悬浮钮：全屏时隐藏 App 自带顶栏，网页铺满，仅保留悬浮菜单钮
        header.setVisibility(fs ? View.GONE : View.VISIBLE);
        fabMenu.setVisibility(fs ? View.VISIBLE : View.GONE);
        header.setPadding(0, fs ? 0 : UiUtil.statusBarHeight(this), 0, 0);

        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                if (fs) {
                    c.hide(WindowInsets.Type.systemBars());
                    c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                } else {
                    c.show(WindowInsets.Type.systemBars());
                }
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            if (fs) {
                flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN;
            }
            w.getDecorView().setSystemUiVisibility(flags);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 旋转后状态栏高度与屏宽都变了，顶栏留白、可见性和网页字号要重算
        applyFullscreen();
        if (webView != null) {
            webView.getSettings().setTextZoom(UiUtil.webTextZoom(this));
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void setupWebView() {
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);

        // ---- 触摸屏 / 大屏适配 ----
        // 双指缩放 + 双击缩放；隐藏系统自带的 +- 悬浮控件（遮挡内网页面）
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setTextZoom(UiUtil.webTextZoom(this));
        s.setMinimumFontSize(0);
        s.setDefaultTextEncodingName("UTF-8");
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " MobileHub/" + BuildConfig.VERSION_NAME);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cm.setAcceptThirdPartyCookies(webView, true);
        }

        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true);
        }

        bridge = new Bridge(this, webView);
        webView.addJavascriptInterface(bridge, "MobileHub");

        webView.setWebViewClient(new WebViewClient() {

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUrl(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(Uri.parse(url));
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                pageError = false;
                errorView.setVisibility(View.GONE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                loadingView.setVisibility(View.GONE);
                if (!TextUtils.isEmpty(url) && url.startsWith(baseUrl)) {
                    Prefs.setLastPath(url.substring(baseUrl.length()));
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request.isForMainFrame()) {
                    showError(NetworkState.isOnline(MainActivity.this)
                            ? getString(R.string.main_error_desc)
                            : getString(R.string.main_error_network));
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                // 已经退出 / 正在销毁时立刻取消，避免 WebView 一直挂着等 handler
                if (isFinishing() || isDestroyed()) {
                    handler.cancel();
                    return;
                }
                // 内网自签证书很常见，给出显式风险确认，而不是静默放行。
                // handler 只能被调用一次：三个出口都做了标记，且允许返回键取消，避免对话框卡死。
                final boolean[] handled = {false};
                final Runnable doCancel = () -> {
                    if (!handled[0]) {
                        handled[0] = true;
                        handler.cancel();
                    }
                };
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("证书校验未通过")
                        .setMessage("该服务器的 HTTPS 证书无法验证（可能是自签名证书）。\n\n继续访问会降低连接安全性，仅在你信任该服务器时继续。")
                        .setPositiveButton("继续访问", (d, w) -> {
                            if (!handled[0]) {
                                handled[0] = true;
                                handler.proceed();
                            }
                        })
                        .setNegativeButton("取消", (d, w) -> doCancel.run())
                        .setOnCancelListener(d -> doCancel.run())
                        .setCancelable(true)
                        .show();
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {

            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (newProgress >= 100) {
                    progress.setVisibility(View.GONE);
                } else {
                    progress.setVisibility(View.VISIBLE);
                    progress.setProgress(newProgress);
                }
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                String custom = Prefs.getTitle();
                tvTitle.setText(TextUtils.isEmpty(custom) ? (TextUtils.isEmpty(title)
                        ? getString(R.string.app_name) : title) : custom);
            }

            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok, (d, w) -> result.confirm())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                try {
                    Intent intent = params.createIntent();
                    startActivityForResult(intent, REQ_FILE_CHOOSER);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    Toast.makeText(MainActivity.this, "无法打开文件选择器", Toast.LENGTH_SHORT).show();
                    return false;
                }
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin,
                                                           GeolocationPermissions.Callback callback) {
                callback.invoke(origin, true, false);
            }

            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> request.grant(request.getResources()));
            }
        });

        webView.setDownloadListener(downloadListener);
    }

    private String trimSlash(String url) {
        if (url == null) return "";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private boolean handleUrl(Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme();
        if (scheme == null) return false;
        if (scheme.equals("http") || scheme.equals("https") || scheme.equals("file")) {
            return false;
        }
        // 支付、地图、电话、邮件等交给系统
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "未找到可处理该链接的应用", Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private final DownloadListener downloadListener = (url, userAgent, contentDisposition, mimeType, contentLength) -> {
        try {
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            req.setMimeType(mimeType);
            req.addRequestHeader("User-Agent", userAgent);
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                    android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType));
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm != null) {
                dm.enqueue(req);
                Toast.makeText(this, "已开始下载", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "下载失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    };

    // ---------------- 交互 ----------------

    private boolean pageError;

    private void showError(String desc) {
        pageError = true;
        loadingView.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
        if (!TextUtils.isEmpty(desc)) {
            tvErrorDesc.setText(desc);
        }
    }

    private void reloadPage() {
        errorView.setVisibility(View.GONE);
        loadingView.setVisibility(View.VISIBLE);
        webView.loadUrl(baseUrl);
    }

    private void showMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 1, R.string.main_menu_refresh);
        menu.getMenu().add(0, 2, 2, R.string.main_menu_home);
        menu.getMenu().add(0, 3, 3, R.string.main_menu_share);
        menu.getMenu().add(0, 4, 4, R.string.main_menu_settings);
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    webView.reload();
                    return true;
                case 2:
                    webView.loadUrl(baseUrl);
                    return true;
                case 3:
                    String u = webView.getUrl();
                    if (!TextUtils.isEmpty(u)) {
                        android.content.ClipboardManager c = (android.content.ClipboardManager)
                                getSystemService(Context.CLIPBOARD_SERVICE);
                        if (c != null) {
                            c.setPrimaryClip(android.content.ClipData.newPlainText("url", u));
                            Toast.makeText(this, R.string.main_copied, Toast.LENGTH_SHORT).show();
                        }
                    }
                    return true;
                case 4:
                    openSettings();
                    return true;
                default:
                    return false;
            }
        });
        menu.show();
    }

    /** 全屏隐藏顶栏后，悬浮钮弹出的菜单：返回 / 刷新 / 首页 / 复制链接 / 设置。 */
    private void showFabMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 11, 1, R.string.main_menu_back);
        menu.getMenu().add(0, 12, 2, R.string.main_menu_refresh);
        menu.getMenu().add(0, 13, 3, R.string.main_menu_home);
        menu.getMenu().add(0, 14, 4, R.string.main_menu_share);
        menu.getMenu().add(0, 15, 5, R.string.main_menu_settings);
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 11:
                    fabBack();
                    return true;
                case 12:
                    webView.reload();
                    return true;
                case 13:
                    webView.loadUrl(baseUrl);
                    return true;
                case 14:
                    copyCurrentLink();
                    return true;
                case 15:
                    openSettings();
                    return true;
                default:
                    return false;
            }
        });
        menu.show();
    }

    /** 悬浮菜单里的返回：有网页历史退一页，没有就走双击退出逻辑。 */
    private void fabBack() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        handleBack();
    }

    private void copyCurrentLink() {
        String u = webView != null ? webView.getUrl() : null;
        if (TextUtils.isEmpty(u)) return;
        android.content.ClipboardManager c = (android.content.ClipboardManager)
                getSystemService(Context.CLIPBOARD_SERVICE);
        if (c != null) {
            c.setPrimaryClip(android.content.ClipData.newPlainText("url", u));
            Toast.makeText(this, R.string.main_copied, Toast.LENGTH_SHORT).show();
        }
    }

    /** 有网页历史就退一页；首页再按一次（2 秒内）才退出，避免误触关掉大屏。 */
    private void handleBack() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackPressedAt > 2000) {
            lastBackPressedAt = now;
            Toast.makeText(this, R.string.main_exit_hint, Toast.LENGTH_SHORT).show();
            return;
        }
        finish();
    }

    // ---------------- Bridge.TitleHost ----------------

    @Override
    public void onBridgeTitle(String title) {
        if (!TextUtils.isEmpty(title)) {
            tvTitle.setText(title);
        }
    }

    @Override
    public void onOpenSettings() {
        openSettings();
    }

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    @Override
    public void openScanner(String callbackId) {
        pendingScanCallbackId = callbackId;
        Intent i = new Intent(this, ScanActivity.class);
        startActivityForResult(i, REQ_SCAN);
    }

    @Override
    public void requestScanPermission(String callbackId) {
        pendingScanCallbackId = callbackId;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_PERMISSION_SCAN);
        }
    }

    // ---------------- 结果回调 ----------------

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQ_FILE_CHOOSER) {
            if (filePathCallback == null) return;
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    results = new Uri[count];
                    for (int i = 0; i < count; i++) {
                        results[i] = data.getClipData().getItemAt(i).getUri();
                    }
                } else if (data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }

        if (requestCode == REQ_SCAN) {
            String cb = pendingScanCallbackId;
            pendingScanCallbackId = null;
            if (bridge == null || cb == null) return;
            if (resultCode == RESULT_OK && data != null) {
                String text = data.getStringExtra(ScanActivity.EXTRA_RESULT);
                try {
                    org.json.JSONObject obj = new org.json.JSONObject();
                    obj.put("text", text == null ? "" : text);
                    bridge.callback(cb, 0, "ok", obj);
                } catch (Exception ignored) {
                }
            } else {
                bridge.callback(cb, 1, "cancelled", null);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSION_SCAN) {
            String cb = pendingScanCallbackId;
            pendingScanCallbackId = null;
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                openScanner(cb);
            } else if (bridge != null) {
                bridge.callback(cb, 2, "permission denied", null);
            }
        }
    }

    // ---------------- 生命周期 ----------------

    @Override
    protected void onResume() {
        super.onResume();
        applyFullscreen();
        if (webView == null) return;
        webView.onResume();
        tvTitle.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onPause() {
        if (webView != null) webView.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) webView.saveState(outState);
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            android.view.ViewParent parent = webView.getParent();
            if (parent instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) parent).removeView(webView);
            }
            webView.removeJavascriptInterface("MobileHub");
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.setWebViewClient(null);
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}