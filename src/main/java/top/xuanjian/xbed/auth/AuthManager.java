package top.xuanjian.xbed.auth;

import com.google.gson.JsonObject;
import top.xuanjian.xbed.api.ApiException;
import top.xuanjian.xbed.api.HttpXBedApi;
import top.xuanjian.xbed.api.XBedApi;
import top.xuanjian.xbed.config.ClientConfig;
import top.xuanjian.xbed.util.Http;
import top.xuanjian.xbed.util.Logs;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 玄剑 OAuth 登录 + XBed 设备授权。
 *
 * <p>流程：Authorization Code + PKCE(S256) + Public Client（无 client_secret）
 * → loopback 回调（127.0.0.1）→ 校验 state → 换取 access token
 * → 用 access token 换取 XBed Device Token → 落盘。</p>
 *
 * <p>所有网络操作在后台线程，绝不在 Minecraft 主线程执行。</p>
 */
public class AuthManager {

    public enum State {
        NOT_CONFIGURED,
        LOGGED_OUT,
        AUTHORIZING,
        AUTHORIZED,
        EXPIRED,
        REVOKED,
        ERROR
    }

    private static final long EXPIRY_SKEW_MS = 60_000L;
    private static final long CALLBACK_TIMEOUT_MS = 180_000L;

