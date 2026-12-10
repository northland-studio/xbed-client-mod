package top.xuanjian.xbed.auth;

import com.google.gson.JsonObject;
import top.xuanjian.xbed.api.ApiException;
import top.xuanjian.xbed.api.HttpXBedApi;
import top.xuanjian.xbed.api.XBedApi;
import top.xuanjian.xbed.config.ClientConfig;
import top.xuanjian.xbed.util.Json;
import top.xuanjian.xbed.util.Logs;

import java.awt.Desktop;
import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 玄剑账号授权（XBed 服务端中转的 Authorization Code + PKCE S256，公共客户端）。
 *
 * <p>流程：本地生成 verifier/challenge → POST /api/client/auth/start 拿 state + authorizeUrl
 * → 用户在界面点击「打开授权页面」→ 轮询 POST /api/client/auth/poll（code_verifier 只在这里提交）
 * → 保存设备令牌。access 过期前用 refresh 轮换；refresh 被重放时服务端整族撤销，客户端清本地令牌重新授权。</p>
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
    private static final String MINECRAFT_VERSION = "1.12.2";
    private static final String DEFAULT_DEVICE_NAME = "XBed Client " + MINECRAFT_VERSION;
    private static final String DEFAULT_CLIENT_VERSION = "0.3.0";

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
        if (!config.isAuthConfigured()) {
            state = State.NOT_CONFIGURED;
            return;
        }
        if (token.hasAccessToken() && token.accessTokenValid(System.currentTimeMillis(), EXPIRY_SKEW_MS)) {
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

    public String accessToken() {
        return token == null ? null : token.accessToken;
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

    /**
     * 由界面按钮触发：打开待确认的授权页面。
     * 不再在后台线程自动拉浏览器（无头/远程环境下经常失败），改成用户点一下才打开。
     */
    public boolean openPendingAuthUrl() {
        String url = pendingAuthUrl;
        if (url == null || url.isEmpty()) {
            return false;
        }
        openBrowser(url);
        return true;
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
        if (token.accessTokenValid(System.currentTimeMillis(), EXPIRY_SKEW_MS)) {
            return true;
        }
        if (!token.hasRefreshToken()) {
            state = State.LOGGED_OUT;
            return false;
        }
        try {
            applyTokens(api.authRefresh(token.refreshToken, deviceInfo()));
            state = State.AUTHORIZED;
            return token.accessTokenValid(System.currentTimeMillis(), EXPIRY_SKEW_MS);
        } catch (ApiException e) {
            if (e.authFailure) {
                // 401：refresh 已失效 / 被重放，整族已被撤销，只能重新授权
                token = new Token();
                store.clear();
                state = State.REVOKED;
                lastError = "设备授权已失效，请重新登录：" + e.getMessage();
            } else {
                state = State.EXPIRED;
                lastError = "续期失败：" + e.getMessage();
            }
            Logs.error("设备令牌续期失败", e);
            return false;
        }
    }

    public void logout() {
        String access = token == null ? null : token.accessToken;
        token = new Token();
        store.clear();
        state = config.isAuthConfigured() ? State.LOGGED_OUT : State.NOT_CONFIGURED;
        lastError = null;
        if (access != null && !access.isEmpty()) {
            worker.submit(() -> {
                try {
                    api.authLogout(access);
                } catch (Exception e) {
                    Logs.warn("服务端注销失败（本地令牌已清空）: {}", e.getMessage());
                }
            });
        }
    }

    // ------------------------------------------------------------------

    private void doLogin() {
        try {
            if (!config.isAuthConfigured()) {
                state = State.NOT_CONFIGURED;
                lastError = "尚未配置 XBed 服务地址（config.json → api.baseUrl）";
                return;
            }
            String verifier = Pkce.createVerifier();
            String challenge = Pkce.challengeS256(verifier);

            JsonObject start = api.authStart(challenge, deviceName());
            String authState = Json.str(start, HttpXBedApi.F_STATE, null);
            String authorizeUrl = Json.str(start, HttpXBedApi.F_AUTHORIZE_URL, null);
            if (authState == null || authorizeUrl == null) {
                state = State.ERROR;
                lastError = "服务端未返回 state / authorizeUrl";
                return;
            }

            pendingAuthUrl = authorizeUrl;
            Logs.info("授权链接已就绪，请在客户端界面点击「打开授权页面」: {}", authorizeUrl);

            long intervalMs = pollIntervalMs(start);
            long deadline = System.currentTimeMillis() + config.auth.authorizationTimeoutMs;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(intervalMs);
                JsonObject poll = api.authPoll(authState, verifier, deviceInfo());
                String status = Json.str(poll, HttpXBedApi.F_STATUS, "pending");
                if ("authorized".equals(status)) {
                    applyTokens(poll);
                    state = State.AUTHORIZED;
                    lastError = null;
                    Logs.info("玄剑授权完成，设备令牌已保存（{}）", token.describe());
                    return;
                }
                if (!"pending".equals(status)) {
                    state = State.ERROR;
                    lastError = "授权状态异常：" + status;
                    return;
                }
            }
            state = State.ERROR;
            lastError = "授权超时（" + (config.auth.authorizationTimeoutMs / 1000L) + " 秒内未完成确认）";
        } catch (ApiException e) {
            state = State.ERROR;
            // 400 / 409：登录请求已失效或被使用，只能重新发起
            lastError = (e.httpCode == 400 || e.httpCode == 409)
                    ? "登录请求已失效，请重新登录：" + e.getMessage()
                    : "授权失败：" + e.getMessage();
            Logs.error("授权流程失败", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            state = State.ERROR;
            lastError = "授权被中断";
        } catch (Exception e) {
            state = State.ERROR;
            lastError = e.getMessage();
            Logs.error("授权流程异常", e);
        } finally {
            pendingAuthUrl = null;
        }
    }

    private long pollIntervalMs(JsonObject start) {
        long seconds = Json.lng(start, HttpXBedApi.F_POLL_INTERVAL_SECONDS, 0L);
        if (seconds > 0) {
            return seconds * 1000L;
        }
        return Math.max(500L, config.auth.pollIntervalMs);
    }

    private void applyTokens(JsonObject obj) throws ApiException {
        String access = Json.str(obj, HttpXBedApi.F_ACCESS_TOKEN, null);
        if (access == null || access.isEmpty()) {
            throw new ApiException("服务端未返回 accessToken", 0, false, false, null);
        }
        token.accessToken = access;
        token.accessExpiresAt = toEpochMillis(Json.str(obj, HttpXBedApi.F_ACCESS_EXPIRES_AT, null));

        String refresh = Json.str(obj, HttpXBedApi.F_REFRESH_TOKEN, null);
        if (refresh != null && !refresh.isEmpty()) {
            token.refreshToken = refresh;
            token.refreshExpiresAt = toEpochMillis(Json.str(obj, HttpXBedApi.F_REFRESH_EXPIRES_AT, null));
        }
        String deviceId = Json.str(obj, HttpXBedApi.F_DEVICE_ID, null);
        if (deviceId != null && !deviceId.isEmpty()) {
            token.deviceId = deviceId;
        }

        JsonObject user = Json.obj(obj, HttpXBedApi.F_USER);
        if (user.size() > 0) {
            token.userId = Json.str(user, "id", token.userId);
            token.username = Json.str(user, "username", token.username);
            token.nickname = Json.str(user, "nickname", token.nickname);
            token.gameId = Json.str(user, "gameId", token.gameId);
        }
        store.save(token);
    }

    private static long toEpochMillis(String iso) {
        if (iso == null || iso.isEmpty()) {
            return 0L;
        }
        try {
            return Instant.parse(iso).toEpochMilli();
        } catch (DateTimeParseException e) {
            Logs.warn("无法解析服务端时间: {}", iso);
            return 0L;
        }
    }

    /** 设备信息：服务端 zod 为 strict，多一个字段就 400。 */
    private JsonObject deviceInfo() {
        JsonObject device = new JsonObject();
        device.addProperty("name", deviceName());
        device.addProperty("platform", platform());
        device.addProperty("clientVersion", clientVersion());
        device.addProperty("minecraftVersion", MINECRAFT_VERSION);
        return device;
    }

    private String deviceName() {
        String name = config.auth.deviceName == null ? "" : config.auth.deviceName.trim();
        if (name.isEmpty()) {
            name = DEFAULT_DEVICE_NAME;
        }
        return name.length() > 80 ? name.substring(0, 80) : name;
    }

    private String clientVersion() {
        String version = config.auth.clientVersion == null ? "" : config.auth.clientVersion.trim();
        return version.isEmpty() ? DEFAULT_CLIENT_VERSION : version;
    }

    private static String platform() {
        String os = System.getProperty("os.name", "unknown").toLowerCase();
        String value;
        if (os.contains("win")) {
            value = "Windows";
        } else if (os.contains("mac")) {
            value = "macOS";
        } else if (os.contains("linux")) {
            value = "Linux";
        } else {
            value = System.getProperty("os.name", "unknown");
        }
        return value.length() > 32 ? value.substring(0, 32) : value;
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
