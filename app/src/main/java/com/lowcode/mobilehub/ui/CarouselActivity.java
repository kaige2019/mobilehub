package com.lowcode.mobilehub.ui;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;

import com.lowcode.mobilehub.BuildConfig;
import com.lowcode.mobilehub.R;
import com.lowcode.mobilehub.data.ConnectionStore;
import com.lowcode.mobilehub.model.Connection;
import com.lowcode.mobilehub.util.Prefs;
import com.lowcode.mobilehub.util.UiUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 看板轮播：把已添加的系统按顺序循环播放，每隔 N 秒（默认 10 秒）切下一屏。
 *
 * 每个系统对应一个独立 WebView，进入时一次性预加载；切屏只做显隐切换，
 * 不再重新 loadUrl，避免切到下一屏时白屏几秒。
 *
 * 顶部状态条与浮窗菜单钮默认隐藏，点一下屏幕呼出，数秒无操作自动收起；
 * 浮窗菜单提供返回上一页、刷新、回首页、暂停 / 继续、设置。
 */
public class CarouselActivity extends AppCompatActivity {

    /** 位移与时长阈值：小于它才算“点一下”，避免滑动翻页时误触发。 */
    private static final float TAP_SLOP_DP = 12f;
    private static final long TAP_MAX_MS = 260L;

    /** 控制层呼出后自动收起的时长。 */
    private static final long CONTROL_AUTO_HIDE_MS = 3000L;

    /** 拖拽判定阈值：移动超过该距离才算拖动，否则视为点击。 */
    private static final int FAB_DRAG_SLOP_DP = 8;

    /** 最多同时缓存的看板数量，超出后不再为非相邻屏创建 WebView，控制内存。 */
    private static final int MAX_CACHE = 6;

    private FrameLayout container;
    private final List<WebView> webViews = new ArrayList<>();

    private TextView tvBadge;
    private TextView tvPaused;
    private ProgressBar progress;
    private View bar;
    private ImageButton fab;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Connection> items = new ArrayList<>();

    private int index = 0;
    private int intervalMs = 10000;
    private boolean paused = false;
    private ValueAnimator countdown;

    private boolean controlsVisible = false;
    private final Runnable hideControlsTask = this::hideControls;

    private float fabDownRawX, fabDownRawY;
    private int fabDownLeft, fabDownTop;
    private boolean fabDragging;

    private float downX, downY;
    private long downAt;

    private final Runnable nextTask = () -> {
        if (items.size() < 2) return;
        index = (index + 1) % items.size();
        show(index);
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        UiUtil.immersive(this, false);
        hideSystemBars();
        setContentView(R.layout.activity_carousel);

        items.clear();
        items.addAll(ConnectionStore.all());
        if (items.isEmpty()) {
            UiUtil.toast(this, "还没有添加系统");
            finish();
            return;
        }
        intervalMs = Math.max(3, Prefs.getCarouselIntervalSec()) * 1000;

        container = findViewById(R.id.carousel_container);
        tvBadge = findViewById(R.id.tv_badge);
        tvPaused = findViewById(R.id.tv_paused);
        progress = findViewById(R.id.carousel_progress);
        bar = findViewById(R.id.carousel_bar);
        fab = findViewById(R.id.btn_fab);

        attachFabDrag();
        applyFabSavedPosition();
        tvPaused.setOnClickListener(v -> togglePause(false));

        // 先为每屏占位，再按需创建并预加载 WebView
        for (int i = 0; i < items.size(); i++) {
            webViews.add(null);
        }
        for (int i = 0; i < items.size(); i++) {
            if (i < MAX_CACHE) {
                ensureWebView(i);
            }
        }
        show(0);
    }

    // ---------------- 全屏 ----------------

