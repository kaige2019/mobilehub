package com.lowcode.mobilehub.web;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Vibrator;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import com.lowcode.mobilehub.BuildConfig;
import com.lowcode.mobilehub.util.Prefs;

import org.json.JSONObject;

/**
 * 注入到网页的 window.MobileHub 对象。
 * 所有异步能力统一走 __mhCallback(callbackId, json)，避免 try-catch 地狱。
 *
 * 前端调用示例：
 *   MobileHub.scan("cb_1")
 *   window.__mhCallback = function(id, res) { console.log(id, res); }
 */
public class Bridge {

    private final Activity activity;
    private final WebView webView;

    public Bridge(Activity activity, WebView webView) {
        this.activity = activity;
        this.webView = webView;
    }

    // ---------- 基础信息 ----------

    @JavascriptInterface
    public String getVersion() {
        return BuildConfig.VERSION_NAME;
    }

    @JavascriptInterface
    public String getPlatform() {
        return "android/" + Build.VERSION.RELEASE;
    }

    @JavascriptInterface
    public String getServer() {
        return Prefs.getServer();
    }

    @JavascriptInterface
    public String getToken() {
        return Prefs.getToken();
    }

    @JavascriptInterface
    public void setToken(String token) {
        Prefs.setToken(token);
    }

    @JavascriptInterface
    public String getUser() {
        return Prefs.getLastUser();
    }

    @JavascriptInterface
    public void setUser(String user) {
        Prefs.setLastUser(user);
    }

    @JavascriptInterface
    public boolean isNetworkAvailable() {
        return NetworkState.isOnline(activity);
    }

    // ---------- UI ----------

    @JavascriptInterface
    public void toast(String msg) {
        activity.runOnUiThread(() ->
                android.widget.Toast.makeText(activity, msg == null ? "" : msg,
                        android.widget.Toast.LENGTH_SHORT).show());
    }

    @JavascriptInterface
    public void setTitle(final String title) {
        Prefs.setTitle(title);
        activity.runOnUiThread(() -> ((TitleHost) activity).onBridgeTitle(title));
    }

    @JavascriptInterface
    public void vibrate(int ms) {
        try {
            Vibrator v = (Vibrator) activity.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) {
                v.vibrate(Math.max(10, Math.min(ms, 800)));
            }
        } catch (Exception ignored) {
        }
    }

    @JavascriptInterface
    public void copyToClipboard(String text) {
        try {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("mobilehub", text));
            }
        } catch (Exception ignored) {
        }
    }

    // ---------- 页面控制 ----------

    @JavascriptInterface
    public void reload() {
        activity.runOnUiThread(() -> webView.reload());
    }

    @JavascriptInterface
    public void close() {
        activity.runOnUiThread(activity::finish);
    }

    @JavascriptInterface
    public void openSettings() {
        activity.runOnUiThread(() -> ((TitleHost) activity).onOpenSettings());
    }

    @JavascriptInterface
    public void openUrl(String url) {
        if (url == null || url.isEmpty()) return;
        activity.runOnUiThread(() -> {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(i);
            } catch (Exception e) {
                toast("无法打开链接");
            }
        });
    }

    // ---------- 扫码 ----------

    @JavascriptInterface
    public void scan(final String callbackId) {
        activity.runOnUiThread(() -> {
            if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                ((TitleHost) activity).requestScanPermission(callbackId);
                return;
            }
            ((TitleHost) activity).openScanner(callbackId);
        });
    }

    // ---------- 定位 ----------

    @JavascriptInterface
    public void getLocation(final String callbackId) {
        activity.runOnUiThread(() -> {
            if (activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                callback(callbackId, 2, "缺少定位权限", null);
                return;
            }
            try {
                LocationManager lm = (LocationManager) activity.getSystemService(Context.LOCATION_SERVICE);
                if (lm == null) {
                    callback(callbackId, 3, "定位服务不可用", null);
                    return;
                }
                Location loc = null;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                    if (loc == null) {
                        loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                    }
                } else {
                    loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                }
                if (loc == null) {
                    callback(callbackId, 4, "暂无定位数据", null);
                    return;
                }
                JSONObject data = new JSONObject();
                data.put("latitude", loc.getLatitude());
                data.put("longitude", loc.getLongitude());
                data.put("accuracy", loc.getAccuracy());
                callback(callbackId, 0, "ok", data);
            } catch (SecurityException se) {
                callback(callbackId, 5, "定位权限被拒绝", null);
            } catch (Exception e) {
                callback(callbackId, 6, String.valueOf(e.getMessage()), null);
            }
        });
    }

    // ---------- 回调 ----------

    /** 把结果回传给前端：调用 window.__mhCallback(callbackId, json)。 */
    public void callback(String callbackId, int code, String message, JSONObject data) {
        if (callbackId == null) return;
        try {
            JSONObject res = new JSONObject();
            res.put("code", code);
            res.put("message", message == null ? "" : message);
            res.put("data", data == null ? JSONObject.NULL : data);
            final String js = "javascript:(function(){try{if(window.__mhCallback){window.__mhCallback("
                    + JSONObject.quote(callbackId) + "," + res + ");}}catch(e){}})()";
            activity.runOnUiThread(() -> webView.evaluateJavascript(js, null));
        } catch (Exception ignored) {
        }
    }

    /** 由 Activity 反向调用前端自定义事件。 */
    public void emit(String event, JSONObject payload) {
        try {
            final String js = "javascript:(function(){try{if(window.__mhEvent){window.__mhEvent("
                    + JSONObject.quote(event) + "," + (payload == null ? "{}" : payload.toString())
                    + ");}}catch(e){}})()";
            activity.runOnUiThread(() -> webView.evaluateJavascript(js, null));
        } catch (Exception ignored) {
        }
    }

    /** Activity 需要实现的最小契约，避免 Bridge 直接持有具体 Activity 类型。 */
    public interface TitleHost {
        void onBridgeTitle(String title);

        void onOpenSettings();

        void openScanner(String callbackId);

        void requestScanPermission(String callbackId);
    }
}