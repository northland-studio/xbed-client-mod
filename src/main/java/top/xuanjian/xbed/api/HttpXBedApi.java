package top.xuanjian.xbed.api;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import top.xuanjian.xbed.config.ClientConfig;
import top.xuanjian.xbed.util.Http;
import top.xuanjian.xbed.util.Io;
import top.xuanjian.xbed.util.Json;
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
 * <p>路径与字段名全部集中在本类常量中，契约来源：xbed-website
 * {@code docs/CLIENT-PROTOCOL.md} 与 {@code apps/api/src/routes/client.ts}。</p>
 */
public class HttpXBedApi implements XBedApi {

    // ---- 路径（服务端 apps/api/src/routes/client.ts） ----
    public static final String P_AUTH_START = "/api/client/auth/start";
    public static final String P_AUTH_POLL = "/api/client/auth/poll";
    public static final String P_AUTH_REFRESH = "/api/client/auth/refresh";
    public static final String P_AUTH_LOGOUT = "/api/client/auth/logout";
    public static final String P_ME = "/api/client/me";
    public static final String P_EVENTS = "/api/client/matches/events";
    public static final String P_INTENT = "/api/client/matches/%s/evidence-intent";
    /** %s1 = matchId，%s2 = replay | log */
    public static final String P_EVIDENCE = "/api/client/matches/%s/evidence/%s";

    // ---- 字段名 ----
    public static final String F_STATE = "state";
    public static final String F_AUTHORIZE_URL = "authorizeUrl";
    public static final String F_POLL_INTERVAL_SECONDS = "pollIntervalSeconds";
    public static final String F_STATUS = "status";
    public static final String F_DEVICE_ID = "deviceId";
    public static final String F_ACCESS_TOKEN = "accessToken";
    public static final String F_ACCESS_EXPIRES_AT = "accessExpiresAt";
    public static final String F_REFRESH_TOKEN = "refreshToken";
    public static final String F_REFRESH_EXPIRES_AT = "refreshExpiresAt";
    public static final String F_USER = "user";
    public static final String F_EVENTS = "events";
    public static final String F_CURSOR = "cursor";
    public static final String F_HAS_MORE = "hasMore";
    public static final String F_OK = "ok";
    public static final String F_EVIDENCE = "evidence";

    private final ClientConfig config;
    private final Supplier<String> accessTokenSupplier;

    public HttpXBedApi(ClientConfig config, Supplier<String> accessTokenSupplier) {
        this.config = config;
        this.accessTokenSupplier = accessTokenSupplier;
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
        h.put("Content-Type", "application/json");
        String token = accessTokenSupplier == null ? null : accessTokenSupplier.get();
        if (token != null && !token.isEmpty()) {
            h.put("Authorization", "Bearer " + token);
        }
        return h;
    }

    private void requireConfigured() throws ApiException {
        if (!config.isApiConfigured()) {
            throw new ApiException("XBed API 未配置", 0, false, false, null);
        }
        String token = accessTokenSupplier == null ? null : accessTokenSupplier.get();
        if (token == null || token.isEmpty()) {
            throw new ApiException("缺少设备令牌，需要重新授权", 401, false, true, null);
        }
    }

    private static void requireBaseUrl(ClientConfig config) throws ApiException {
        if (!config.isApiConfigured()) {
            throw new ApiException("XBed API 未配置", 0, false, false, null);
        }
    }

    // ------------------------------------------------------------------ 授权

    @Override
    public JsonObject authStart(String codeChallenge, String deviceHint) throws ApiException {
        requireBaseUrl(config);
        JsonObject body = new JsonObject();
        body.addProperty("codeChallenge", codeChallenge);
        body.addProperty("codeChallengeMethod", "S256");
        if (deviceHint != null && !deviceHint.isEmpty()) {
            body.addProperty("deviceHint", deviceHint);
        }
        return postJson(P_AUTH_START, body, jsonHeaders());
    }

    @Override
    public JsonObject authPoll(String state, String codeVerifier, JsonObject device) throws ApiException {
        requireBaseUrl(config);
        JsonObject body = new JsonObject();
        body.addProperty("state", state);
        body.addProperty("codeVerifier", codeVerifier);
        body.add("device", device);
        return postJson(P_AUTH_POLL, body, jsonHeaders());
    }

