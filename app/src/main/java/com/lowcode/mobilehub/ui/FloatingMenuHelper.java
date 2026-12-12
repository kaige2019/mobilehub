package com.lowcode.mobilehub.ui;

import android.app.Activity;
import android.content.Intent;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;

import androidx.appcompat.widget.PopupMenu;

import com.lowcode.mobilehub.R;
import com.lowcode.mobilehub.util.Prefs;
import com.lowcode.mobilehub.util.UiUtil;

/**
 * 全局可拖拽浮窗菜单。跨页面共享同一个浮钮，位置持久化记忆，下次进入仍在原处。
 * 菜单条目按 {@link Options} 开关，动作通过 {@link Actions} 回调到各页面。
 */
public class FloatingMenuHelper {

    public static class Options {
        /** 返回上一页（WebView 后退）。 */
        public boolean showBack = false;
        /** 刷新当前页。 */
        public boolean showRefresh = false;
        /** 复制当前链接。 */
        public boolean showCopy = false;
        /** 返回列表（首页）。 */
        public boolean showHome = true;
        /** 打开设置。 */
        public boolean showSettings = true;
        /** 退出应用。 */
        public boolean showExit = true;
        /** 暂停 / 继续（轮播专用）。 */
        public boolean showPause = false;
        /** 当前是否处于暂停态，决定菜单项文案。 */
        public boolean paused = false;
    }

    /** 动作回调；未覆写的方法走默认实现（回列表 / 设置 / 退出）。 */
    public static class Actions {
        protected final Activity act;

        public Actions(Activity act) {
            this.act = act;
        }

        public void onBack() {
        }

        public void onRefresh() {
        }

        public void onCopy() {
        }

        public void onHome() {
            goHome(act);
        }

        public void onSettings() {
            openSettings(act);
        }

        public void onExit() {
            exitApp(act);
        }

        public void onPauseToggle() {
        }
    }

    private static final int FAB_SIZE_DP = 48;
    private static final int FAB_MARGIN_DP = 16;
    private static final int DRAG_SLOP_DP = 8;

    private final Activity act;
    private final Options opts;
    private final Actions actions;
    private final ImageButton fab;

    private float downRawX, downRawY;
    private int downLeft, downTop;
    private boolean dragging;

    public static FloatingMenuHelper attach(Activity act, Options opts, Actions actions) {
        return new FloatingMenuHelper(act, opts, actions);
    }

    private FloatingMenuHelper(Activity act, Options opts, Actions actions) {
        this.act = act;
        this.opts = opts;
        this.actions = actions;

        ViewGroup decor = (ViewGroup) act.getWindow().getDecorView();
        int size = UiUtil.dp(act, FAB_SIZE_DP);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
        lp.gravity = Gravity.END | Gravity.BOTTOM;
        int m = UiUtil.dp(act, FAB_MARGIN_DP);
        lp.rightMargin = m;
        lp.bottomMargin = m;

        fab = new ImageButton(act);
        fab.setLayoutParams(lp);
        fab.setBackgroundResource(R.drawable.bg_fab);
        fab.setImageResource(R.drawable.ic_settings);
        fab.setColorFilter(0xFFFFFFFF);
        fab.setScaleType(ImageButton.ScaleType.CENTER_INSIDE);
        fab.setContentDescription(act.getString(R.string.common_more));

        attachDrag();
        decor.addView(fab);
        fab.post(this::applySavedPosition);
    }

    // ---------------- 拖拽与位置记忆 ----------------

    private void attachDrag() {
        int slop = UiUtil.dp(act, DRAG_SLOP_DP);
        fab.setOnTouchListener((v, e) -> {
            ViewGroup parent = (ViewGroup) v.getParent();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    downLeft = v.getLeft();
                    downTop = v.getTop();
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int dx = (int) (e.getRawX() - downRawX);
                    int dy = (int) (e.getRawY() - downRawY);
                    if (!dragging && Math.hypot(dx, dy) > slop) {
                        dragging = true;
                    }
                    if (dragging) {
                        int left = clamp(downLeft + dx, 0,
                                Math.max(0, parent.getWidth() - v.getWidth()));
                        int top = clamp(downTop + dy, 0,
                                Math.max(0, parent.getHeight() - v.getHeight()));
                        setFabMargin(left, top);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) {
                        Prefs.setFabX(v.getLeft());
                        Prefs.setFabY(v.getTop());
                    } else {
                        showMenu();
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

    private void applySavedPosition() {
        int x = Prefs.getFabX();
        int y = Prefs.getFabY();
        if (x < 0 || y < 0) return;
        ViewGroup parent = (ViewGroup) fab.getParent();
        int left = clamp(x, 0, Math.max(0, parent.getWidth() - fab.getWidth()));
        int top = clamp(y, 0, Math.max(0, parent.getHeight() - fab.getHeight()));
        setFabMargin(left, top);
    }

    // ---------------- 菜单 ----------------

    private void showMenu() {
        PopupMenu menu = new PopupMenu(act, fab);
        int order = 1;
        if (opts.showBack) menu.getMenu().add(0, 1, order++, R.string.main_menu_back);
        if (opts.showRefresh) menu.getMenu().add(0, 2, order++, R.string.main_menu_refresh);
        if (opts.showCopy) menu.getMenu().add(0, 3, order++, R.string.main_menu_share);
        if (opts.showHome) menu.getMenu().add(0, 4, order++, R.string.menu_home_list);
        if (opts.showSettings) menu.getMenu().add(0, 5, order++, R.string.main_menu_settings);
        if (opts.showPause) menu.getMenu().add(0, 6, order++,
                opts.paused ? R.string.carousel_menu_resume : R.string.carousel_menu_pause);
        if (opts.showExit) menu.getMenu().add(0, 7, order++, R.string.common_exit);

        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    actions.onBack();
                    return true;
                case 2:
                    actions.onRefresh();
                    return true;
                case 3:
                    actions.onCopy();
                    return true;
                case 4:
                    actions.onHome();
                    return true;
                case 5:
                    actions.onSettings();
                    return true;
                case 6:
                    actions.onPauseToggle();
                    return true;
                case 7:
                    actions.onExit();
                    return true;
                default:
                    return false;
            }
        });
        menu.show();
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    // ---------------- 默认动作 ----------------

    /** 清栈回到系统列表首页。 */
    public static void goHome(Activity act) {
        Intent i = new Intent(act, HomeActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        act.startActivity(i);
    }

    /** 打开设置页。 */
    public static void openSettings(Activity act) {
        act.startActivity(new Intent(act, SettingsActivity.class));
    }

    /** 退出整个任务，回到桌面。 */
    public static void exitApp(Activity act) {
        act.finishAffinity();
    }
}
