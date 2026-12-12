package com.lowcode.mobilehub.ui;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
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

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 首页：局域网内已添加的系统列表。点一个进一个，不再有单一服务器地址的概念。
 * 「扫描局域网」是隐藏入口：在标题上连续点 6 下才出现，本次运行有效。
 *
 * 屏幕适配：手机单列，平板 / 触摸一体机按可用宽度自动排 2~3 列；旋转屏幕不重建 Activity，
 * 只重排列表并保留滚动位置与探测状态。
 */
public class HomeActivity extends AppCompatActivity {

    private static final int UNLOCK_TAPS = 6;
    private static final long TAP_GAP_MS = 1500L;
    /** 单屏最多排几列，再多每列会窄到不好点。 */
    private static final int MAX_COLUMNS = 3;

    private LinearLayout header;
    private LinearLayout listContainer;
    private ScrollView scroll;
    private View emptyView;
    private TextView tvCount;
    private TextView tvScanHint;
    private View btnScanLan;
    private View btnCarousel;
    private View bottomBar;

    /** 正在探测的连接 id，用于显示「检测中」。 */
    private final Set<String> probing = new HashSet<>();
    /** 本轮探测结果（内存），全部探完再一次性落盘，避免每来一个结果就重写整份配置。 */
    private final Map<String, Boolean> lastProbe = new HashMap<>();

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
        scroll = findViewById(R.id.scroll);
        emptyView = findViewById(R.id.empty_view);
        tvCount = findViewById(R.id.tv_count);
        tvScanHint = findViewById(R.id.btn_scan_hint);
        btnScanLan = findViewById(R.id.btn_scan_lan);
        btnCarousel = findViewById(R.id.btn_carousel);
        bottomBar = findViewById(R.id.home_bottom_bar);

        applyInsets();

        findViewById(R.id.btn_add).setOnClickListener(v -> openAdd(null));
        findViewById(R.id.btn_add_bottom).setOnClickListener(v -> openAdd(null));
        btnScanLan.setOnClickListener(v -> openScan());
        btnCarousel.setOnClickListener(v -> openCarousel());
        tvScanHint.setOnClickListener(v -> openScan());
        findViewById(R.id.btn_settings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        findViewById(R.id.hd_title).setOnClickListener(v -> onTitleTap());

        applyGate();

        FloatingMenuHelper.Options fabOpts = new FloatingMenuHelper.Options();
        fabOpts.showHome = false;
        fabOpts.showSettings = false;
        FloatingMenuHelper.attach(this, fabOpts, new FloatingMenuHelper.Actions(this) {
        });
    }

