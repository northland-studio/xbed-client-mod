package top.xuanjian.xbed;

import net.minecraft.client.Minecraft;
import top.xuanjian.xbed.api.HttpXBedApi;
import top.xuanjian.xbed.api.XBedApi;
import top.xuanjian.xbed.auth.AuthManager;
import top.xuanjian.xbed.auth.TokenStore;
import top.xuanjian.xbed.config.ClientConfig;
import top.xuanjian.xbed.lifecycle.CursorStore;
import top.xuanjian.xbed.lifecycle.EventPoller;
import top.xuanjian.xbed.match.MatchManager;
import top.xuanjian.xbed.replay.ReplayModAdapter;
import top.xuanjian.xbed.storage.TaskStore;
import top.xuanjian.xbed.ui.GuiXBedConfig;
import top.xuanjian.xbed.ui.HudRenderer;
import top.xuanjian.xbed.upload.UploadQueue;
import top.xuanjian.xbed.util.Io;
import top.xuanjian.xbed.util.Logs;

import java.io.File;

/**
 * 运行期装配根：把配置、授权、API、任务、ReplayMod 适配器、上传队列、赛事状态机串起来。
 * 只有这里持有全局可变状态；其它模块都通过构造注入依赖，便于单元测试。
 */
public final class XBedRuntime implements GuiXBedConfig.Host {

    private static XBedRuntime instance;

    private File root;
    private File configFile;
    private ClientConfig config;
    private AuthManager auth;
    private TaskStore store;
    private ReplayModAdapter replay;
    private XBedApi api;
    private UploadQueue uploads;
    private MatchManager matches;
    private EventPoller poller;
    private HudRenderer hud;
    private boolean initialized;
    private volatile boolean inSession;

    public static XBedRuntime get() {
        return instance;
    }

    public static XBedRuntime create(File mcDataDir) {
        XBedRuntime runtime = new XBedRuntime();
        runtime.init(mcDataDir);
        instance = runtime;
        return runtime;
    }

    private void init(File mcDataDir) {
        if (initialized) {
            return;
        }
        root = new File(mcDataDir, "xbed");
        Io.ensureDir(root);
        configFile = new File(root, "config.json");
        config = ClientConfig.load(configFile);
        if (!configFile.isFile()) {
            // 仅首次运行生成模板；已存在的配置绝不覆盖，避免手改内容被冲掉
            config.save(configFile);
        }
        Logs.info("XBed 配置: {}（服务地址 {}）", configFile.getAbsolutePath(), config.api.baseUrl);

        // HttpXBedApi 需要读 access 令牌，AuthManager 又需要 api：用一次性 holder 打破循环
        final AuthManager[] holder = new AuthManager[1];
        api = new HttpXBedApi(config, () -> holder[0] == null ? null : holder[0].accessToken());
        auth = new AuthManager(config, new TokenStore(new File(root, "auth/token.json")), api);
        holder[0] = auth;

        store = new TaskStore(new File(root, "tasks"));
        store.load();

        replay = new ReplayModAdapter();
        uploads = new UploadQueue(api, auth, store, config);
        matches = new MatchManager(config, store, replay, uploads, api, this::runOnMainThread,
                new File(root, "evidence"));
        poller = new EventPoller(api, auth, new CursorStore(new File(root, "cursor.json")),
                event -> runOnMainThread(() -> matches.onEvent(event)));
        hud = new HudRenderer(config, matches, uploads, auth);

        uploads.start();
        initialized = true;
        Logs.info("XBed 运行期初始化完成: {}", root.getAbsolutePath());
    }

    // ------------------------------------------------------------------ Forge 事件入口

    public void onConnected() {
        if (!initialized) {
            return;
        }
        inSession = true;
        poller.setInSession(true);
        poller.start();
        matches.onSessionStart();
        Logs.info("已连接服务器，录制状态机启动");
    }

    public void onDisconnected() {
        if (!initialized) {
            return;
        }
        inSession = false;
        poller.setInSession(false);
        matches.onSessionEnd();
        Logs.info("已断开服务器，等待切片");
    }

    public void tick() {
        if (!initialized) {
            return;
        }
        if (!inSession) {
            return;
        }
        // 设备令牌过期自动刷新，保证下一场能立即上报
        if (auth.state() == AuthManager.State.AUTHORIZED && !auth.ensureFreshToken()) {
            Logs.warn("刷新设备令牌失败，上传将暂停");
        }
    }

    public void openConfigGui() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null) {
            mc.displayGuiScreen(new GuiXBedConfig(mc.currentScreen, this));
        }
    }

    public HudRenderer hud() {
        return hud;
    }

    public MatchManager matches() {
        return matches;
    }

    public UploadQueue uploads() {
        return uploads;
    }

    public boolean initialized() {
        return initialized;
    }

    // ------------------------------------------------------------------ GuiXBedConfig.Host

    @Override
    public ClientConfig config() {
        return config;
    }

    @Override
    public AuthManager auth() {
        return auth;
    }

    @Override
    public void saveConfig() {
        config.save(configFile);
    }

    @Override
    public void login() {
        if (!config.isAuthConfigured()) {
            Logs.warn("XBed 服务地址未配置，无法登录（请在 xbed/config.json 填写 api.baseUrl）");
            return;
        }
        auth.loginAsync();
    }

    @Override
    public boolean openAuthUrl() {
        return auth.openPendingAuthUrl();
    }

    @Override
    public void logout() {
        auth.logout();
    }

    @Override
    public String statusText() {
        String device = auth.gameId() == null ? "" : (" · game_id=" + auth.gameId());
        String api = config.isApiConfigured() ? "" : " · API 未配置";
        return auth.state().name() + device + api;
    }

    // ------------------------------------------------------------------ helpers

    private void runOnMainThread(Runnable action) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            action.run();
            return;
        }
        if (mc.isCallingFromMinecraftThread()) {
            action.run();
        } else {
            mc.addScheduledTask(action);
        }
    }

    public void shutdown() {
        uploads.stop();
        poller.stop();
    }
}