    private void hideSystemBars() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN);
        }
    }

    // ---------------- WebView ----------------

    /** 取第 i 屏的 WebView；不存在则创建、配置、加入容器并加载。 */
    private WebView ensureWebView(int i) {
        WebView existing = webViews.get(i);
        if (existing != null) return existing;

        WebView wv = new WebView(this);
        wv.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        wv.setVisibility(View.GONE);
        configureWebView(wv);
        container.addView(wv);
        wv.loadUrl(items.get(i).url);
        webViews.set(i, wv);
        return wv;
    }

    private WebView currentWebView() {
        return (index >= 0 && index < webViews.size()) ? webViews.get(index) : null;
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView(WebView wv) {
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setTextZoom(UiUtil.webTextZoom(this));
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(s.getUserAgentString() + " MobileHub/" + BuildConfig.VERSION_NAME + " Carousel");

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cm.setAcceptThirdPartyCookies(wv, true);
        }

        wv.setWebViewClient(new WebViewClient());
        wv.setBackgroundColor(0xFF000000);

        // 点一下呼出 / 收起控制层：不消费事件，网页自身的滚动和点击仍然正常
        wv.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    downAt = SystemClock.uptimeMillis();
                    break;
                case MotionEvent.ACTION_UP:
                    float slop = TAP_SLOP_DP * getResources().getDisplayMetrics().density;
                    boolean tap = Math.abs(e.getX() - downX) < slop
                            && Math.abs(e.getY() - downY) < slop
                            && SystemClock.uptimeMillis() - downAt < TAP_MAX_MS;
                    if (tap) toggleControls();
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    // ---------------- 浮窗拖拽 ----------------

    private void attachFabDrag() {
        int slop = UiUtil.dp(this, FAB_DRAG_SLOP_DP);
        fab.setOnTouchListener((v, e) -> {
            View parent = (View) v.getParent();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    fabDownRawX = e.getRawX();
                    fabDownRawY = e.getRawY();
                    fabDownLeft = v.getLeft();
                    fabDownTop = v.getTop();
                    fabDragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int dx = (int) (e.getRawX() - fabDownRawX);
                    int dy = (int) (e.getRawY() - fabDownRawY);
                    if (!fabDragging && Math.hypot(dx, dy) > slop) {
                        fabDragging = true;
                    }
                    if (fabDragging) {
                        int left = clamp(fabDownLeft + dx, 0, parent.getWidth() - v.getWidth());
                        int top = clamp(fabDownTop + dy, 0, parent.getHeight() - v.getHeight());
                        setFabMargin(left, top);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (fabDragging) {
                        Prefs.setCarouselFabX(v.getLeft());
                        Prefs.setCarouselFabY(v.getTop());
                    } else {
                        showFabMenu(v);
                    }
                    return true;
                default:
                    return false;
            }
        });
    }

    private void setFabMargin(int left, int top) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) fab.getLayoutParams();
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = left;
        lp.topMargin = top;
        fab.setLayoutParams(lp);
    }

    private void applyFabSavedPosition() {
        fab.post(() -> {
            int x = Prefs.getCarouselFabX();
            int y = Prefs.getCarouselFabY();
            if (x < 0 || y < 0) return;
            View parent = (View) fab.getParent();
            int left = clamp(x, 0, Math.max(0, parent.getWidth() - fab.getWidth()));
            int top = clamp(y, 0, Math.max(0, parent.getHeight() - fab.getHeight()));
            setFabMargin(left, top);
        });
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    // ---------------- 控制层显隐 ----------------

    private void showControls() {
        controlsVisible = true;
        bar.setVisibility(View.VISIBLE);
        fab.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideControlsTask);
        handler.postDelayed(hideControlsTask, CONTROL_AUTO_HIDE_MS);
    }

    private void hideControls() {
        controlsVisible = false;
        bar.setVisibility(View.GONE);
        fab.setVisibility(View.GONE);
    }

    private void toggleControls() {
        if (controlsVisible) hideControls();
        else showControls();
    }

    /** 浮窗菜单：返回上一页 / 刷新 / 回首页 / 暂停·继续 / 设置。 */
    private void showFabMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 1, R.string.main_menu_back);
        menu.getMenu().add(0, 2, 2, R.string.main_menu_refresh);
        menu.getMenu().add(0, 3, 3, R.string.main_menu_home);
        menu.getMenu().add(0, 4, 4, paused ? R.string.carousel_menu_resume : R.string.carousel_menu_pause);
        menu.getMenu().add(0, 5, 5, R.string.main_menu_settings);

        menu.setOnMenuItemClickListener(item -> {
            WebView wv = currentWebView();
            switch (item.getItemId()) {
                case 1:
                    if (wv != null && wv.canGoBack()) wv.goBack();
                    return true;
                case 2:
                    if (wv != null) wv.reload();
                    return true;
                case 3:
                    finish();
                    return true;
                case 4:
                    togglePause(false);
                    return true;
                case 5:
                    startActivity(new Intent(this, SettingsActivity.class));
                    return true;
                default:
                    return false;
            }
        });
        menu.setOnDismissListener(m -> {
            if (controlsVisible) handler.postDelayed(hideControlsTask, CONTROL_AUTO_HIDE_MS);
        });

        handler.removeCallbacks(hideControlsTask);
        menu.show();
    }

    // ---------------- 轮播 ----------------

    private void show(int i) {
        if (items.isEmpty()) return;
        ensureWebView(i);
        Connection c = items.get(i);
        String label = (c.name == null || c.name.isEmpty() ? c.host() : c.name);
        tvBadge.setText(label + "   " + (i + 1) + "/" + items.size()
                + "   ·   " + (intervalMs / 1000) + " 秒/屏");
        // 只切显隐，已加载的页面不再重新请求
        for (int k = 0; k < webViews.size(); k++) {
            WebView wv = webViews.get(k);
            if (wv != null) {
                wv.setVisibility(k == i ? View.VISIBLE : View.GONE);
            }
        }
        startCountdown();
    }

    /** 启动倒计时：进度条同步走一遍，走完自动切下一屏。 */
    private void startCountdown() {
        handler.removeCallbacks(nextTask);
        if (countdown != null) countdown.cancel();

        progress.setProgress(0);
        if (paused || items.size() < 2) return;

        countdown = ValueAnimator.ofInt(0, 1000);
        countdown.setDuration(intervalMs);
        countdown.addUpdateListener(a -> progress.setProgress((int) a.getAnimatedValue()));
        countdown.start();

        handler.postDelayed(nextTask, intervalMs);
    }

    /**
     * @param byTap true 表示由点击屏幕触发（此时给个轻提示），false 表示点的是中间的提示块
     */
    private void togglePause(boolean byTap) {
        paused = !paused;
        tvPaused.setVisibility(paused ? View.VISIBLE : View.GONE);

        if (paused) {
            handler.removeCallbacks(nextTask);
            if (countdown != null) countdown.cancel();
            if (!byTap) UiUtil.toast(this, "已暂停");
        } else {
            startCountdown();
            if (!byTap) UiUtil.toast(this, "继续轮播");
        }
    }

    // ---------------- 生命周期 ----------------

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        if (!paused) startCountdown();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(nextTask);
        handler.removeCallbacks(hideControlsTask);
        if (countdown != null) countdown.cancel();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (countdown != null) countdown.cancel();
        for (WebView wv : webViews) {
            if (wv != null) {
                wv.stopLoading();
                wv.destroy();
            }
        }
        webViews.clear();
        super.onDestroy();
    }
}
