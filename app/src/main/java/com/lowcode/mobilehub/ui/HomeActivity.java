package com.lowcode.mobilehub.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;

import com.lowcode.mobilehub.R;
import com.lowcode.mobilehub.data.ConnectionStore;
import com.lowcode.mobilehub.model.Connection;
import com.lowcode.mobilehub.net.ConnectionProber;
import com.lowcode.mobilehub.util.FeatureGate;
import com.lowcode.mobilehub.util.Prefs;
import com.lowcode.mobilehub.util.UiUtil;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 首页：局域网内已添加的系统列表。点一个进一个，不再有单一服务器地址的概念。
 * 「扫描局域网」是隐藏入口：在标题上连续点 6 下才出现，本次运行有效。
 */
public class HomeActivity extends AppCompatActivity {

    private static final int UNLOCK_TAPS = 6;
    private static final long TAP_GAP_MS = 1500L;

    private LinearLayout header;
    private LinearLayout listContainer;
    private View emptyView;
    private TextView tvCount;
    private TextView tvScanHint;
    private View btnScanLan;

    /** 正在探测的连接 id，用于显示「检测中」。 */
    private final Set<String> probing = new HashSet<>();

    private int tapCount;
    private long lastTapAt;
    /** 本次冷启动只做一次更新检查。 */
    private boolean launchChecked;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiUtil.immersive(this, true);
        setContentView(R.layout.activity_home);

        header = findViewById(R.id.ll_header);
        listContainer = findViewById(R.id.list_container);
        emptyView = findViewById(R.id.empty_view);
        tvCount = findViewById(R.id.tv_count);
        tvScanHint = findViewById(R.id.btn_scan_hint);
        btnScanLan = findViewById(R.id.btn_scan_lan);

        header.setPadding(UiUtil.dp(this, 18), UiUtil.statusBarHeight(this) + UiUtil.dp(this, 12),
                UiUtil.dp(this, 18), UiUtil.dp(this, 10));

        findViewById(R.id.btn_add).setOnClickListener(v -> openAdd(null));
        findViewById(R.id.btn_add_bottom).setOnClickListener(v -> openAdd(null));
        btnScanLan.setOnClickListener(v -> openScan());
        tvScanHint.setOnClickListener(v -> openScan());
        findViewById(R.id.btn_settings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        findViewById(R.id.hd_title).setOnClickListener(v -> onTitleTap());

        applyGate();
    }

    // ---------------- 隐藏入口 ----------------

    /** 连续点标题 6 次解锁扫描；间隔超过 1.5 秒重新计数。 */
    private void onTitleTap() {
        long now = System.currentTimeMillis();
        if (now - lastTapAt > TAP_GAP_MS) {
            tapCount = 0;
        }
        lastTapAt = now;
        tapCount++;

        if (tapCount >= UNLOCK_TAPS) {
            tapCount = 0;
            if (!FeatureGate.isScanUnlocked()) {
                FeatureGate.unlockScan();
                applyGate();
                UiUtil.toast(this, "已开启局域网扫描（本次运行有效）");
            }
        }
    }