    /** 状态栏 / 导航栏高度随横竖屏变化，每次配置变化都要重算。 */
    private void applyInsets() {
        int padH = getResources().getDimensionPixelSize(R.dimen.home_padding_h);
        header.setPadding(padH, UiUtil.statusBarHeight(this) + UiUtil.dp(this, 12), padH, UiUtil.dp(this, 10));
        // 底部按钮栏避开设备系统导航栏，防止被压住
        int navPad = UiUtil.dp(this, 14) + UiUtil.navBarHeight(this);
        bottomBar.setPadding(padH, UiUtil.dp(this, 10), padH, navPad);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyInsets();
        int savedY = scroll.getScrollY();
        render();
        scroll.post(() -> scroll.scrollTo(0, savedY));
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
                // 列表为空时要立刻把「去扫描局域网」的提示显示出来
                render();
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

    // ---------------- 列数计算 ----------------

    /**
     * 按可用宽度决定列数：手机竖屏 1 列；平板竖屏 2 列；平板横屏 / 一体机 2~3 列。
     * 用 values-sw600dp 的 dimens 时，一体机上单列最小宽度会自动放大，列数随之减少。
     */
    private int columns() {
        int widthDp = getResources().getConfiguration().screenWidthDp;
        float density = getResources().getDisplayMetrics().density;
        int padDp = Math.round(getResources().getDimension(R.dimen.home_list_padding_h) / density);
        int minColDp = Math.round(getResources().getDimension(R.dimen.conn_column_min_width) / density);
        int gapDp = Math.round(getResources().getDimension(R.dimen.conn_card_gap) / density);
        int available = widthDp - padDp * 2;
        int cols = (available + gapDp) / (minColDp + gapDp);
        return Math.max(1, Math.min(cols, MAX_COLUMNS));
    }

    // ---------------- 渲染 ----------------

    private void render() {
        List<Connection> items = ConnectionStore.all();
        listContainer.removeAllViews();

        boolean empty = items.isEmpty();
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        // 轮播是可选功能：需用户在设置里主动开启，且至少 2 个系统、屏幕足够大（手机不显示）
        btnCarousel.setVisibility(shouldShowCarousel(items.size()) ? View.VISIBLE : View.GONE);
        tvScanHint.setVisibility((empty && FeatureGate.isScanUnlocked()) ? View.VISIBLE : View.GONE);
        tvCount.setText(empty
                ? getString(R.string.home_count_empty)
                : getString(R.string.home_count, items.size()));

        if (items.isEmpty()) return;

        LayoutInflater inflater = LayoutInflater.from(this);
        int cols = columns();
        if (cols <= 1) {
            for (Connection c : items) {
                View row = inflater.inflate(R.layout.item_connection, listContainer, false);
                bindRow(row, c);
                listContainer.addView(row);
            }
            return;
        }

        int gap = getResources().getDimensionPixelSize(R.dimen.conn_card_gap);
        LinearLayout rowBox = null;
        for (int i = 0; i < items.size(); i++) {
            int col = i % cols;
            if (col == 0) {
                rowBox = new LinearLayout(this);
                rowBox.setOrientation(LinearLayout.HORIZONTAL);
                rowBox.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                listContainer.addView(rowBox);
            }
            View card = inflater.inflate(R.layout.item_connection, rowBox, false);
            bindRow(card, items.get(i));
            card.setLayoutParams(cellParams(col, cols, gap));
            rowBox.addView(card);
        }

        // 末行不足一列时补占位，避免最后一张卡片被拉宽
        int remainder = items.size() % cols;
        if (rowBox != null && remainder != 0) {
            for (int k = remainder; k < cols; k++) {
                View spacer = new View(this);
                spacer.setLayoutParams(cellParams(k, cols, gap));
                rowBox.addView(spacer);
            }
        }
    }

    private LinearLayout.LayoutParams cellParams(int col, int cols, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.bottomMargin = gap;
        lp.setMarginStart(col == 0 ? 0 : gap / 2);
        lp.setMarginEnd(col == cols - 1 ? 0 : gap / 2);
        return lp;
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

        Boolean online = lastProbe.get(c.id);
        int status = c.status;
        if (online != null) status = online ? 1 : 2;

        if (probing.contains(c.id)) {
            dot.setBackgroundResource(R.drawable.bg_dot_unknown);
            tvStatus.setText("检测中");
            tvStatus.setTextColor(getColor(R.color.ink_tertiary));
        } else if (status == 1) {
            dot.setBackgroundResource(R.drawable.bg_dot_online);
            tvStatus.setText("在线");
            tvStatus.setTextColor(getColor(R.color.success));
        } else if (status == 2) {
            dot.setBackgroundResource(R.drawable.bg_dot_offline);
            tvStatus.setText("离线");
            tvStatus.setTextColor(getColor(R.color.ink_tertiary));
        } else {
            dot.setBackgroundResource(R.drawable.bg_dot_unknown);
            tvStatus.setText("");
        }

        row.setOnClickListener(v -> openConnection(c));
        // 触摸屏上长按卡片比点小按钮更好按，两种方式都保留
        row.setOnLongClickListener(v -> {
            showRowMenu(more, c);
            return true;
        });
        more.setOnClickListener(v -> showRowMenu(v, c));
    }

    /** 进页面时并发探测一遍，状态点由灰变绿/灰。 */
    private void probeAll() {
        final List<Connection> items = ConnectionStore.all();
        if (items.isEmpty()) return;

        probing.clear();
        lastProbe.clear();
        for (Connection c : items) {
            probing.add(c.id);
        }
        render();

        ConnectionProber.probeAll(items, (id, online) -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            lastProbe.put(id, online);
            probing.remove(id);
            render();
        }), () -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            // 全部探测结束，只写一次配置
            List<Connection> latest = ConnectionStore.all();
            for (Connection c : latest) {
                Boolean online = lastProbe.get(c.id);
                if (online != null) c.status = online ? 1 : 2;
            }
            ConnectionStore.saveAll(latest);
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

    /** 进入看板轮播：按列表顺序循环播放，默认 10 秒一屏。 */
    /** 轮播入口显示条件：开关打开 + 至少 2 个系统 + 非手机屏（最短边 ≥ 600dp）。 */
    private boolean shouldShowCarousel(int count) {
        if (!Prefs.isShowCarousel()) return false;
        if (count < 2) return false;
        return getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    private void openCarousel() {
        if (ConnectionStore.all().size() < 2) {
            UiUtil.toast(this, getString(R.string.carousel_none));
            return;
        }
        startActivity(new Intent(this, CarouselActivity.class));
    }
}