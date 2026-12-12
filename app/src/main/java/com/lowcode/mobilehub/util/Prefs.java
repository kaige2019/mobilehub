package com.lowcode.mobilehub.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import com.lowcode.mobilehub.App;
import com.lowcode.mobilehub.net.LanScanner;

import java.util.ArrayList;
import java.util.List;

/**
 * 轻量配置中心。所有可持久化的运行参数集中在这里，避免散落在各 Activity。
 */
public final class Prefs {

    private static SharedPreferences sp;

    public static final String KEY_SERVER = "server_url";
    public static final String KEY_TOKEN = "access_token";
    public static final String KEY_LAST_USER = "last_user";
    public static final String KEY_LAST_PATH = "last_path";
    public static final String KEY_LOCK_ENABLED = "lock_enabled";
    public static final String KEY_ALLOW_HTTP = "allow_http";
    public static final String KEY_USER_AGENT_SUFFIX = "ua_suffix";
    public static final String KEY_FIRST_RUN = "first_run_done";
    public static final String KEY_TITLE = "app_title";
    public static final String KEY_UPDATE_CHECKED_AT = "update_checked_at";
    public static final String KEY_SCAN_VISIBLE = "scan_entry_visible";
    /** 大屏上放大网页正文（默认开）。 */
    public static final String KEY_TEXT_ZOOM = "web_text_zoom";
    /** 沉浸全屏，隐藏系统栏（默认关，适合公共触摸屏）。 */
    public static final String KEY_FULLSCREEN = "immersive_fullscreen";
    /** 看板轮播间隔（秒）。 */
    public static final String KEY_CAROUSEL_INTERVAL = "carousel_interval_sec";
    /** 首页是否显示看板轮播入口（默认关，需用户主动开启）。 */
    public static final String KEY_SHOW_CAROUSEL = "show_carousel_entry";
    /** 要扫描的网段列表（逗号分隔，形如 192.168.1.0）。 */
    public static final String KEY_SCAN_SUBNETS = "scan_subnets";
    /** 被取消勾选的网段（逗号分隔）。 */
    public static final String KEY_SCAN_SUBNETS_OFF = "scan_subnets_off";
    /** 要探测的端口列表（逗号分隔）。 */
    public static final String KEY_SCAN_PORTS = "scan_ports";
    /** 上次自检填的 IP:端口，方便重复测试。 */
    public static final String KEY_SELFCHECK_LAST = "selfcheck_last";
    /** 轮播浮窗钮位置（px），-1 表示未保存，用默认右下角。 */
    public static final String KEY_CAROUSEL_FAB_X = "carousel_fab_x";
    public static final String KEY_CAROUSEL_FAB_Y = "carousel_fab_y";
    /** 全局浮窗钮位置（px），跨页面共享；-1 表示未保存。 */
    public static final String KEY_FAB_X = "global_fab_x";
    public static final String KEY_FAB_Y = "global_fab_y";

    /** 出厂默认网段：用户指定的几条，加本机网段由扫描页自动补。 */
    public static final String DEFAULT_SCAN_SUBNETS =
            "192.168.1.0,192.168.50.0,192.168.60.0,172.39.0.0,172.40.0.0";

    /**
     * 出厂默认端口。内网低代码/ERP 常见 8899、8090 这类非标端口，
     * 不在列表里的端口是扫不到的，所以这里给出常用的一组，并允许用户自己加。
     */
    public static final String DEFAULT_SCAN_PORTS = "80,8080,8000,5000,443,8888,8899,8090";

    private Prefs() {
    }

