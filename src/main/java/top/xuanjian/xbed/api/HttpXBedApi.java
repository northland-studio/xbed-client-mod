package top.xuanjian.xbed.api;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import top.xuanjian.xbed.config.ClientConfig;
import top.xuanjian.xbed.util.Http;
import top.xuanjian.xbed.util.Io;
import top.xuanjian.xbed.util.Logs;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * XBed API 的 HTTP 实现。
 *
 * <p>字段名集中在本类常量中，**全部为临时契约**（服务端 docs/API.md 尚未落地）。
 * 契约确定后只需改这里的常量与 {@link ClientConfig.Api} 的路径，其余模块无需改动。</p>
 */
public class HttpXBedApi implements XBedApi {

    // ---- 临时契约字段（以服务端 docs/API.md 为准，勿在其它类中散落字符串） ----
    public static final String F_DEVICE_TOKEN = "deviceToken";
    public static final String F_EXPIRES_IN = "expiresIn";
    public static final String F_USER_ID = "userId";
    public static final String F_GAME_ID = "gameId";
    public static final String F_DEVICE_ID = "deviceId";
    public static final String F_EVENTS = "events";
    public static final String F_CURSOR = "cursor";
    public static final String F_EVIDENCE_ID = "evidenceId";

    private final ClientConfig config;
    private final Supplier<String> deviceTokenSupplier;

    public HttpXBedApi(ClientConfig config, Supplier<String> deviceTokenSupplier) {
        this.config = config;
        this.deviceTokenSupplier = deviceTokenSupplier;
    }

    private String base() {
        String b = config.api.baseUrl == null ? "" : config.api.baseUrl.trim();
        if (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        return b;
    }

    private String url(String path) {
        return base() + path;
    }

    private Map<String, String> authHeaders() {
        Map<String, String> h = new HashMap<String, String>();
        String token = deviceTokenSupplier == null ? null : deviceTokenSupplier.get();
        if (token != null && !token.isEmpty()) {
            h.put("Authorization", "Bearer " + token);
        }
        return h;
    }

    private void requireConfigured() throws ApiException {
        if (!config.isApiConfigured()) {
            throw new ApiException("XBed API 未配置", 0, false, false, null);
        }
        String token = deviceTokenSupplier == null ? null : deviceTokenSupplier.get();
        if (token == null || token.isEmpty()) {
            throw new ApiException("缺少设备令牌，需要重新授权", 401, false, true, null);
        }
    }

    @Override
    public JsonObject deviceAuthorize(String oauthAccessToken, String deviceName) throws ApiException {
        if (!config.isApiConfigured()) {
            throw new ApiException("XBed API 未配置", 0, false, false, null);
        }
        JsonObject body = new JsonObject();
        body.addProperty("accessToken", oauthAccessToken);
        body.addProperty("client", "xbed-client-mod");
        body.addProperty("deviceName", deviceName);
        try {
            Http.Response r = Http.postJson(url(config.api.deviceAuthorizePath), body.toString(),
                    jsonHeaders(null), config.api.connectTimeoutMs, config.api.readTimeoutMs);
            if (!r.ok()) {
                throw ApiException.http(r.code, r.body);
            }
            return parse(r.body);
        } catch (IOException e) {
            throw ApiException.network(e);
        }
    }

    @Override
    public JsonObject deviceStatus() throws ApiException {
        requireConfigured();
        try {
            Http.Response r = Http.get(url(config.api.devicePath), authHeaders(),
                    config.api.connectTimeoutMs, config.api.readTimeoutMs);
            if (!r.ok()) {
                throw ApiException.http(r.code, r.body);
            }
            return parse(r.body);
        } catch (IOException e) {
            throw ApiException.network(e);
        }
    }

    @Override
    public JsonObject fetchEvents(String cursor) throws ApiException {
        requireConfigured();
        String path = config.api.eventsPath;
        if (cursor != null && !cursor.isEmpty()) {
            path = path + (path.contains("?") ? "&" : "?") + "cursor=" + cursor;
        }
        try {
            Http.Response r = Http.get(url(path), authHeaders(),
                    config.api.connectTimeoutMs, config.api.readTimeoutMs);
            if (!r.ok()) {
                throw ApiException.http(r.code, r.body);
            }
            return parse(r.body);
        } catch (IOException e) {
            throw ApiException.network(e);
        }
    }

    @Override
    public void reportIntent(String matchId) throws ApiException {
        requireConfigured();
        String path = config.api.intentPath.replace("{matchId}", matchId);
        try {
            Http.Response r = Http.postJson(url(path), "{}", authHeaders(),
                    config.api.connectTimeoutMs, config.api.readTimeoutMs);
            if (!r.ok()) {
                throw ApiException.http(r.code, r.body);
            }
        } catch (IOException e) {
            throw ApiException.network(e);
        }
    }

    @Override
    public JsonObject uploadEvidence(String matchId, String kind, File file, String sha256, String idempotencyKey)
            throws ApiException {
        requireConfigured();
        if (file == null || !file.isFile()) {
            throw new ApiException("证据文件不存在: " + file, 0, false, false, null);
        }
        String boundary = "----xbed" + UUID.randomUUID().toString().replace("-", "");
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url(config.api.uploadPath)).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(config.api.connectTimeoutMs);
            conn.setReadTimeout(config.api.readTimeoutMs);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            conn.setRequestProperty("Authorization", "Bearer " + deviceTokenSupplier.get());
            conn.setRequestProperty("Idempotency-Key", idempotencyKey);
            conn.setRequestProperty("X-XBed-Sha256", sha256);
            conn.setChunkedStreamingMode(64 * 1024);

            try (OutputStream out = conn.getOutputStream()) {
                writeField(out, boundary, "matchId", matchId);
                writeField(out, boundary, "kind", kind);
                writeField(out, boundary, "sha256", sha256);
                writeFile(out, boundary, "file", file);
                out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
                out.flush();
            }

            int code = conn.getResponseCode();
            String body = "";
            java.io.InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (in != null) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                Io.copy(in, bos);
                in.close();
                body = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
            if (code < 200 || code >= 300) {
                throw ApiException.http(code, body);
            }
            return parse(body);
        } catch (IOException e) {
            throw ApiException.network(e);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static void writeField(OutputStream out, String boundary, String name, String value) throws IOException {
        String s = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
                + value + "\r\n";
        out.write(s.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeFile(OutputStream out, String boundary, String name, File file) throws IOException {
        String head = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"; filename=\"" + file.getName() + "\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        try (FileInputStream in = new FileInputStream(file)) {
            Io.copy(in, out);
        }
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private static Map<String, String> jsonHeaders(String bearer) {
        Map<String, String> h = new HashMap<String, String>();
        h.put("Content-Type", "application/json");
        if (bearer != null) {
            h.put("Authorization", "Bearer " + bearer);
        }
        return h;
    }

    private static JsonObject parse(String body) throws ApiException {
        try {
            JsonObject obj = new JsonParser().parse(body == null || body.isEmpty() ? "{}" : body).getAsJsonObject();
            return obj == null ? new JsonObject() : obj;
        } catch (RuntimeException e) {
            Logs.error("解析服务端响应失败", e);
            throw new ApiException("响应不是合法 JSON", 0, false, false, e);
        }
    }
}
