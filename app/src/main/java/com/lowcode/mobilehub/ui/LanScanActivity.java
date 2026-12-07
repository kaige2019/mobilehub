package com.lowcode.mobilehub.ui;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.lowcode.mobilehub.R;
import com.lowcode.mobilehub.data.ConnectionStore;
import com.lowcode.mobilehub.model.Connection;
import com.lowcode.mobilehub.net.LanScanner;
import com.lowcode.mobilehub.util.UiUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 局域网扫描：自动发现同网段内跑着 Web 服务的主机，一键加入连接列表。
 */
public class LanScanActivity extends AppCompatActivity {

    private TextView tvStatus;
    private ProgressBar progress;
    private LinearLayout listContainer;
    private View emptyView;
    private MaterialButton btnAddAll;

    private final List<LanScanner.Found> found = new ArrayList<>();
    private final List<String> addedUrls = new ArrayList<>();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiUtil.immersive(this, true);
        setContentView(R.layout.activity_lan_scan);

        View header = findViewById(R.id.ll_header);
        header.setPadding(0, UiUtil.statusBarHeight(this), 0, 0);

        tvStatus = findViewById(R.id.tv_status);
        progress = findViewById(R.id.progress);
        listContainer = findViewById(R.id.list_container);
        emptyView = findViewById(R.id.empty_view);
        btnAddAll = findViewById(R.id.btn_add_all);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_rescan).setOnClickListener(v -> startScan());
        btnAddAll.setOnClickListener(v -> addAll());

        startScan();
    }

    private void startScan() {
        String ip = LanScanner.localIpv4(this);
        if (TextUtils.isEmpty(ip) || LanScanner.subnetOf(ip) == null) {
            UiUtil.toast(this, getString(R.string.scan_lan_no_wifi));
            finish();
            return;
        }

        found.clear();
        addedUrls.clear();
        listContainer.removeAllViews();
        emptyView.setVisibility(View.GONE);
        progress.setProgress(0);

        final String subnet = LanScanner.subnetOf(ip) + ".x";
        tvStatus.setText(getString(R.string.scan_lan_starting));

        LanScanner.scan(this, new LanScanner.Listener() {
            @Override
            public void onProgress(final int done, final int total) {
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    progress.setProgress((int) (done * 100L / total));
                    tvStatus.setText(getString(R.string.scan_lan_scanning, subnet, done, total));
                });
            }

            @Override
            public void onFound(final LanScanner.Found f) {
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    found.add(f);
                    addRow(f);
                });
            }

            @Override
            public void onFinished(final List<LanScanner.Found> all) {
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    progress.setProgress(100);
                    tvStatus.setText(getString(R.string.scan_lan_done, all.size()));
                    emptyView.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
                    btnAddAll.setEnabled(!all.isEmpty());
                });
            }
        });
    }

    private void addRow(final LanScanner.Found f) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_lan_found, listContainer, false);
        TextView tvHost = row.findViewById(R.id.tv_host);
        TextView tvScheme = row.findViewById(R.id.tv_scheme);
        final MaterialButton btn = row.findViewById(R.id.btn_add_one);

        // 有网页标题就用标题当名字，没有就退回 IP:端口
        tvHost.setText(f.displayName());
        tvScheme.setText(TextUtils.isEmpty(f.title) ? f.url() : f.url() + " · " + f.label());

        if (ConnectionStore.exists(f.url())) {
            markAdded(btn);
        }

        btn.setOnClickListener(v -> {
            if (!TextUtils.isEmpty(f.title)) {
                if (addOne(f, f.title)) {
                    markAdded(btn);
                    UiUtil.toast(this, getString(R.string.scan_lan_added_one, f.title));
                }
                return;
            }
            promptName(f, btn);
        });
        listContainer.addView(row);
    }

    /** 没识别到名称时，让用户先起个名字再添加。 */
    private void promptName(final LanScanner.Found f, final MaterialButton btn) {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setText(f.label());
        et.setSelection(et.getText().length());
        et.setHint(R.string.add_name_hint);

        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        int pad = UiUtil.dp(this, 20);
        box.setPadding(pad, UiUtil.dp(this, 8), pad, 0);
        box.addView(et, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));

        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.scan_lan_name_title)
                .setMessage(R.string.scan_lan_name_tip)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.scan_lan_add, (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (TextUtils.isEmpty(name)) name = f.label();
                    if (addOne(f, name)) {
                        markAdded(btn);
                        UiUtil.toast(this, getString(R.string.scan_lan_added_one, name));
                    }
                })
                .show();
    }

    private void markAdded(MaterialButton btn) {
        btn.setEnabled(false);
        btn.setText(R.string.scan_lan_added);
        btn.setBackgroundTintList(getColorStateList(R.color.line));
        btn.setTextColor(getColor(R.color.ink_tertiary));
    }

    private boolean addOne(LanScanner.Found f, String name) {
        String url = f.url();
        if (ConnectionStore.exists(url) || addedUrls.contains(url)) return false;
        Connection c = new Connection(name, url);
        c.lastUsedAt = System.currentTimeMillis();
        ConnectionStore.upsert(c);
        addedUrls.add(url);
        return true;
    }

    private void addAll() {
        int n = 0;
        for (LanScanner.Found f : found) {
            if (addOne(f, f.displayName())) n++;
        }
        if (n == 0) {
            UiUtil.toast(this, getString(R.string.add_duplicate));
        } else {
            UiUtil.toast(this, "已添加 " + n + " 个系统");
        }
        // 重新渲染一次勾选状态
        listContainer.removeAllViews();
        for (LanScanner.Found f : found) {
            addRow(f);
        }
    }

    @Override
    protected void onDestroy() {
        LanScanner.cancel();
        super.onDestroy();
    }
}