    public static void init(Context ctx) {
        sp = ctx.getSharedPreferences(App.PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static SharedPreferences s() {
        if (sp == null) {
            sp = App.ctx().getSharedPreferences(App.PREFS_NAME, Context.MODE_PRIVATE);
        }
        return sp;
    }

    public static String getServer() {
        return s().getString(KEY_SERVER, "");
    }

    public static void setServer(String url) {
        s().edit().putString(KEY_SERVER, url).apply();
    }

    public static boolean hasServer() {
        return !TextUtils.isEmpty(getServer());
    }

    public static String getToken() {
        return s().getString(KEY_TOKEN, "");
    }

    public static void setToken(String token) {
        s().edit().putString(KEY_TOKEN, token == null ? "" : token).apply();
    }

    public static String getLastUser() {
        return s().getString(KEY_LAST_USER, "");
    }

    public static void setLastUser(String user) {
        s().edit().putString(KEY_LAST_USER, user == null ? "" : user).apply();
    }

    public static String getLastPath() {
        return s().getString(KEY_LAST_PATH, "");
    }

    public static void setLastPath(String path) {
        s().edit().putString(KEY_LAST_PATH, path == null ? "" : path).apply();
    }

    public static boolean isLockEnabled() {
        return s().getBoolean(KEY_LOCK_ENABLED, false);
    }

    public static void setLockEnabled(boolean enabled) {
        s().edit().putBoolean(KEY_LOCK_ENABLED, enabled).apply();
    }

    public static boolean isAllowHttp() {
        return s().getBoolean(KEY_ALLOW_HTTP, true);
    }

    public static void setAllowHttp(boolean allow) {
        s().edit().putBoolean(KEY_ALLOW_HTTP, allow).apply();
    }

    public static boolean isFirstRunDone() {
        return s().getBoolean(KEY_FIRST_RUN, false);
    }

    public static void setFirstRunDone(boolean done) {
        s().edit().putBoolean(KEY_FIRST_RUN, done).apply();
    }

    public static String getTitle() {
        return s().getString(KEY_TITLE, "");
    }

    public static void setTitle(String title) {
        s().edit().putString(KEY_TITLE, title == null ? "" : title).apply();
    }

    /** 局域网扫描入口是否显示。默认隐藏，首页标题连点 6 下才切换。 */
    public static boolean isScanEntryVisible() {
        return s().getBoolean(KEY_SCAN_VISIBLE, false);
    }

    public static void setScanEntryVisible(boolean visible) {
        s().edit().putBoolean(KEY_SCAN_VISIBLE, visible).apply();
    }

    /** 上一次检查更新的时间戳（毫秒）。 */
    public static long getUpdateCheckedAt() {
        return s().getLong(KEY_UPDATE_CHECKED_AT, 0L);
    }

    public static void setUpdateCheckedAt(long at) {
        s().edit().putLong(KEY_UPDATE_CHECKED_AT, at).apply();
    }

    /** 平板 / 一体机上是否放大网页正文，默认开。 */
    public static boolean isTextZoomEnabled() {
        return s().getBoolean(KEY_TEXT_ZOOM, true);
    }

    public static void setTextZoomEnabled(boolean enabled) {
        s().edit().putBoolean(KEY_TEXT_ZOOM, enabled).apply();
    }

    /** 是否隐藏系统栏（沉浸全屏），默认关。 */
    public static boolean isFullscreenEnabled() {
        return s().getBoolean(KEY_FULLSCREEN, false);
    }

    public static void setFullscreenEnabled(boolean enabled) {
        s().edit().putBoolean(KEY_FULLSCREEN, enabled).apply();
    }

    /** 看板轮播间隔，单位秒，默认 10。 */
    public static int getCarouselIntervalSec() {
        return s().getInt(KEY_CAROUSEL_INTERVAL, 10);
    }

    public static void setCarouselIntervalSec(int sec) {
        s().edit().putInt(KEY_CAROUSEL_INTERVAL, Math.max(3, sec)).apply();
    }

    /** 是否显示首页看板轮播入口，默认关。 */
    public static boolean isShowCarousel() {
        return s().getBoolean(KEY_SHOW_CAROUSEL, false);
    }

    public static void setShowCarousel(boolean show) {
        s().edit().putBoolean(KEY_SHOW_CAROUSEL, show).apply();
    }

    // ---------------- 局域网扫描网段 ----------------

    /** 全部网段，保持用户排序；首次使用取默认值。 */
    public static List<String> getScanSubnets() {
        String raw = s().getString(KEY_SCAN_SUBNETS, DEFAULT_SCAN_SUBNETS);
        List<String> list = new ArrayList<>();
        for (String part : raw.split(",")) {
            String n = LanScanner.normalizePrefix(part);
            if (n != null && !list.contains(n)) list.add(n);
        }
        return list;
    }

    public static void setScanSubnets(List<String> subnets) {
        StringBuilder sb = new StringBuilder();
        if (subnets != null) {
            for (String p : subnets) {
                String n = LanScanner.normalizePrefix(p);
                if (n == null) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(n);
            }
        }
        s().edit().putString(KEY_SCAN_SUBNETS, sb.toString()).apply();
    }

    public static boolean isSubnetSelected(String prefix) {
        String off = s().getString(KEY_SCAN_SUBNETS_OFF, "");
        for (String part : off.split(",")) {
            String n = LanScanner.normalizePrefix(part);
            if (n != null && n.equals(prefix)) return false;
        }
        return true;
    }

    public static void setSubnetSelected(String prefix, boolean selected) {
        String n = LanScanner.normalizePrefix(prefix);
        if (n == null) return;
        List<String> off = new ArrayList<>();
        for (String part : s().getString(KEY_SCAN_SUBNETS_OFF, "").split(",")) {
            String o = LanScanner.normalizePrefix(part);
            if (o != null && !off.contains(o)) off.add(o);
        }
        if (selected) {
            off.remove(n);
        } else if (!off.contains(n)) {
            off.add(n);
        }
        StringBuilder sb = new StringBuilder();
        for (String o : off) {
            if (sb.length() > 0) sb.append(',');
            sb.append(o);
        }
        s().edit().putString(KEY_SCAN_SUBNETS_OFF, sb.toString()).apply();
    }

    // ---------------- 扫描端口 ----------------

    /** 要探测的端口，按用户顺序；解析失败或为空时退回默认端口。 */
    public static List<Integer> getScanPorts() {
        List<Integer> out = new ArrayList<>();
        String raw = s().getString(KEY_SCAN_PORTS, DEFAULT_SCAN_PORTS);
        for (String part : raw.split(",")) {
            String t = part.trim();
            if (t.isEmpty()) continue;
            try {
                int p = Integer.parseInt(t);
                if (p >= 1 && p <= 65535 && !out.contains(p)) out.add(p);
            } catch (NumberFormatException ignored) {
            }
        }
        if (out.isEmpty()) {
            for (String part : DEFAULT_SCAN_PORTS.split(",")) {
                out.add(Integer.parseInt(part.trim()));
            }
        }
        return out;
    }

    public static void setScanPorts(List<Integer> ports) {
        StringBuilder sb = new StringBuilder();
        if (ports != null) {
            for (Integer p : ports) {
                if (p == null || p < 1 || p > 65535) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(p);
            }
        }
        s().edit().putString(KEY_SCAN_PORTS, sb.toString()).apply();
    }

    public static String getSelfCheckLast() {
        return s().getString(KEY_SELFCHECK_LAST, "");
    }

    public static void setSelfCheckLast(String value) {
        s().edit().putString(KEY_SELFCHECK_LAST, value == null ? "" : value).apply();
    }

    /** 轮播浮窗钮横向位置（px），-1 表示未保存。 */
    public static int getCarouselFabX() {
        return s().getInt(KEY_CAROUSEL_FAB_X, -1);
    }

    public static void setCarouselFabX(int x) {
        s().edit().putInt(KEY_CAROUSEL_FAB_X, x).apply();
    }

    /** 轮播浮窗钮纵向位置（px），-1 表示未保存。 */
    public static int getCarouselFabY() {
        return s().getInt(KEY_CAROUSEL_FAB_Y, -1);
    }

    public static void setCarouselFabY(int y) {
        s().edit().putInt(KEY_CAROUSEL_FAB_Y, y).apply();
    }

    /** 全局浮窗钮横向位置（px），-1 表示未保存；兼容旧轮播位置。 */
    public static int getFabX() {
        int v = s().getInt(KEY_FAB_X, -1);
        if (v < 0) v = s().getInt(KEY_CAROUSEL_FAB_X, -1);
        return v;
    }

    public static void setFabX(int x) {
        s().edit().putInt(KEY_FAB_X, x).apply();
    }

    /** 全局浮窗钮纵向位置（px），-1 表示未保存；兼容旧轮播位置。 */
    public static int getFabY() {
        int v = s().getInt(KEY_FAB_Y, -1);
        if (v < 0) v = s().getInt(KEY_CAROUSEL_FAB_Y, -1);
        return v;
    }

    public static void setFabY(int y) {
        s().edit().putInt(KEY_FAB_Y, y).apply();
    }

    /** 清理会话相关的数据，用于“退出登录 / 切换服务器”。 */    public static void clearSession() {
        s().edit()
                .remove(KEY_TOKEN)
                .remove(KEY_LAST_PATH)
                .apply();
    }
}