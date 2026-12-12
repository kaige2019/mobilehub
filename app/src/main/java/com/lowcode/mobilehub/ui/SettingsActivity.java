package com.lowcode.mobilehub.ui;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.switchmaterial.SwitchMaterial;
import com.lowcode.mobilehub.BuildConfig;
import com.lowcode.mobilehub.R;
import com.lowcode.mobilehub.data.ConnectionStore;
import com.lowcode.mobilehub.model.Connection;
import com.lowcode.mobilehub.util.Prefs;
import com.lowcode.mobilehub.util.UiUtil;

/**
 * 设置页：服务器、缓存、会话、启动锁与版本信息。
 */
public class SettingsActivity extends AppCompatActivity {

    private TextView tvServer;
    private SwitchMaterial swLock;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiUtil.immersive(this, true);
        setContentView(R.layout.activity_settings);

        LinearLayout header = findViewById(R.id.ll_header);
        header.setPadding(0, UiUtil.statusBarHeight(this), 0, 0);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());

        tvServer = findViewById(R.id.tv_server);
        swLock = findViewById(R.id.sw_lock);

        findViewById(R.id.btn_change_server).setOnClickListener(v -> {
            Intent i = new Intent(this, HomeActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
            finish();
        });

        findViewById(R.id.row_clear_cache).setOnClickListener(v -> clearCache());

        findViewById(R.id.row_check_update).setOnClickListener(v ->
                com.lowcode.mobilehub.net.UpdateChecker.promptIfAvailable(this, true));

        TextView tvUpdateHint = findViewById(R.id.tv_update_hint);
        tvUpdateHint.setText("当前版本 v" + BuildConfig.VERSION_NAME);

        findViewById(R.id.row_logout).setOnClickListener(v -> confirmLogout());

        swLock.setChecked(Prefs.isLockEnabled());
        // 初始值在注册监听前设置，因此这里只会响应用户操作
        swLock.setOnCheckedChangeListener((btn, checked) -> {
            Prefs.setLockEnabled(checked);
            Toast.makeText(this, checked ? "已开启启动锁" : "已关闭启动锁", Toast.LENGTH_SHORT).show();
        });
        ((View) findViewById(R.id.row_lock)).setOnClickListener(v -> swLock.setChecked(!swLock.isChecked()));

        bindTouchOptions();

        TextView tvAbout = findViewById(R.id.tv_about);
        tvAbout.setText("应用：" + getString(R.string.app_name)
                + "\n版本：" + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")"
                + "\n包名：" + BuildConfig.APPLICATION_ID
                + "\n支持：Android " + (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N ? "7.0+" : "7.0+")
                + "\n说明：本项目为自研通用 Web 应用容器，用于技术研究与私有化部署验证。");

        FloatingMenuHelper.Options fabOpts = new FloatingMenuHelper.Options();
        fabOpts.showSettings = false;
        FloatingMenuHelper.attach(this, fabOpts, new FloatingMenuHelper.Actions(this) {
        });
    }

    /** 触摸屏适配：大屏字号放大、沉浸全屏。 */
    private void bindTouchOptions() {
        final SwitchMaterial swTextZoom = findViewById(R.id.sw_text_zoom);
        swTextZoom.setChecked(Prefs.isTextZoomEnabled());
        swTextZoom.setOnCheckedChangeListener((btn, checked) -> {
            Prefs.setTextZoomEnabled(checked);
            Toast.makeText(this, checked ? "已在平板/一体机上放大网页正文" : "已恢复网页原始字号",
                    Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.row_text_zoom).setOnClickListener(v ->
                swTextZoom.setChecked(!swTextZoom.isChecked()));

        final SwitchMaterial swFullscreen = findViewById(R.id.sw_fullscreen);
        swFullscreen.setChecked(Prefs.isFullscreenEnabled());
        swFullscreen.setOnCheckedChangeListener((btn, checked) -> {
            Prefs.setFullscreenEnabled(checked);
            Toast.makeText(this,
                    checked ? "已开启沉浸全屏，重新进入系统页面后生效" : "已关闭沉浸全屏",
                    Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.row_fullscreen).setOnClickListener(v ->
                swFullscreen.setChecked(!swFullscreen.isChecked()));

        bindCarouselSwitch();
        bindCarouselInterval();
    }

    /** 看板轮播入口开关（默认关）；手机屏幕不支持，置灰并给出说明。 */
    private void bindCarouselSwitch() {
        final boolean large = getResources().getConfiguration().smallestScreenWidthDp >= 600;
        final SwitchMaterial sw = findViewById(R.id.sw_show_carousel);
        final TextView desc = findViewById(R.id.tv_show_carousel_desc);
        final View row = findViewById(R.id.row_show_carousel);

        sw.setChecked(Prefs.isShowCarousel());
        if (!large) {
            sw.setEnabled(false);
            row.setAlpha(0.6f);
            desc.setText(R.string.settings_show_carousel_phone);
            row.setOnClickListener(null);
        } else {
            sw.setOnCheckedChangeListener((btn, checked) -> {
                Prefs.setShowCarousel(checked);
                Toast.makeText(this, checked ? "首页已显示轮播入口" : "已隐藏轮播入口",
                        Toast.LENGTH_SHORT).show();
            });
            row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        }
    }

    /** 看板轮播间隔：5 / 10 / 15 / 30 / 60 秒，默认 10 秒。 */
    private void bindCarouselInterval() {
        final int[] secs = {5, 10, 15, 30, 60};
        final String[] labels = {"5 秒 / 屏", "10 秒 / 屏", "15 秒 / 屏", "30 秒 / 屏", "60 秒 / 屏"};
        final TextView tv = findViewById(R.id.tv_carousel_interval);

        int cur = Prefs.getCarouselIntervalSec();
        int checkedIdx = 1;
        for (int i = 0; i < secs.length; i++) {
            if (secs[i] == cur) checkedIdx = i;
        }
        final int checked = checkedIdx;
        tv.setText(labels[checked]);

        findViewById(R.id.row_carousel).setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(R.string.settings_carousel)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    Prefs.setCarouselIntervalSec(secs[which]);
                    tv.setText(labels[which]);
                    d.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show());
    }

    private void clearCache() {
        try {
            WebStorage.getInstance().deleteAllData();
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
                android.webkit.WebView wv = new android.webkit.WebView(this);
                wv.clearCache(true);
                wv.destroy();
            }
            Toast.makeText(this, R.string.settings_cleared, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "清理失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings_logout)
                .setMessage(R.string.settings_confirm_logout)
                .setNegativeButton(R.string.settings_cancel, null)
                .setPositiveButton(R.string.settings_confirm, (d, w) -> {
                    Prefs.clearSession();
                    try {
                        CookieManager cm = CookieManager.getInstance();
                        cm.removeAllCookies(null);
                        cm.flush();
                    } catch (Exception ignored) {
                    }
                    Toast.makeText(this, R.string.settings_logged_out, Toast.LENGTH_SHORT).show();
                    Intent i = new Intent(this, HomeActivity.class);
                    i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(i);
                    finish();
                })
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        bindCurrent();
    }

    /** 顶部显示当前系统：优先名称，其次地址。 */
    private void bindCurrent() {
        String id = ConnectionStore.currentId();
        Connection c = ConnectionStore.get(id);
        if (c != null) {
            tvServer.setText((TextUtils.isEmpty(c.name) ? c.url : c.name) + "\n" + c.url);
        } else {
            String fallback = Prefs.getServer();
            tvServer.setText(TextUtils.isEmpty(fallback) ? "未选择系统" : fallback);
        }
    }
}