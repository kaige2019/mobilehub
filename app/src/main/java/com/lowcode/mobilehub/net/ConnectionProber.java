package com.lowcode.mobilehub.net;

import com.lowcode.mobilehub.model.Connection;

import java.net.HttpURLConnection;
import java.net.URL;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * 连接状态探测：对每个系统发一次 GET，只看状态码能不能回来。
 * 不读 body、不跟随业务逻辑，用于首页状态点与「在线/离线」文案。
 */
public final class ConnectionProber {

    private static final int TIMEOUT_MS = 2500;
    private static ExecutorService pool;

    public interface Listener {
        void onResult(String id, boolean online);
    }

    private ConnectionProber() {
    }

    private static ExecutorService pool() {
        if (pool == null || pool.isShutdown()) {
            pool = Executors.newFixedThreadPool(4);
        }
        return pool;
    }

    public static void probeAll(final List<Connection> list, final Listener listener) {
        probeAll(list, listener, null);
    }

    /**
     * @param onDone 全部探测结束回调（可能为空）；调用方可以借它把状态一次性落盘，
     *               而不是每来一个结果就写一次配置。
     */
    public static void probeAll(final List<Connection> list, final Listener listener, final Runnable onDone) {
        if (list == null || list.isEmpty()) {
            if (onDone != null) onDone.run();
            return;
        }
        final AtomicInteger remain = new AtomicInteger(list.size());
        for (final Connection c : list) {
            pool().execute(() -> {
                boolean ok;
                try {
                    ok = probe(c.url);
                } catch (Exception e) {
                    ok = false;
                }
                listener.onResult(c.id, ok);
                if (remain.decrementAndGet() == 0 && onDone != null) onDone.run();
            });
        }
    }

    private static boolean probe(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            if (conn instanceof HttpsURLConnection) {
                HttpsURLConnection h = (HttpsURLConnection) conn;
                h.setSSLSocketFactory(trustAllContext().getSocketFactory());
                h.setHostnameVerifier((hostname, session) -> true);
            }
            // 有些服务不支持 HEAD，统一用 GET 只取响应码
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "MobileHub-Probe");
            int code = conn.getResponseCode();
            return code > 0;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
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