    private void applyGate() {
        boolean unlocked = FeatureGate.isScanUnlocked();
        btnScanLan.setVisibility(unlocked ? View.VISIBLE : View.GONE);
        if (!unlocked) {
            tvScanHint.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        probeAll();
        if (!launchChecked) {
            launchChecked = true;
            com.lowcode.mobilehub.net.UpdateChecker.checkOnLaunch(this);
        }
    }

    // ---------------- 渲染 ----------------

    private void render() {
        List<Connection> items = ConnectionStore.all();
        listContainer.removeAllViews();

        boolean empty = items.isEmpty();
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        tvScanHint.setVisibility((empty && FeatureGate.isScanUnlocked()) ? View.VISIBLE : View.GONE);
        tvCount.setText(empty
                ? getString(R.string.home_count_empty)
                : getString(R.string.home_count, items.size()));

        LayoutInflater inflater = LayoutInflater.from(this);
        for (Connection c : items) {
            View row = inflater.inflate(R.layout.item_connection, listContainer, false);
            bindRow(row, c);
            listContainer.addView(row);
        }
    }

    private void bindRow(View row, final Connection c) {
        TextView tvAvatar = row.findViewById(R.id.tv_avatar);
        TextView tvName = row.findViewById(R.id.tv_name);
        TextView tvUrl = row.findViewById(R.id.tv_url);
        TextView tvStatus = row.findViewById(R.id.tv_status);
        View dot = row.findViewById(R.id.v_status);
        ImageButton more = row.findViewById(R.id.btn_item_more);

        tvAvatar.setText(c.initial());
        tvName.setText(TextUtils.isEmpty(c.name) ? c.host() : c.name);
        tvUrl.setText(c.url);

        if (probing.contains(c.id)) {
            dot.setBackgroundResource(R.drawable.bg_dot_unknown);
            tvStatus.setText("检测中");
            tvStatus.setTextColor(getColor(R.color.ink_tertiary));
        } else if (c.status == 1) {
            dot.setBackgroundResource(R.drawable.bg_dot_online);
            tvStatus.setText("在线");
            tvStatus.setTextColor(getColor(R.color.success));
        } else if (c.status == 2) {
            dot.setBackgroundResource(R.drawable.bg_dot_offline);
            tvStatus.setText("离线");
            tvStatus.setTextColor(getColor(R.color.ink_tertiary));
        } else {
            dot.setBackgroundResource(R.drawable.bg_dot_unknown);
            tvStatus.setText("");
        }

        row.setOnClickListener(v -> openConnection(c));
        more.setOnClickListener(v -> showRowMenu(v, c));
    }

    /** 进页面时并发探测一遍，状态点由灰变绿/灰。 */
    private void probeAll() {
        List<Connection> items = ConnectionStore.all();
        if (items.isEmpty()) return;

        probing.clear();
        for (Connection c : items) {
            probing.add(c.id);
        }
        render();

        ConnectionProber.probeAll(items, (id, online) -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            probing.remove(id);
            Connection c = ConnectionStore.get(id);
            if (c != null) {
                c.status = online ? 1 : 2;
                ConnectionStore.upsert(c);
            }
            render();
        }));
    }

    // ---------------- 交互 ----------------

    private void showRowMenu(View anchor, final Connection c) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 1, R.string.conn_menu_edit);
        menu.getMenu().add(0, 2, 2, R.string.conn_menu_delete);
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                openAdd(c);
                return true;
            }
            if (item.getItemId() == 2) {
                confirmDelete(c);
                return true;
            }
            return false;
        });
        menu.show();
    }

    private void confirmDelete(final Connection c) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.conn_delete_title)
                .setMessage(getString(R.string.conn_delete_msg,
                        TextUtils.isEmpty(c.name) ? c.host() : c.name))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.conn_menu_delete, (d, w) -> {
                    ConnectionStore.remove(c.id);
                    UiUtil.toast(this, getString(R.string.conn_deleted));
                    render();
                })
                .show();
    }

    private void openConnection(Connection c) {
        c.lastUsedAt = System.currentTimeMillis();
        ConnectionStore.upsert(c);
        ConnectionStore.setCurrentId(c.id);
        Prefs.setServer(c.url);
        Prefs.setLastPath("");

        Intent i = new Intent(this, MainActivity.class);
        i.putExtra(MainActivity.EXTRA_CONNECTION_ID, c.id);
        startActivity(i);
    }

    private void openAdd(@Nullable Connection editing) {
        Intent i = new Intent(this, AddConnectionActivity.class);
        if (editing != null) {
            i.putExtra(AddConnectionActivity.EXTRA_ID, editing.id);
        }
        startActivity(i);
    }

    private void openScan() {
        startActivity(new Intent(this, LanScanActivity.class));
    }
}