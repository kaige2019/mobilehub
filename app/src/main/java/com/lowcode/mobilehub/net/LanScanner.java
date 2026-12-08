package com.lowcode.mobilehub.net;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.URL;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * 局域网嗅探：按本机 /24 网段并发探测常见 Web 端口，把能连上的主机列出来。
 * 只做 TCP 连接测试，不发任何业务请求，也不做端口指纹识别。
 */
public final class LanScanner {

    public static final int[] DEFAULT_PORTS = {80, 8080, 8000, 5000, 443, 8888, 8899, 8090};
    private static final int CONNECT_TIMEOUT_MS = 600;
    private static final int THREADS = 128;

    /** 扫描代次：每次启动新扫描 +1，旧扫描残留的线程发现代次变了就立刻丢弃结果。 */
    private static final AtomicInteger generation = new AtomicInteger(0);
    private static volatile ExecutorService pool;

    public static class Found {
        public final String ip;
        public final int port;
        /** 命中主机所属网段（前三段）。 */
        public String subnet = "";
        /** 从页面 <title> 里取到的建议名称，取不到时为空串。 */
        public String title = "";

        Found(String ip, int port) {
            this.ip = ip;
            this.port = port;
        }

        public String url() {
            String scheme = (port == 443) ? "https" : "http";
            boolean defaultPort = (port == 80 || port == 443);
            return scheme + "://" + ip + (defaultPort ? "" : ":" + port);
        }

        public String label() {
            return ip + (port == 80 || port == 443 ? "" : ":" + port);
        }

        /** 列表展示与默认命名用：优先网页标题，其次 IP:端口。 */
        public String displayName() {
            String t = title == null ? "" : title.trim();
            return t.isEmpty() ? label() : t;
        }
    }

    public interface Listener {
        void onProgress(int done, int total);

        void onFound(Found found);

        void onFinished(List<Found> all);
    }

    private LanScanner() {
    }

    /** 取消当前扫描：代次 +1，旧线程的后续结果一律作废。 */
    public static void cancel() {
        generation.incrementAndGet();
        ExecutorService p = pool;
        pool = null;
        if (p != null) p.shutdownNow();
    }

