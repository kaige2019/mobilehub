package com.lowcode.mobilehub.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.lowcode.mobilehub.R;
import com.lowcode.mobilehub.data.ConnectionStore;
import com.lowcode.mobilehub.model.Connection;
import com.lowcode.mobilehub.util.FeatureGate;
import com.lowcode.mobilehub.util.Prefs;
import com.lowcode.mobilehub.util.UiUtil;

import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 添加 / 编辑一个系统连接。
 */
public class AddConnectionActivity extends AppCompatActivity {

    public static final String EXTRA_ID = "connection_id";

    private EditText etName;
    private EditText etUrl;
    private TextView tvProbe;
    private MaterialButton btnSave;

    private Connection editing;
    private volatile int probeToken;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiUtil.immersive(this, true);
        setContentView(R.layout.activity_add_connection);

        View header = findViewById(R.id.ll_header);
        header.setPadding(0, UiUtil.statusBarHeight(this), 0, 0);

        etName = findViewById(R.id.et_name);
        etUrl = findViewById(R.id.et_url);
        tvProbe = findViewById(R.id.tv_probe);
        btnSave = findViewById(R.id.btn_save);
        TextView tvTitle = findViewById(R.id.tv_title);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        View scanEntry = findViewById(R.id.btn_scan_lan);
        // 扫描是隐藏功能，首页连点 6 下解锁后才在这里显示
        scanEntry.setVisibility(FeatureGate.isScanUnlocked() ? View.VISIBLE : View.GONE);
        scanEntry.setOnClickListener(v -> {
            startActivity(new Intent(this, LanScanActivity.class));
            finish();
        });
        btnSave.setOnClickListener(v -> save());

        String id = getIntent().getStringExtra(EXTRA_ID);
        if (!TextUtils.isEmpty(id)) {
            editing = ConnectionStore.get(id);
        }
        if (editing != null) {
            tvTitle.setText(R.string.add_title_edit);
            btnSave.setText(R.string.add_save);
            etName.setText(editing.name);
            etUrl.setText(editing.url);
            etUrl.setSelection(etUrl.getText().length());
            probe(editing.url);
        } else {
            tvTitle.setText(R.string.add_title);
        }

        FloatingMenuHelper.attach(this, new FloatingMenuHelper.Options(),
                new FloatingMenuHelper.Actions(this) {
                });
    }

    private void save() {
        String name = etName.getText().toString().trim();
        String rawUrl = etUrl.getText().toString().trim();

        if (TextUtils.isEmpty(name)) {
            etName.requestFocus();
            UiUtil.toast(this, getString(R.string.add_error_name));
            return;
        }
        String url = normalize(rawUrl);
        if (TextUtils.isEmpty(url) || !isValid(url)) {
            etUrl.requestFocus();
            UiUtil.toast(this, getString(R.string.add_error_url));
            return;
        }

        Connection target = editing != null ? editing : new Connection();
        for (Connection c : ConnectionStore.all()) {
            if (c.url.equalsIgnoreCase(url) && !c.id.equals(target.id)) {
                UiUtil.toast(this, getString(R.string.add_duplicate));
                return;
            }
        }

        target.name = name;
        target.url = url;
        target.lastUsedAt = System.currentTimeMillis();
        ConnectionStore.upsert(target);
        ConnectionStore.setCurrentId(target.id);
        Prefs.setServer(url);
        Prefs.setLastPath("");

        Intent i = new Intent(this, MainActivity.class);
        i.putExtra(MainActivity.EXTRA_CONNECTION_ID, target.id);
        startActivity(i);
        finish();
    }

    /** 只写 IP:端口 时补 http://，并去掉末尾斜杠。 */
    private String normalize(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        String s = raw.trim();
        if (!s.contains("://")) {
            s = "http://" + s;
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    private boolean isValid(String url) {
        try {
            java.net.URI u = java.net.URI.create(url);
            String host = u.getHost();
            return !TextUtils.isEmpty(host);
        } catch (Exception e) {
            return false;
        }
    }

    /** 轻量连通性探测：GET 首页只取响应码，2 秒超时，用于即时反馈。 */
    private void probe(final String url) {
        final int token = ++probeToken;
        tvProbe.setVisibility(View.VISIBLE);
        tvProbe.setTextColor(getColor(R.color.ink_tertiary));
        tvProbe.setText(getString(R.string.add_probe_checking));

        new Thread(() -> {
            boolean ok = false;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(url).openConnection();
                // 内网 HTTPS 多为自签证书，探测放宽校验（与首页状态探测保持一致），
                // 否则「能打开」的地址会被误报为连不上。
                if (conn instanceof javax.net.ssl.HttpsURLConnection) {
                    javax.net.ssl.HttpsURLConnection h = (javax.net.ssl.HttpsURLConnection) conn;
                    h.setSSLSocketFactory(trustAllContext().getSocketFactory());
                    h.setHostnameVerifier((hostname, session) -> true);
                }
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(2000);
                conn.setReadTimeout(2000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("User-Agent", "MobileHub-Probe");
                conn.setRequestProperty("Range", "bytes=0-0");
                int code = conn.getResponseCode();
                ok = code > 0;
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
            final boolean result = ok;
            runOnUiThread(() -> {
                if (token != probeToken || isFinishing()) return;
                tvProbe.setTextColor(getColor(result ? R.color.success : R.color.danger));
                tvProbe.setText(getString(result ? R.string.add_probe_ok : R.string.add_probe_fail));
            });
        }, "conn-probe").start();
    }

    /** 信任任意证书，仅用于「能不能连上」的探测，不参与任何业务数据请求。 */
    private static javax.net.ssl.SSLContext trustAllContext() throws Exception {
        javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
        ctx.init(null, new javax.net.ssl.TrustManager[]{new javax.net.ssl.X509TrustManager() {
            @Override
            public void checkClientTrusted(java.security.cert.X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkServerTrusted(java.security.cert.X509Certificate[] chain, String authType) {
            }

            @Override
            public java.security.cert.X509Certificate[] getAcceptedIssuers() {
                return new java.security.cert.X509Certificate[0];
            }
        }}, new java.security.SecureRandom());
        return ctx;
    }
}