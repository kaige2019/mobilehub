package com.lowcode.mobilehub.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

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
 * 支持手动左右滑动切换上一屏 / 下一屏：跟手平移，松手按位移或甩动速度判定翻页，
 * 不足则回弹；首尾环绕。顶部状态条默认隐藏，点一下屏幕呼出、数秒无操作自动收起。
 */
public class CarouselActivity extends AppCompatActivity {

    /** 点一下判定：位移与时长阈值。 */
    private static final float TAP_SLOP_DP = 12f;
    private static final long TAP_MAX_MS = 260L;

    /** 翻页手势：方向判定位移阈值。 */
    private static final float DRAG_SLOP_DP = 12f;
    /** 松手翻页：位移超过屏宽比例即翻页。 */
    private static final float PAGE_RATIO = 0.25f;
    /** 甩动翻页速度阈值（px/ms）。 */
    private static final float FLING_VELOCITY = 0.35f;

    /** 控制层呼出后自动收起的时长。 */
    private static final long CONTROL_AUTO_HIDE_MS = 3000L;

    /** 最多同时缓存的看板数量，超出后不再为非相邻屏创建 WebView，控制内存。 */
    private static final int MAX_CACHE = 6;

    /** 手势状态：未判定 / 横向翻页 / 纵向滚动。 */
    private static final int STATE_NONE = 0;
    private static final int STATE_HORIZONTAL = 1;
    private static final int STATE_VERTICAL = 2;

    private FrameLayout container;
    private final List<WebView> webViews = new ArrayList<>();

    private TextView tvBadge;
    private TextView tvPaused;
    private ProgressBar progress;
    private View bar;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Connection> items = new ArrayList<>();

    private int index = 0;
    private int intervalMs = 10000;
    private boolean paused = false;
    private ValueAnimator countdown;

    private boolean controlsVisible = false;
    private final Runnable hideControlsTask = this::hideControls;

    // ---------------- 翻页手势 ----------------
    private int dragState = STATE_NONE;
    private float downRawX, downRawY;
    private long downAt;
    private float lastRawX;
    private long lastMoveAt;
    private float lastVelocity;
    private WebView dragCur, dragPrev, dragNext;

