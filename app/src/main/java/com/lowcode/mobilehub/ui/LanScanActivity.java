package com.lowcode.mobilehub.ui;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.lowcode.mobilehub.R;
import com.lowcode.mobilehub.data.ConnectionStore;
import com.lowcode.mobilehub.model.Connection;
import com.lowcode.mobilehub.net.LanScanner;
import com.lowcode.mobilehub.util.Prefs;
import com.lowcode.mobilehub.util.UiUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 局域网扫描：可勾选多个网段，自动发现跑着 Web 服务的主机，一键加入连接列表。
 */
public class LanScanActivity extends AppCompatActivity {

    /** 网段选项。本机网段自动补进来，不写入用户配置。 */
    private static class Net {
        final String prefix;
        final boolean local;

        Net(String prefix, boolean local) {
            this.prefix = prefix;
            this.local = local;
        }
    }

    private TextView tvStatus;
    private ProgressBar progress;
    private LinearLayout listContainer;
    private View emptyView;
    private MaterialButton btnAddAll;
    private LinearLayout subnetContainer;
    private LinearLayout portContainer;

    private final List<Net> nets = new ArrayList<>();
    private final List<LanScanner.Found> found = new ArrayList<>();
    private final List<String> addedUrls = new ArrayList<>();
    /** 本次页面内的扫描序号，用于丢弃上一轮扫描迟到的回调。 */
    private int scanSeq = 0;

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
        subnetContainer = findViewById(R.id.subnet_container);
        portContainer = findViewById(R.id.port_container);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_rescan).setOnClickListener(v -> startScan());
        findViewById(R.id.btn_selfcheck).setOnClickListener(v -> selfCheck());
        btnAddAll.setOnClickListener(v -> addAll());

        loadNets();
        renderSubnets();
        renderPorts();
        startScan();

        FloatingMenuHelper.attach(this, new FloatingMenuHelper.Options(),
                new FloatingMenuHelper.Actions(this) {
                });
    }

    // ---------------- 网段选择 ----------------

    private void loadNets() {
        nets.clear();
        String local = LanScanner.subnetOf(LanScanner.localIpv4(this));
        if (!TextUtils.isEmpty(local)) {
            nets.add(new Net(local, true));
        }
        for (String p : Prefs.getScanSubnets()) {
            if (TextUtils.isEmpty(local) || !p.equals(local)) {
                nets.add(new Net(p, false));
            }
        }
    }

    private void renderSubnets() {
        subnetContainer.removeAllViews();
        int gap = UiUtil.dp(this, 8);
        for (final Net net : nets) {
            View chip = buildChip(net);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = gap;
            subnetContainer.addView(chip, lp);
        }
        subnetContainer.addView(buildAddChip(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private View buildChip(final Net net) {
        final TextView tv = new TextView(this);
        String label = net.local
                ? getString(R.string.scan_lan_subnet_local, LanScanner.prettySubnet(net.prefix))
                : LanScanner.prettySubnet(net.prefix);
        tv.setText(label);
        tv.setTextSize(12.5f);
        tv.setPadding(UiUtil.dp(this, 12), UiUtil.dp(this, 7),
                UiUtil.dp(this, 12), UiUtil.dp(this, 7));
        tv.setBackgroundResource(R.drawable.bg_subnet_chip);
        tv.setSelected(Prefs.isSubnetSelected(net.prefix));
        tv.setTextColor(tv.isSelected() ? getColor(R.color.brand) : getColor(R.color.ink_secondary));

        tv.setOnClickListener(v -> {
            boolean on = !tv.isSelected();
            tv.setSelected(on);
            tv.setTextColor(on ? getColor(R.color.brand) : getColor(R.color.ink_secondary));
            // 本机网段也要记住勾选状态，否则取消勾选后仍会被扫
            Prefs.setSubnetSelected(net.prefix, on);
        });

        if (!net.local) {
            tv.setOnLongClickListener(v -> {
                confirmRemove(net);
                return true;
            });
        }
        return tv;
    }

    private View buildAddChip() {
        TextView tv = new TextView(this);
        tv.setText(R.string.scan_lan_subnet_add);
        tv.setTextSize(12.5f);
        tv.setTextColor(getColor(R.color.ink_secondary));
        tv.setPadding(UiUtil.dp(this, 12), UiUtil.dp(this, 7),
                UiUtil.dp(this, 12), UiUtil.dp(this, 7));
        tv.setBackgroundResource(R.drawable.bg_subnet_chip);
        tv.setOnClickListener(v -> promptAddSubnet());
        return tv;
    }

    /** 添加自定义网段：192.168.70.0 / 192.168.70 / 192.168.70.x 都可以。 */
    private void promptAddSubnet() {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setHint("192.168.70.0");
        et.setTextColor(getColor(R.color.ink));

        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        int pad = UiUtil.dp(this, 20);
        box.setPadding(pad, UiUtil.dp(this, 8), pad, 0);
        box.addView(et, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle(R.string.scan_lan_subnet_add_title)
                .setMessage(R.string.scan_lan_subnet_add_tip)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String raw = et.getText().toString();
                    String prefix = LanScanner.normalizePrefix(raw);
                    if (prefix == null) {
                        UiUtil.toast(this, getString(R.string.scan_lan_subnet_bad));
                        return;
                    }
                    for (Net n : nets) {
                        if (n.prefix.equals(prefix)) {
                            UiUtil.toast(this, getString(R.string.scan_lan_subnet_exists));
                            return;
                        }
                    }
                    List<String> saved = Prefs.getScanSubnets();
                    if (!saved.contains(prefix)) {
                        saved.add(prefix);
                        Prefs.setScanSubnets(saved);
                    }
                    Prefs.setSubnetSelected(prefix, true);
                    nets.add(new Net(prefix, false));
                    renderSubnets();
                    UiUtil.toast(this, getString(R.string.scan_lan_subnet_added,
                            LanScanner.prettySubnet(prefix)));
                })
                .show();
    }

    private void confirmRemove(final Net net) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.scan_lan_subnet_remove_title)
                .setMessage(getString(R.string.scan_lan_subnet_remove_msg,
                        LanScanner.prettySubnet(net.prefix)))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    List<String> saved = Prefs.getScanSubnets();
                    saved.remove(net.prefix);
                    Prefs.setScanSubnets(saved);
                    nets.remove(net);
                    renderSubnets();
                    UiUtil.toast(this, getString(R.string.scan_lan_subnet_removed,
                            LanScanner.prettySubnet(net.prefix)));
                })
                .show();
    }

    private List<String> selectedPrefixes() {
        List<String> out = new ArrayList<>();
        for (Net n : nets) {
            if (Prefs.isSubnetSelected(n.prefix)) out.add(n.prefix);
        }
        return out;
    }

    // ---------------- 端口选择 ----------------

    private void renderPorts() {
        portContainer.removeAllViews();
        int gap = UiUtil.dp(this, 8);

        TextView label = new TextView(this);
        label.setText(R.string.scan_lan_ports_label);
        label.setTextSize(12.5f);
        label.setTextColor(getColor(R.color.ink_secondary));
        label.setPadding(0, UiUtil.dp(this, 7), gap, UiUtil.dp(this, 7));
        portContainer.addView(label);

        for (final Integer port : Prefs.getScanPorts()) {
            View chip = buildPortChip(port);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = gap;
            portContainer.addView(chip, lp);
        }
        portContainer.addView(buildAddPortChip(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private View buildPortChip(final int port) {
        TextView tv = new TextView(this);
        tv.setText(String.valueOf(port));
        tv.setTextSize(12.5f);
        tv.setTextColor(getColor(R.color.ink_secondary));
        tv.setPadding(UiUtil.dp(this, 12), UiUtil.dp(this, 7),
                UiUtil.dp(this, 12), UiUtil.dp(this, 7));
        tv.setBackgroundResource(R.drawable.bg_subnet_chip);
        tv.setOnClickListener(v -> {
            List<Integer> ports = Prefs.getScanPorts();
            if (ports.size() <= 1) {
                UiUtil.toast(this, getString(R.string.scan_lan_port_need_one));
                return;
            }
            ports.remove(Integer.valueOf(port));
            Prefs.setScanPorts(ports);
            renderPorts();
            UiUtil.toast(this, getString(R.string.scan_lan_port_removed, port));
        });
        return tv;
    }

    private View buildAddPortChip() {
        TextView tv = new TextView(this);
        tv.setText(R.string.scan_lan_port_add);
        tv.setTextSize(12.5f);
        tv.setTextColor(getColor(R.color.ink_secondary));
        tv.setPadding(UiUtil.dp(this, 12), UiUtil.dp(this, 7),
                UiUtil.dp(this, 12), UiUtil.dp(this, 7));
        tv.setBackgroundResource(R.drawable.bg_subnet_chip);
        tv.setOnClickListener(v -> promptAddPort());
        return tv;
    }

    private void promptAddPort() {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        et.setHint("8899");
        et.setTextColor(getColor(R.color.ink));

        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        int pad = UiUtil.dp(this, 20);
        box.setPadding(pad, UiUtil.dp(this, 8), pad, 0);
        box.addView(et, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle(R.string.scan_lan_port_add_title)
                .setMessage(R.string.scan_lan_port_add_tip)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    int port;
                    try {
                        port = Integer.parseInt(et.getText().toString().trim());
                    } catch (Exception e) {
                        UiUtil.toast(this, getString(R.string.scan_lan_port_bad));
                        return;
                    }
                    if (port < 1 || port > 65535) {
                        UiUtil.toast(this, getString(R.string.scan_lan_port_bad));
                        return;
                    }
                    List<Integer> ports = Prefs.getScanPorts();
                    if (ports.contains(port)) {
                        UiUtil.toast(this, getString(R.string.scan_lan_port_exists));
                        return;
                    }
                    ports.add(port);
                    Prefs.setScanPorts(ports);
                    renderPorts();
                    UiUtil.toast(this, getString(R.string.scan_lan_port_added, port));
                })
                .show();
    }

    // ---------------- 单点自检 ----------------

    /** 「扫不到某个系统」时用它定位：本机能否连通、端口在不在扫描范围、网段有没有勾选。 */
    private void selfCheck() {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setHint("192.168.1.221:8899");
        et.setText(Prefs.getSelfCheckLast());
        et.setSelection(et.getText().length());
        et.setTextColor(getColor(R.color.ink));

        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        int pad = UiUtil.dp(this, 20);
        box.setPadding(pad, UiUtil.dp(this, 8), pad, 0);
        box.addView(et, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle(R.string.scan_lan_selfcheck_title)
                .setMessage(R.string.scan_lan_selfcheck_tip)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("开始检测", (d, w) -> runSelfCheck(et.getText().toString()))
                .show();
    }

    private void runSelfCheck(String raw) {
        String localIp = LanScanner.localIpv4(this);
        if (TextUtils.isEmpty(localIp)) {
            UiUtil.toast(this, getString(R.string.scan_lan_selfcheck_no_wifi));
            return;
        }

        String s = raw.trim();
        s = s.replace("https://", "").replace("http://", "");
        int slash = s.indexOf('/');
        if (slash > 0) s = s.substring(0, slash);

        String ip = s;
        int port = 80;
        int idx = s.lastIndexOf(':');
        if (idx > 0) {
            ip = s.substring(0, idx).trim();
            try {
                port = Integer.parseInt(s.substring(idx + 1).trim());
            } catch (Exception e) {
                port = -1;
            }
        }
        if (TextUtils.isEmpty(ip) || port < 1 || port > 65535) {
            UiUtil.toast(this, getString(R.string.scan_lan_selfcheck_bad));
            return;
        }
        Prefs.setSelfCheckLast(ip + ":" + port);

        final String targetIp = ip;
        final int targetPort = port;
        final List<String> selected = selectedPrefixes();
        final String targetPrefix = LanScanner.subnetOf(targetIp);

        new Thread(() -> {
            int st = LanScanner.probeStatus(targetIp, targetPort, 6000);
            int code = st == LanScanner.PROBE_OK
                    ? LanScanner.httpStatus(targetIp, targetPort, 6000) : -1;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                showSelfCheckResult(localIp, targetIp, targetPort, targetPrefix, selected, st, code);
            });
        }, "self-check").start();
    }

    private void showSelfCheckResult(String localIp, String ip, int port, String prefix,
                                     List<String> selected, int tcpState, int httpCode) {
        StringBuilder sb = new StringBuilder();
        String localSubnet = LanScanner.subnetOf(localIp);
        sb.append("本机：").append(localIp)
                .append(localSubnet == null ? "" : "（网段 " + LanScanner.prettySubnet(localSubnet) + "）")
                .append("\n目标：").append(ip).append(":").append(port)
                .append(prefix == null ? "" : "（网段 " + LanScanner.prettySubnet(prefix) + "）")
                .append("\n\n");

        switch (tcpState) {
            case LanScanner.PROBE_OK:
                sb.append("端口：可连接 ✔\n");
                sb.append("网页：").append(httpCode > 0
                        ? "HTTP " + httpCode + " ✔"
                        : "没拿到状态码（可能不是 Web 服务，或需换 https）");
                break;
            case LanScanner.PROBE_REFUSED:
                sb.append("端口：被拒绝 ✘\n服务没在该端口监听，或主机防火墙直接拒绝。");
                break;
            case LanScanner.PROBE_TIMEOUT:
                sb.append("端口：连接超时 ✘\n本机到该主机不通（Wi-Fi 客户端隔离、VLAN 不同段、或防火墙丢包）。");
                break;
            case LanScanner.PROBE_UNREACH:
                sb.append("端口：网络不可达 ✘\n本机所在网络到不了这个网段。");
                break;
            default:
                sb.append("端口：探测异常 ✘");
                break;
        }

        // 三条「为什么扫不到」的常见原因，逐条判定
        StringBuilder tips = new StringBuilder();
        if (prefix != null && !selected.contains(prefix)) {
            tips.append("\n\n⚠ 网段未勾选：上方网段条里 ").append(LanScanner.prettySubnet(prefix))
                    .append(" 是灰色，扫描根本不会扫它。点一下变蓝后重新扫描。");
        }
        if (!Prefs.getScanPorts().contains(port)) {
            tips.append("\n\n⚠ 端口不在扫描范围：当前扫描端口是 ")
                    .append(joinPorts(Prefs.getScanPorts()))
                    .append("，点上方「＋ 端口」把 ").append(port).append(" 加上再扫描。");
        } else if (tcpState == LanScanner.PROBE_OK) {
            tips.append("\n\n网络与端口都没问题。若上次仍未扫到，多半是当时用的旧版本（端口列表里没有 ")
                    .append(port).append("），确认当前版本 ≥ 2.5.6 后重新扫描即可。");
        }
        if (tcpState != LanScanner.PROBE_OK) {
            tips.append("\n\n网络层面就不通，扫描当然扫不到；先解决本机到该主机的连通性（换同一网段、放开防火墙/隔离）。");
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.scan_lan_selfcheck_title)
                .setMessage(sb.toString() + tips.toString())
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private String joinPorts(List<Integer> ports) {
        StringBuilder sb = new StringBuilder();
        for (Integer p : ports) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append(p);
        }
        return sb.toString();
    }

    // ---------------- 扫描 ----------------

    private void startScan() {
        String ip = LanScanner.localIpv4(this);
        if (TextUtils.isEmpty(ip) || LanScanner.subnetOf(ip) == null) {
            UiUtil.toast(this, getString(R.string.scan_lan_no_wifi));
            finish();
            return;
        }

        final List<String> targets = selectedPrefixes();
        if (targets.isEmpty()) {
            // 一个网段都没勾：先停掉上一轮还在跑的扫描，否则进度条会继续跳
            ++scanSeq;
            LanScanner.cancel();
            progress.setProgress(0);
            tvStatus.setText(getString(R.string.scan_lan_none_selected));
            btnAddAll.setEnabled(false);
            UiUtil.toast(this, getString(R.string.scan_lan_none_selected));
            return;
        }

        found.clear();
        addedUrls.clear();
        listContainer.removeAllViews();
        emptyView.setVisibility(View.GONE);
        progress.setProgress(0);
        btnAddAll.setEnabled(false);

        // 端口按用户配置来：不在列表里的端口扫不到（例如 8899 必须显式加进去）
        final List<Integer> portList = Prefs.getScanPorts();
        final int[] portArr = new int[portList.size()];
        for (int i = 0; i < portArr.length; i++) portArr[i] = portList.get(i);
        final int portCount = portArr.length;

        tvStatus.setText(getString(R.string.scan_lan_starting));

        final int mySeq = ++scanSeq;

        LanScanner.scan(this, targets, portArr, new LanScanner.Listener() {
            @Override
            public void onProgress(final int done, final int total) {
                runOnUiThread(() -> {
                    if (isFinishing() || mySeq != scanSeq) return;
                    progress.setProgress((int) (done * 100L / Math.max(1, total)));
                    tvStatus.setText(getString(R.string.scan_lan_scanning_multi,
                            targets.size(), portCount, done, total));
                });
            }

            @Override
            public void onFound(final LanScanner.Found f) {
                runOnUiThread(() -> {
                    if (isFinishing() || mySeq != scanSeq) return;
                    found.add(f);
                    addRow(f);
                });
            }

            @Override
            public void onFinished(final List<LanScanner.Found> all) {
                runOnUiThread(() -> {
                    if (isFinishing() || mySeq != scanSeq) return;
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

        new AlertDialog.Builder(this)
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