    private final ClientConfig config;
    private final TokenStore store;
    private final XBedApi api;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "xbed-auth");
        t.setDaemon(true);
        return t;
    });

    private volatile Token token;
    private volatile State state = State.LOGGED_OUT;
    private volatile String lastError;
    private volatile String pendingAuthUrl;

    public AuthManager(ClientConfig config, TokenStore store, XBedApi api) {
        this.config = config;
        this.store = store;
        this.api = api;
        this.token = store.load();
        refreshStateFromToken();
    }

    private void refreshStateFromToken() {
        if (!config.isOAuthConfigured()) {
            state = State.NOT_CONFIGURED;
            return;
        }
        if (token.hasDeviceToken() && token.deviceTokenValid(System.currentTimeMillis(), EXPIRY_SKEW_MS)) {
            state = State.AUTHORIZED;
        } else if (token.hasRefreshToken()) {
            state = State.EXPIRED;
        } else {
            state = State.LOGGED_OUT;
        }
    }

    public State state() {
        return state;
    }

    public String lastError() {
        return lastError;
    }

    public String deviceToken() {
        return token == null ? null : token.deviceToken;
    }

    public String userId() {
        return token == null ? null : token.userId;
    }

    public String gameId() {
        return token == null ? null : token.gameId;
    }

    public Token snapshot() {
        return token;
    }

    /** 供界面显示「上一次的授权链接」，方便用户手动打开。 */
    public String pendingAuthUrl() {
        return pendingAuthUrl;
    }

    public void loginAsync() {
        if (state == State.AUTHORIZING) {
            return;
        }
        state = State.AUTHORIZING;
        worker.submit(this::doLogin);
    }

    /** 令牌过期时静默续期；返回是否可用。 */
    public boolean ensureFreshToken() {
        if (token == null) {
            return false;
        }
        if (token.deviceTokenValid(System.currentTimeMillis(), EXPIRY_SKEW_MS)) {
            return true;
        }
        if (!token.hasRefreshToken()) {
            state = State.LOGGED_OUT;
            return false;
        }
        try {
            refreshAccessToken();
            exchangeDeviceToken();
            state = State.AUTHORIZED;
            return token.deviceTokenValid(System.currentTimeMillis(), EXPIRY_SKEW_MS);
        } catch (ApiException e) {
            if (e.authFailure) {
                state = State.REVOKED;
                lastError = "设备授权已失效或被撤销：" + e.getMessage();
            } else {
                state = State.EXPIRED;
                lastError = "续期失败：" + e.getMessage();
            }
            Logs.error("设备令牌续期失败", e);
            return false;
        }
    }

    public void logout() {
        token = new Token();
        store.clear();
        state = config.isOAuthConfigured() ? State.LOGGED_OUT : State.NOT_CONFIGURED;
        lastError = null;
    }

    // ------------------------------------------------------------------

    private void doLogin() {
        LoopbackServer server = null;
        try {
            if (!config.isOAuthConfigured()) {
                state = State.NOT_CONFIGURED;
                lastError = "尚未配置玄剑 OAuth（config.json → oauth）";
                return;
            }
            String verifier = Pkce.createVerifier();
            String challenge = Pkce.challengeS256(verifier);
            String oauthState = Pkce.createState();

            server = new LoopbackServer(config.oauth.redirectHost, config.oauth.redirectPort,
                    config.oauth.redirectPath);
            server.start();

            String url = buildAuthorizeUrl(challenge, oauthState, server.redirectUri());
            pendingAuthUrl = url;
            openBrowser(url);

            LoopbackServer.Result result = server.await(CALLBACK_TIMEOUT_MS);
            if (result == null) {
                state = State.ERROR;
                lastError = "授权超时（180 秒未收到回调）";
                return;
            }
            if (result.error != null) {
                state = State.ERROR;
                lastError = "授权失败：" + result.error;
                return;
            }
            if (!Pkce.safeEquals(oauthState, result.state)) {
                state = State.ERROR;
                lastError = "state 校验失败，已拒绝本次回调（可能存在 CSRF）";
                Logs.error("OAuth state 不匹配，已丢弃", null);
                return;
            }

            Map<String, String> form = new HashMap<String, String>();
            form.put("grant_type", "authorization_code");
            form.put("code", result.code);
            form.put("redirect_uri", server.redirectUri());
            form.put("client_id", config.oauth.clientId);
            form.put("code_verifier", verifier);

            Http.Response resp = Http.postForm(config.oauth.tokenUrl, form, null,
                    config.api.connectTimeoutMs, config.api.readTimeoutMs);
            if (!resp.ok()) {
                state = State.ERROR;
                lastError = "换取 access token 失败：HTTP " + resp.code;
                return;
            }
            applyTokenResponse(new com.google.gson.JsonParser().parse(resp.body).getAsJsonObject());

            exchangeDeviceToken();
            state = State.AUTHORIZED;
            lastError = null;
            Logs.info("玄剑授权完成，设备令牌已保存（{}）", token.describe());
        } catch (Exception e) {
            state = State.ERROR;
            lastError = e.getMessage();
            Logs.error("授权流程异常", e);
        } finally {
            if (server != null) {
                server.stop();
            }
            pendingAuthUrl = null;
        }
    }

    private String buildAuthorizeUrl(String challenge, String state, String redirectUri) throws IOException {
        StringBuilder sb = new StringBuilder(config.oauth.authorizeUrl);
        sb.append(config.oauth.authorizeUrl.contains("?") ? '&' : '?');
        sb.append("response_type=code");
        sb.append("&client_id=").append(enc(config.oauth.clientId));
        sb.append("&redirect_uri=").append(enc(redirectUri));
        sb.append("&state=").append(enc(state));
        sb.append("&code_challenge=").append(enc(challenge));
        sb.append("&code_challenge_method=S256");
        if (config.oauth.scopes != null && !config.oauth.scopes.trim().isEmpty()) {
            sb.append("&scope=").append(enc(config.oauth.scopes.trim()));
        }
        return sb.toString();
    }

    private static String enc(String v) throws IOException {
        return URLEncoder.encode(v == null ? "" : v, "UTF-8");
    }

    private void refreshAccessToken() throws ApiException {
        Map<String, String> form = new HashMap<String, String>();
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", token.refreshToken);
        form.put("client_id", config.oauth.clientId);
        try {
            Http.Response resp = Http.postForm(config.oauth.tokenUrl, form, null,
                    config.api.connectTimeoutMs, config.api.readTimeoutMs);
            if (!resp.ok()) {
                throw ApiException.http(resp.code, resp.body);
            }
            applyTokenResponse(new com.google.gson.JsonParser().parse(resp.body).getAsJsonObject());
        } catch (IOException e) {
            throw ApiException.network(e);
        }
    }

    private void applyTokenResponse(JsonObject obj) {
        String access = obj.has("access_token") ? obj.get("access_token").getAsString() : null;
        String refresh = obj.has("refresh_token") ? obj.get("refresh_token").getAsString() : null;
        long expiresIn = obj.has("expires_in") ? obj.get("expires_in").getAsLong() : 0L;
        if (access != null) {
            token.accessToken = access;
            token.accessTokenExpiresAt = System.currentTimeMillis() + expiresIn * 1000L;
        }
        if (refresh != null) {
            token.refreshToken = refresh;
        }
        store.save(token);
    }

    private void exchangeDeviceToken() throws ApiException {
        if (token.accessToken == null || token.accessToken.isEmpty()) {
            throw new ApiException("缺少 OAuth access token", 401, false, true, null);
        }
        JsonObject resp = api.deviceAuthorize(token.accessToken, deviceName());
        String dt = resp.has(HttpXBedApi.F_DEVICE_TOKEN) ? resp.get(HttpXBedApi.F_DEVICE_TOKEN).getAsString() : null;
        if (dt == null || dt.isEmpty()) {
            throw new ApiException("服务端未返回 deviceToken", 0, false, false, null);
        }
        token.deviceToken = dt;
        long expiresIn = resp.has(HttpXBedApi.F_EXPIRES_IN) ? resp.get(HttpXBedApi.F_EXPIRES_IN).getAsLong() : 0L;
        token.deviceTokenExpiresAt = System.currentTimeMillis() + expiresIn * 1000L;
        if (resp.has(HttpXBedApi.F_USER_ID)) {
            token.userId = resp.get(HttpXBedApi.F_USER_ID).getAsString();
        }
        if (resp.has(HttpXBedApi.F_GAME_ID)) {
            token.gameId = resp.get(HttpXBedApi.F_GAME_ID).getAsString();
        }
        if (resp.has(HttpXBedApi.F_DEVICE_ID)) {
            token.deviceId = resp.get(HttpXBedApi.F_DEVICE_ID).getAsString();
        }
        store.save(token);
    }

    private String deviceName() {
        String os = System.getProperty("os.name", "unknown");
        String user = System.getProperty("user.name", "player");
        return "XBed Client (Minecraft 1.12.2, " + os + ", " + user + ")";
    }

    private void openBrowser(String url) {
        Logs.info("请在浏览器中完成授权: {}", url);
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return;
            }
        } catch (Exception ignored) {
            // 落到命令行兜底
        }
        String os = System.getProperty("os.name", "").toLowerCase();
        try {
            if (os.contains("win")) {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            } else if (os.contains("mac")) {
                new ProcessBuilder("open", url).start();
            } else {
                new ProcessBuilder("xdg-open", url).start();
            }
        } catch (Exception e) {
            Logs.warn("无法自动打开浏览器，请手动访问: {}", url);
        }
    }
}
