package com.lowcode.mobilehub.ui;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.lowcode.mobilehub.BuildConfig;
import com.lowcode.mobilehub.R;
import com.lowcode.mobilehub.util.Prefs;
import com.lowcode.mobilehub.util.UiUtil;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 服务器地址配置页。首启必经；设置页可再次进入修改。
 */
public class ServerSetupActivity extends AppCompatActivity {

    public static final String EXTRA_FROM_SETTINGS = "from_settings";
    private static final int REQ_SCAN = 2001;

    private EditText etServer;
    private MaterialButton btnConnect;
    private TextView tvProbe;
    private TextView tvFooter;
    private boolean fromSettings;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiUtil.immersive(this, true);
        setContentView(R.layout.activity_setup);

        fromSettings = getIntent().getBooleanExtra(EXTRA_FROM_SETTINGS, false);

        // 内容顶到状态栏下方，避免沉浸式下标题被状态栏压住
        android.view.View scrollRoot = findViewById(R.id.scroll_setup);
        if (scrollRoot != null) {
            scrollRoot.setPadding(0, UiUtil.statusBarHeight(this), 0, 0);
        }

        etServer = findViewById(R.id.et_server);
        btnConnect = findViewById(R.id.btn_connect);
        tvProbe = findViewById(R.id.tv_probe);
        tvFooter = findViewById(R.id.tv_footer);
        LinearLayout btnScan = findViewById(R.id.btn_scan);

        String existing = Prefs.getServer();
        if (!TextUtils.isEmpty(existing)) {
            etServer.setText(existing);
            etServer.setSelection(existing.length());
        } else {
            etServer.requestFocus();
        }

        tvFooter.setText("v" + BuildConfig.VERSION_NAME + " · 技术研究用途，不含任何第三方商业组件");

        btnConnect.setOnClickListener(v -> submit());
        btnScan.setOnClickListener(v -> {
            Intent i = new Intent(this, ScanActivity.class);
            startActivityForResult(i, REQ_SCAN);
        });

        etServer.setOnEditorActionListener((v, actionId, event) -> {
            submit();
            return true;
        });
    }

    private void submit() {
        String raw = etServer.getText() == null ? "" : etServer.getText().toString().trim();
        if (TextUtils.isEmpty(raw)) {
            tip(getString(R.string.setup_error_empty), false, true);
            return;
        }
        String url = normalize(raw);
        if (url == null) {
            tip(getString(R.string.setup_error_scheme), false, true);
            return;
        }
        etServer.setText(url);
        setBusy(true);
        tip(getString(R.string.setup_probe_checking), true, true);
        executor.execute(() -> {
            boolean ok = probe(url);
            mainHandler.post(() -> {
                setBusy(false);
                if (ok) {
                    commit(url);
                } else {
                    tip(getString(R.string.setup_probe_fail), false, true);
                }
            });
        });
    }

    /** 允许用户只输入域名；统一补全 https:// 并去掉末尾斜杠。 */
    private String normalize(String raw) {
        String url = raw.trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            if (url.contains("://")) return null;
            url = "https://" + url;
        }
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    private boolean probe(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("HEAD");
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "MobileHub/" + BuildConfig.VERSION_NAME);
            int code = conn.getResponseCode();
            return code < 500;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void commit(String url) {
        String old = Prefs.getServer();
        if (!url.equals(old)) {
            Prefs.clearSession();
        }
        Prefs.setServer(url);
        Prefs.setFirstRunDone(true);
        tip(getString(R.string.setup_probe_ok), true, false);

        if (fromSettings) {
            setResult(RESULT_OK);
            finish();
        } else {
            startActivity(new Intent(this, MainActivity.class));
            finish();
        }
    }

    private void setBusy(boolean busy) {
        btnConnect.setEnabled(!busy);
        btnConnect.setText(busy ? getString(R.string.setup_probe_checking) : getString(R.string.setup_action_connect));
    }

    private void tip(String text, boolean ok, boolean show) {
        tvProbe.setVisibility(show ? View.VISIBLE : View.GONE);
        tvProbe.setText(text);
        tvProbe.setTextColor(ok ? Color.parseColor("#12B76A") : Color.parseColor("#E5484D"));
        tvProbe.setCompoundDrawablesRelativeWithIntrinsicBounds(
                ok ? R.drawable.ic_check : R.drawable.ic_info, 0, 0, 0);
        tvProbe.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(
                ok ? Color.parseColor("#12B76A") : Color.parseColor("#E5484D")));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SCAN && resultCode == RESULT_OK && data != null) {
            String text = data.getStringExtra(ScanActivity.EXTRA_RESULT);
            if (!TextUtils.isEmpty(text)) {
                String url = normalize(text);
                if (url != null) {
                    etServer.setText(url);
                    etServer.setSelection(url.length());
                    tip(getString(R.string.setup_probe_ok), true, true);
                }
            }
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}