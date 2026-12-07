package com.lowcode.mobilehub.net;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.lowcode.mobilehub.BuildConfig;
import com.lowcode.mobilehub.util.UiUtil;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 从 GitHub 仓库拉取版本信息并自更新。
 * 版本清单固定放在仓库的 apk/latest.json，APK 放在 apk/ 目录下，全部走 raw 链接，无需登录。
 */
public final class UpdateChecker {

    private static final String RAW = "https://raw.githubusercontent.com/%s/%s/main/apk/";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** 下载是否被用户取消；取消后不再弹安装器。 */
    private static volatile boolean downloadCancelled = false;

    /**
     * 版本清单与安装包的可达地址，按顺序依次尝试：
     * 1) GitHub raw（官方，但国内常被墙/超时）
     * 2) jsDelivr（GitHub 镜像 CDN，国内一般可达）
     */
    private static String[] sources() {
        String o = BuildConfig.UPDATE_OWNER;
        String r = BuildConfig.UPDATE_REPO;
        return new String[]{
                String.format(RAW, o, r),
                "https://cdn.jsdelivr.net/gh/" + o + "/" + r + "@main/apk/",
                "https://fastly.jsdelivr.net/gh/" + o + "/" + r + "@main/apk/"
        };
    }

    public static class Info {
        public int versionCode;
        public String versionName;
        public String apk;
        public String notes;
        public long size;
        public String url;
    }

    public interface CheckCallback {
        void onResult(Info info, String error);
    }

    private UpdateChecker() {
    }

    // ---------------- 检查 ----------------

    public static void check(final CheckCallback cb) {
        new Thread(() -> {
            String lastErr = null;
            String[] bases = sources();
            for (String base : bases) {
                try {
                    String json = httpGetText(base + "latest.json", 5000);
                    JSONObject o = new JSONObject(json);
                    int vc = o.optInt("versionCode", 0);
                    if (vc <= BuildConfig.VERSION_CODE) {
                        cb.onResult(null, null);
                        return;
                    }
                    Info info = new Info();
                    info.versionCode = vc;
                    info.versionName = o.optString("versionName", "");
                    info.apk = o.optString("apk", "");
                    info.notes = o.optString("notes", "");
                    info.size = o.optLong("size", 0);
                    info.url = base + info.apk;
                    cb.onResult(info, null);
                    return;
                } catch (Exception e) {
                    lastErr = e.getClass().getSimpleName();
                }
            }
            cb.onResult(null, lastErr == null ? "FAIL" : lastErr);
        }, "update-check").start();
    }

    private static String httpGetText(String url, int timeout) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(timeout);
            conn.setReadTimeout(timeout);
            conn.setRequestProperty("User-Agent", "MobileHub/" + BuildConfig.VERSION_NAME);
            conn.setRequestProperty("Cache-Control", "no-cache");
            int code = conn.getResponseCode();
            if (code != 200) throw new IllegalStateException("HTTP " + code);
            InputStream in = conn.getInputStream();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ---------------- 弹窗 ----------------

    /** manual=true 时即便无更新/失败也会给提示；否则完全静默。 */
    public static void promptIfAvailable(final Activity act, final boolean manual) {
        check((info, error) -> MAIN.post(() -> {
            if (act.isFinishing() || act.isDestroyed()) return;
            if (error != null) {
                if (manual) {
                    Toast.makeText(act, "检查更新失败，请检查网络后重试", Toast.LENGTH_SHORT).show();
                }
                return;
            }
            if (info == null) {
                if (manual) {
                    Toast.makeText(act, "已是最新版本 v" + BuildConfig.VERSION_NAME, Toast.LENGTH_SHORT).show();
                }
                return;
            }
            showUpdateDialog(act, info);
        }));
    }

    private static void showUpdateDialog(final Activity act, final Info info) {
        StringBuilder msg = new StringBuilder();
        msg.append("当前版本：v").append(BuildConfig.VERSION_NAME).append("\n");
        msg.append("最新版本：v").append(info.versionName);
        if (info.size > 0) {
            msg.append("（").append(String.format(java.util.Locale.CHINA, "%.1f MB", info.size / 1024.0 / 1024.0)).append("）");
        }
        if (!TextUtils.isEmpty(info.notes)) {
            msg.append("\n\n").append(info.notes);
        }

        new AlertDialog.Builder(act)
                .setTitle("发现新版本")
                .setMessage(msg.toString())
                .setNegativeButton("稍后", null)
                .setPositiveButton("立即更新", (d, w) -> startDownload(act, info))
                .show();
    }

