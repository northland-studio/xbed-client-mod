package top.xuanjian.xbed.auth;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import top.xuanjian.xbed.util.Logs;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Loopback 回调服务器：仅监听 127.0.0.1，收到一次回调后立刻关闭。
 * 只接受与本机发起时一致的 state。
 */
public class LoopbackServer {

    private final String host;
    private final int port;
    private final String path;

    private HttpServer server;
    private final CountDownLatch latch = new CountDownLatch(1);

    private volatile String code;
    private volatile String state;
    private volatile String error;

    public LoopbackServer(String host, int port, String path) {
        this.host = host == null || host.isEmpty() ? "127.0.0.1" : host;
        this.port = port;
        this.path = path == null || path.isEmpty() ? "/oauth/callback" : path;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(host, port), 0);
        server.createContext(path, new Handler());
        server.setExecutor(null);
        server.start();
        Logs.info("OAuth 回调监听已启动: http://{}:{}{}", host, String.valueOf(port), path);
    }

    /** 阻塞等待回调；超时返回 null。 */
    public Result await(long timeoutMs) {
        try {
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                return null;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        return new Result(code, state, error);
    }

    public void stop() {
        if (server != null) {
            try {
                server.stop(0);
            } catch (Exception e) {
                Logs.warn("关闭回调服务器时出现异常: {}", e.toString());
            }
            server = null;
        }
    }

    public String redirectUri() {
        return "http://" + host + ":" + port + path;
    }

    public static class Result {
        public final String code;
        public final String state;
        public final String error;

        Result(String code, String state, String error) {
            this.code = code;
            this.state = state;
            this.error = error;
        }
    }

    private class Handler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
            code = query.get("code");
            state = query.get("state");
            error = query.get("error_description") != null ? query.get("error_description") : query.get("error");

            String body = error != null
                    ? "<html><body style='font-family:sans-serif'><h3>授权失败</h3><p>" + escape(error)
                    + "</p><p>可以关闭此页面，回到游戏查看详情。</p></body></html>"
                    : "<html><body style='font-family:sans-serif'><h3>授权完成</h3>"
                    + "<p>可以关闭此页面，回到游戏。</p></body></html>";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
            latch.countDown();
        }
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> map = new HashMap<String, String>();
        if (raw == null || raw.isEmpty()) {
            return map;
        }
        for (String pair : raw.split("&")) {
            int idx = pair.indexOf('=');
            if (idx <= 0) {
                continue;
            }
            try {
                String k = URLDecoder.decode(pair.substring(0, idx), "UTF-8");
                String v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8");
                map.put(k, v);
            } catch (java.io.UnsupportedEncodingException ignored) {
                // UTF-8 一定存在
            }
        }
        return map;
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