    private final Runnable nextTask = () -> {
        if (items.size() < 2) return;
        goTo((index + 1) % items.size(), 1);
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

        tvPaused.setOnClickListener(v -> togglePause(false));

        FloatingMenuHelper.Options fabOpts = new FloatingMenuHelper.Options();
        fabOpts.showBack = true;
        fabOpts.showRefresh = true;
        fabOpts.showPause = true;
        fabOpts.paused = paused;
        FloatingMenuHelper.attach(this, fabOpts, new FloatingMenuHelper.Actions(this) {
            @Override
            public void onBack() {
                WebView wv = currentWebView();
                if (wv != null && wv.canGoBack()) wv.goBack();
            }

            @Override
            public void onRefresh() {
                WebView wv = currentWebView();
                if (wv != null) wv.reload();
            }

            @Override
            public void onPauseToggle() {
                togglePause(false);
            }
        });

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

        // 手势：横向翻页由本层接管跟手平移；纵向滚动放行给网页；轻点呼出/收起状态条。
        wv.setOnTouchListener((v, e) -> {
            float rawX = e.getRawX();
            float rawY = e.getRawY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragState = STATE_NONE;
                    downRawX = rawX;
                    downRawY = rawY;
                    downAt = SystemClock.uptimeMillis();
                    lastRawX = rawX;
                    lastMoveAt = downAt;
                    lastVelocity = 0;
                    pauseCountdown();
                    return false;

                case MotionEvent.ACTION_MOVE: {
                    float dx = rawX - downRawX;
                    float dy = rawY - downRawY;
                    float slop = DRAG_SLOP_DP * getResources().getDisplayMetrics().density;

                    if (dragState == STATE_NONE) {
                        if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                            dragState = STATE_HORIZONTAL;
                            preparePeers();
                        } else if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) {
                            dragState = STATE_VERTICAL;
                        }
                    }
                    if (dragState == STATE_HORIZONTAL) {
                        long now = SystemClock.uptimeMillis();
                        long dt = now - lastMoveAt;
                        if (dt > 0) lastVelocity = (rawX - lastRawX) / dt;
                        lastRawX = rawX;
                        lastMoveAt = now;
                        onDragMove(dx);
                        return true;
                    }
                    return false;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragState == STATE_HORIZONTAL) {
                        onDragEnd(rawX - downRawX);
                        return true;
                    }
                    if (dragState == STATE_NONE) {
                        float tapSlop = TAP_SLOP_DP * getResources().getDisplayMetrics().density;
                        boolean tap = Math.abs(rawX - downRawX) < tapSlop
                                && Math.abs(rawY - downRawY) < tapSlop
                                && SystemClock.uptimeMillis() - downAt < TAP_MAX_MS;
                        if (tap) toggleControls();
                        resumeCountdownIfNeeded();
                    }
                    return false;

                default:
                    return false;
            }
        });
    }

    // ---------------- 翻页手势处理 ----------------

    private void preparePeers() {
        int n = items.size();
        dragCur = currentWebView();
        if (n < 2) {
            dragPrev = null;
            dragNext = null;
            return;
        }
        dragPrev = ensureWebView((index - 1 + n) % n);
        dragNext = ensureWebView((index + 1) % n);
        layoutPeers();
    }

    /** 把当前页放正中，上一屏贴左、下一屏贴右，其余隐藏。 */
    private void layoutPeers() {
        int n = items.size();
        if (n < 2) return;
        int w = container.getWidth();
        int prev = (index - 1 + n) % n;
        int next = (index + 1) % n;
        for (int k = 0; k < webViews.size(); k++) {
            WebView wv = webViews.get(k);
            if (wv == null) continue;
            if (k == index) {
                wv.setVisibility(View.VISIBLE);
                wv.setTranslationX(0);
            } else if (k == prev) {
                wv.setVisibility(View.VISIBLE);
                wv.setTranslationX(-w);
            } else if (k == next) {
                wv.setVisibility(View.VISIBLE);
                wv.setTranslationX(w);
            } else {
                wv.setVisibility(View.GONE);
            }
        }
    }

    private void onDragMove(float dx) {
        if (dragCur == null) return;
        int w = container.getWidth();
        dragCur.setTranslationX(dx);
        if (dragNext != null) dragNext.setTranslationX(w + dx);
        if (dragPrev != null) dragPrev.setTranslationX(-w + dx);
    }

    private void onDragEnd(float dx) {
        int n = items.size();
        if (n < 2) {
            resetDragState();
            resumeCountdownIfNeeded();
            return;
        }
        int w = container.getWidth();
        boolean toNext = dx < -w * PAGE_RATIO || lastVelocity < -FLING_VELOCITY;
        boolean toPrev = dx > w * PAGE_RATIO || lastVelocity > FLING_VELOCITY;

        if (toNext) {
            int target = (index + 1) % n;
            animateTo(target, 1);
        } else if (toPrev) {
            int target = (index - 1 + n) % n;
            animateTo(target, -1);
        } else {
            animateBack();
        }
    }

    /** 翻页动画：当前页滑出，相邻页滑入。 */
    private void animateTo(int target, int dir) {
        int w = container.getWidth();
        WebView from = dragCur;
        WebView side = dir > 0 ? dragNext : dragPrev;
        float fromStart = from != null ? from.getTranslationX() : 0;
        float fromEnd = dir > 0 ? -w : w;
        float sideStart = side != null ? side.getTranslationX() : (dir > 0 ? w : -w);
        float sideEnd = 0;

        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(280);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            if (from != null) from.setTranslationX(fromStart + (fromEnd - fromStart) * f);
            if (side != null) side.setTranslationX(sideStart + (sideEnd - sideStart) * f);
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                index = target;
                show(index);
                resetDragState();
            }
        });
        anim.start();
    }

    /** 回弹：三页回到各自原位。 */
    private void animateBack() {
        int w = container.getWidth();
        WebView from = dragCur;
        WebView next = dragNext;
        WebView prev = dragPrev;

        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(220);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            if (from != null) from.setTranslationX(from.getTranslationX() * (1 - f));
            if (next != null) next.setTranslationX(w + (next.getTranslationX() - w) * (1 - f));
            if (prev != null) prev.setTranslationX(-w + (prev.getTranslationX() + w) * (1 - f));
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                show(index);
                resetDragState();
            }
        });
        anim.start();
    }

    private void resetDragState() {
        dragState = STATE_NONE;
        dragCur = null;
        dragPrev = null;
        dragNext = null;
        lastVelocity = 0;
    }

    // ---------------- 状态条显隐 ----------------

    private void showControls() {
        controlsVisible = true;
        bar.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideControlsTask);
        handler.postDelayed(hideControlsTask, CONTROL_AUTO_HIDE_MS);
    }

    private void hideControls() {
        controlsVisible = false;
        bar.setVisibility(View.GONE);
    }

    private void toggleControls() {
        if (controlsVisible) hideControls();
        else showControls();
    }

    // ---------------- 轮播 ----------------

    private void show(int i) {
        if (items.isEmpty()) return;
        ensureWebView(i);
        Connection c = items.get(i);
        String label = (c.name == null || c.name.isEmpty() ? c.host() : c.name);
        tvBadge.setText(label + "   " + (i + 1) + "/" + items.size()
                + "   ·   " + (intervalMs / 1000) + " 秒/屏");
        // 复位平移与显隐，已加载的页面不再重新请求
        for (int k = 0; k < webViews.size(); k++) {
            WebView wv = webViews.get(k);
            if (wv != null) {
                wv.setTranslationX(0);
                wv.setVisibility(k == i ? View.VISIBLE : View.GONE);
            }
        }
        startCountdown();
    }

    /** 自动切到指定屏（环绕）。 */
    private void goTo(int target, int dir) {
        if (items.size() < 2) return;
        dragCur = currentWebView();
        dragPrev = ensureWebView((target - 1 + items.size()) % items.size());
        dragNext = ensureWebView((target + 1) % items.size());
        animateTo(target, dir);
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

    private void pauseCountdown() {
        handler.removeCallbacks(nextTask);
        if (countdown != null) countdown.cancel();
    }

    private void resumeCountdownIfNeeded() {
        if (!paused) startCountdown();
    }

    /**
     * @param byTap true 表示由点击屏幕触发（此时给个轻提示），false 表示点的是中间的提示块
     */
    private void togglePause(boolean byTap) {
        paused = !paused;
        tvPaused.setVisibility(paused ? View.VISIBLE : View.GONE);

        if (paused) {
            pauseCountdown();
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