    // ---------------- 下载 ----------------

    private static void startDownload(final Activity act, final Info info) {
        final ProgressBar bar = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);

        final TextView label = new TextView(act);
        label.setText("正在下载 0%");
        label.setGravity(Gravity.CENTER);
        int pad = UiUtil.dp(act, 20);
        label.setPadding(pad, UiUtil.dp(act, 14), pad, UiUtil.dp(act, 4));

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, 0, pad, UiUtil.dp(act, 8));
        box.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiUtil.dp(act, 6)));

        final AlertDialog dialog = new AlertDialog.Builder(act)
                .setTitle("正在下载更新")
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("取消", (d, w) -> downloadCancelled = true)
                .create();
        dialog.show();

        downloadCancelled = false;

        new Thread(() -> {
            File out = null;
            try {
                File dir = act.getExternalFilesDir("update");
                if (dir == null) throw new IllegalStateException("存储不可用");
                if (!dir.exists()) dir.mkdirs();

                out = new File(dir, "mobilehub-" + info.versionCode + ".apk");
                if (out.exists()) out.delete();

                HttpURLConnection conn = openApk(info);
                long total = info.size > 0 ? info.size : conn.getContentLength();
                try (InputStream in = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[8192];
                    long done = 0;
                    int n;
                    int lastPct = -1;
                    while ((n = in.read(buf)) > 0) {
                        if (downloadCancelled) break;
                        // 页面已经退出就别再占用流量继续下
                        if (act.isFinishing() || act.isDestroyed()) {
                            downloadCancelled = true;
                            break;
                        }
                        fos.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            final int pct = (int) (done * 100 / total);
                            if (pct != lastPct && pct % 2 == 0) {
                                lastPct = pct;
                                MAIN.post(() -> {
                                    bar.setProgress(pct);
                                    label.setText("正在下载 " + pct + "%");
                                });
                            }
                        }
                    }
                }
                conn.disconnect();

                if (downloadCancelled) {
                    if (out.exists()) out.delete();
                    return;
                }
                // 校验完整长度：避免半截包被拉去安装
                if (info.size > 0 && out.length() != info.size) {
                    throw new IllegalStateException("文件大小不符");
                }

                final File f = out;
                MAIN.post(() -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (dialog.isShowing()) dialog.dismiss();
                    install(act, f);
                });
            } catch (Exception e) {
                if (out != null && out.exists()) out.delete();
                final String em = e.getClass().getSimpleName();
                MAIN.post(() -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (dialog.isShowing()) dialog.dismiss();
                    if (!downloadCancelled) {
                        Toast.makeText(act, "下载失败：" + em, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }, "update-download").start();
    }

    /** 依次尝试各个下载源，返回第一个可用的连接（HTTP 200）。 */
    private static HttpURLConnection openApk(Info info) throws Exception {
        Exception last = null;
        for (String base : sources()) {
            if (downloadCancelled) throw new IllegalStateException("已取消");
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(base + info.apk).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent", "MobileHub/" + BuildConfig.VERSION_NAME);
                int code = c.getResponseCode();
                if (code == 200) return c;
                c.disconnect();
                last = new IllegalStateException("HTTP " + code);
            } catch (Exception e) {
                if (c != null) c.disconnect();
                last = e;
            }
        }
        throw (last != null ? last : new IllegalStateException("没有可用的下载源"));
    }

    // ---------------- 安装 ----------------

    private static void install(final Activity act, File file) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!act.getPackageManager().canRequestPackageInstalls()) {
                new AlertDialog.Builder(act)
                        .setTitle("需要安装权限")
                        .setMessage("系统还没允许本应用安装应用，去设置里打开后就能完成更新。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("去设置", (d, w) -> {
                            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + act.getPackageName()));
                            act.startActivity(i);
                        })
                        .show();
                return;
            }
        }
        try {
            Uri uri = FileProvider.getUriForFile(act, act.getPackageName() + ".fileprovider", file);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(act, "无法调起安装器：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * 启动时静默检查：每次冷启动都查一次，有新版本才弹窗。
     * 无更新或网络失败都不打扰用户。
     */
    public static void checkOnLaunch(final Activity act) {
        com.lowcode.mobilehub.util.Prefs.setUpdateCheckedAt(System.currentTimeMillis());
        promptIfAvailable(act, false);
    }
}