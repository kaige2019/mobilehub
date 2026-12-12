package com.lowcode.mobilehub.util;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;

public final class UiUtil {

    private UiUtil() {
    }

    public static int dp(Context ctx, float value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    public static void toast(Context ctx, String msg) {
        if (ctx == null || msg == null) return;
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
    }

    /** 沉浸式：内容绘制到状态栏下面，状态栏透明 + 深色图标。 */
    public static void immersive(Activity activity, boolean lightIcons) {
        Window w = activity.getWindow();
        w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
        } else {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
        setLightStatusBar(activity, lightIcons);
    }

    public static void setLightStatusBar(Activity activity, boolean light) {
        View decor = activity.getWindow().getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (light) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        } else {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (light) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            } else {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        }
        decor.setSystemUiVisibility(flags);
    }

    public static int statusBarHeight(Context ctx) {
        int id = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? ctx.getResources().getDimensionPixelSize(id) : dp(ctx, 24);
    }

    public static int navBarHeight(Context ctx) {
        int id = ctx.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? ctx.getResources().getDimensionPixelSize(id) : dp(ctx, 48);
    }

    public static boolean isHttpUrl(String url) {
        if (url == null) return true;
        String lower = url.toLowerCase();
        return lower.startsWith("http://");
    }

    /** 平板 / 触摸一体机：最小宽度 ≥ 600dp。 */
    public static boolean isLargeScreen(Context ctx) {
        return ctx.getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    /** 当前可用宽度（dp），用于判断列数与字号。 */
    public static int screenWidthDp(Context ctx) {
        return ctx.getResources().getConfiguration().screenWidthDp;
    }

    /**
     * 网页正文缩放百分比。内网低代码系统多是固定宽度的桌面版页面，
     * 在平板 / 一体机上按屏幕宽度补一点放大，手机保持 100%。
     */
    public static int webTextZoom(Context ctx) {
        if (!Prefs.isTextZoomEnabled() || !isLargeScreen(ctx)) return 100;
        int w = screenWidthDp(ctx);
        if (w >= 1000) return 130;
        if (w >= 800) return 120;
        return 110;
    }
}