    @Override
    public JsonObject authRefresh(String refreshToken, JsonObject device) throws ApiException {
        requireBaseUrl(config);
        JsonObject body = new JsonObject();
        body.addProperty("refreshToken", refreshToken);
        body.add("device", device);
        return postJson(P_AUTH_REFRESH, body, jsonHeaders());
    }

    @Override
    public void authLogout(String accessToken) throws ApiException {
        requireBaseUrl(config);
        Map<String, String> headers = jsonHeaders();
        if (accessToken != null && !accessToken.isEmpty()) {
            headers.put("Authorization", "Bearer " + accessToken);
        }
        postJson(P_AUTH_LOGOUT, new JsonObject(), headers);
    }

    // ------------------------------------------------------------------ 只读

    @Override
    public JsonObject fetchEvents(String cursor, int limit) throws ApiException {
        requireConfigured();
        StringBuilder path = new StringBuilder(P_EVENTS);
        path.append("?limit=").append(limit);
        if (cursor != null && !cursor.isEmpty()) {
            path.append("&cursor=").append(cursor);
        }
        try {
            Http.Response r = Http.get(url(path.toString()), authHeaders(),
                    config.api.connectTimeoutMs, config.api.readTimeoutMs);
            if (!r.ok()) {
                throw ApiException.http(r.code, r.body);
            }
            return parse(r.body);
        } catch (IOException e) {
            throw ApiException.network(e);
        }
    }

    // ------------------------------------------------------------------ 证据

    @Override
    public void reportIntent(String matchId, String kind) throws ApiException {
        requireConfigured();
        JsonObject body = new JsonObject();
        body.addProperty("kind", kind);
        postJson(String.format(P_INTENT, matchId), body, authHeaders());
    }

    @Override
    public JsonObject uploadEvidence(String matchId, String kind, File file, Map<String, String> extraHeaders)
            throws ApiException {
        requireConfigured();
        if (file == null || !file.isFile()) {
            throw new ApiException("证据文件不存在: " + file, 0, false, false, null);
        }
        String boundary = "----xbed" + UUID.randomUUID().toString().replace("-", "");
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url(String.format(P_EVIDENCE, matchId, kind))).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(config.api.connectTimeoutMs);
            conn.setReadTimeout(config.api.uploadTimeoutMs);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + accessTokenSupplier.get());
            if (extraHeaders != null) {
                for (Map.Entry<String, String> e : extraHeaders.entrySet()) {
                    if (e.getValue() != null && !e.getValue().isEmpty()) {
                        conn.setRequestProperty(e.getKey(), e.getValue());
                    }
                }
            }
            conn.setChunkedStreamingMode(64 * 1024);

            // 服务端 multer 只读 file 字段，多余字段会被忽略但不要发
            try (OutputStream out = conn.getOutputStream()) {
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
            // nginx 的 SPA 回退会返回 200 + HTML：必须是带 ok/evidence 的 JSON 才算成功
            JsonObject obj;
            try {
                obj = new JsonParser().parse(body == null || body.isEmpty() ? "{}" : body).getAsJsonObject();
            } catch (RuntimeException e) {
                throw new ApiException("上传响应不是 JSON（可能被网关回退为 HTML）: HTTP " + code, code, true, false, e);
            }
            if (!Json.bool(obj, F_OK, false) && !obj.has(F_EVIDENCE)) {
                throw new ApiException("上传未获服务端确认（响应缺少 ok/evidence）: HTTP " + code, code, true, false, null);
            }
            return obj;
        } catch (IOException e) {
            throw ApiException.network(e);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private JsonObject postJson(String path, JsonObject body, Map<String, String> headers) throws ApiException {
        try {
            Http.Response r = Http.postJson(url(path), body.toString(), headers,
                    config.api.connectTimeoutMs, config.api.readTimeoutMs);
            if (!r.ok()) {
                throw ApiException.http(r.code, r.body);
            }
            return parse(r.body);
        } catch (IOException e) {
            throw ApiException.network(e);
        }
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

    private static Map<String, String> jsonHeaders() {
        Map<String, String> h = new HashMap<String, String>();
        h.put("Content-Type", "application/json");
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