    /** 取本机在当前网络下的 IPv4 地址，失败返回 null。 */
    public static String localIpv4(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network active = cm.getActiveNetwork();
                LinkProperties lp = active == null ? null : cm.getLinkProperties(active);
                if (lp != null) {
                    for (LinkAddress la : lp.getLinkAddresses()) {
                        InetAddress addr = la.getAddress();
                        if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                            return addr.getHostAddress();
                        }
                    }
                }
            }
            // 兜底：遍历网卡
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            while (nis != null && nis.hasMoreElements()) {
                NetworkInterface ni = nis.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static String subnetOf(String ip) {
        if (ip == null) return null;
        int idx = ip.lastIndexOf('.');
        return idx > 0 ? ip.substring(0, idx) : null;
    }

    /**
     * 把用户填的网段统一成「前三段」形式，例如 192.168.70.0 / 192.168.70 / 192.168.70.x / 192.168.70.0/24
     * 都归一化成 192.168.70。非法返回 null。
     */
    public static String normalizePrefix(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        int slash = s.indexOf('/');
        if (slash > 0) s = s.substring(0, slash).trim();
        s = s.replace('。', '.').replace('，', '.');
        String[] parts = s.split("\\.");
        if (parts.length == 4) {
            // 允许带第 4 段，但只取前三段
            s = parts[0] + "." + parts[1] + "." + parts[2];
            parts = s.split("\\.");
        }
        if (parts.length != 3) return null;
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            String t = p.trim();
            if (t.isEmpty() || t.length() > 3) return null;
            for (int i = 0; i < t.length(); i++) {
                if (!Character.isDigit(t.charAt(i))) return null;
            }
            int v = Integer.parseInt(t);
            if (v < 0 || v > 255) return null;
            if (sb.length() > 0) sb.append('.');
            sb.append(v);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** 网段展示用：192.168.70 → 192.168.70.0/24。 */
    public static String prettySubnet(String prefix) {
        return prefix == null ? "" : prefix + ".0/24";
    }

    /** 单网段扫描（兼容旧调用）：扫本机所在网段。 */
    public static void scan(final Context ctx, final Listener listener) {
        String local = subnetOf(localIpv4(ctx));
        List<String> one = new ArrayList<>();
        if (local != null) one.add(local);
        scan(ctx, one, listener);
    }

    /**
     * 多网段扫描：对每个网段的前三段做 254 个地址 × 指定端口并发探测。
     * 跨网段能不能扫到取决于本机到该网段是否有路由（同一三层网关放行）。
     */
    public static void scan(final Context ctx, final List<String> prefixes, final Listener listener) {
        scan(ctx, prefixes, DEFAULT_PORTS, listener);
    }

    /**
     * 多网段 + 自定义端口扫描。
     *
     * @param ports 要探测的端口；为空时退回 {@link #DEFAULT_PORTS}。
     *              只探测这里列出的端口——不在列表里的端口是扫不到的，
     *              所以像 8899 这种非标端口必须由调用方传进来。
     */
    public static void scan(final Context ctx, final List<String> prefixes,
                            final int[] ports, final Listener listener) {
        // 新扫描开始即作废上一轮：代次加一，旧线程不再产生任何回调
        final int gen = generation.incrementAndGet();
        ExecutorService old = pool;
        pool = null;
        if (old != null) old.shutdownNow();

        final List<String> subnets = new ArrayList<>();
        if (prefixes != null) {
            for (String p : prefixes) {
                String n = normalizePrefix(p);
                if (n != null && !subnets.contains(n)) subnets.add(n);
            }
        }
        if (subnets.isEmpty()) {
            listener.onFinished(Collections.emptyList());
            return;
        }

        final List<Found> results = Collections.synchronizedList(new ArrayList<>());
        final int[] scanPorts = (ports == null || ports.length == 0) ? DEFAULT_PORTS : ports;
        final int total = subnets.size() * 254 * scanPorts.length;
        final AtomicInteger done = new AtomicInteger(0);
        final AtomicInteger progressTick = new AtomicInteger(0);

        final ExecutorService me = Executors.newFixedThreadPool(THREADS);
        pool = me;
        for (final String subnet : subnets) {
            for (int host = 1; host <= 254; host++) {
                final String ip = subnet + "." + host;
                for (final int port : scanPorts) {
                    me.execute(() -> {
                        if (generation.get() != gen) return;
                        boolean ok = probe(ip, port);
                        if (generation.get() != gen) return;
                        if (ok) {
                            Found f = new Found(ip, port);
                            f.subnet = subnet;
                            f.title = fetchTitle(ip, port);
                            // 取标题期间可能已经开始了新一轮扫描，这里要再校验一次
                            if (generation.get() != gen) return;
                            results.add(f);
                            listener.onFound(f);
                        }
                        int d = done.incrementAndGet();
                        if (progressTick.incrementAndGet() % 60 == 0 || d == total) {
                            listener.onProgress(d, total);
                        }
                    });
                }
            }
        }

        me.shutdown();
        new Thread(() -> {
            try {
                me.awaitTermination(180, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            if (generation.get() != gen) return;
            listener.onFinished(new ArrayList<>(results));
        }, "lan-scan-done").start();
    }

    private static boolean probe(String ip, int port) {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS);
            return true;
        } catch (IOException e) {
            return false;
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    // ---------------- 单点诊断（「扫不到」时定位问题） ----------------

    public static final int PROBE_OK = 0;
    public static final int PROBE_REFUSED = 1;
    public static final int PROBE_TIMEOUT = 2;
    public static final int PROBE_UNREACH = 3;
    public static final int PROBE_ERROR = 4;

    /** 单独测一个 IP:端口，返回 PROBE_* 状态，用来区分「扫不到」到底是哪一环出了问题。 */
    public static int probeStatus(String ip, int port, int timeoutMs) {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(ip, port), timeoutMs);
            return PROBE_OK;
        } catch (java.net.SocketTimeoutException e) {
            return PROBE_TIMEOUT;
        } catch (java.net.ConnectException e) {
            String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase(java.util.Locale.ROOT);
            return msg.contains("refused") ? PROBE_REFUSED : PROBE_UNREACH;
        } catch (Exception e) {
            return PROBE_ERROR;
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** 取一次 HTTP 状态码，-1 表示没拿到（不是 Web 服务 / 协议不对 / 超时）。 */
    public static int httpStatus(String ip, int port, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            boolean https = (port == 443);
            String u = (https ? "https" : "http") + "://" + ip + ":" + port + "/";
            conn = (HttpURLConnection) new URL(u).openConnection();
            if (conn instanceof HttpsURLConnection) {
                HttpsURLConnection h = (HttpsURLConnection) conn;
                h.setSSLSocketFactory(trustAllContext().getSocketFactory());
                h.setHostnameVerifier((hostname, session) -> true);
            }
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "MobileHub-Probe");
            return conn.getResponseCode();
        } catch (Exception e) {
            return -1;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static final Pattern TITLE = Pattern.compile("<title[^>]*>(.*?)</title>",            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /**
     * 只为了「认个名字」：GET 首页，最多读 64KB，从 <title> 里取名称。
     * 内网 HTTPS 自签证书很常见，这里对探测请求放宽校验——仅用于读取标题，不参与任何业务访问。
     */
    private static String fetchTitle(String ip, int port) {
        // 443 一定是 https；其余端口先按 http 试，取不到标题再试 https，
        // 因为内网也常见「非标端口跑 https」的部署方式。
        boolean httpsFirst = (port == 443);
        String t = fetchTitle(ip, port, httpsFirst);
        if (t.isEmpty() && !httpsFirst) t = fetchTitle(ip, port, true);
        return t;
    }

    private static String fetchTitle(String ip, int port, boolean https) {
        HttpURLConnection conn = null;
        try {
            String u = (https ? "https" : "http") + "://" + ip + ":" + port + "/";
            conn = (HttpURLConnection) new URL(u).openConnection();
            if (conn instanceof HttpsURLConnection) {
                HttpsURLConnection h = (HttpsURLConnection) conn;
                h.setSSLSocketFactory(trustAllContext().getSocketFactory());
                h.setHostnameVerifier((hostname, session) -> true);
            }
            conn.setConnectTimeout(1500);
            conn.setReadTimeout(1500);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "MobileHub-Scanner");
            conn.setRequestProperty("Accept", "text/html,*/*");

            int code = conn.getResponseCode();
            if (code < 200 || code >= 400) return "";

            return parseTitle(readHead(conn.getInputStream(), 64 * 1024));
        } catch (Exception e) {
            return "";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readHead(InputStream in, int max) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n, total = 0;
        try {
            while ((n = in.read(buf)) > 0 && total < max) {
                bos.write(buf, 0, Math.min(n, max - total));
                total += n;
            }
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
        return new String(bos.toByteArray(), "UTF-8");
    }

    private static String parseTitle(String html) {
        if (html == null || html.isEmpty()) return "";
        Matcher m = TITLE.matcher(html);
        if (!m.find()) return "";
        String t = m.group(1).replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return "";
        return t.length() > 24 ? t.substring(0, 24) : t;
    }

    private static SSLContext trustAllContext() throws Exception {
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[]{new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }}, new java.security.SecureRandom());
        return ctx;
    }
}