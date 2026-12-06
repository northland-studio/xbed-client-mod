package top.xuanjian.xbed.config;

import java.io.File;

/**
 * 客户端配置。
 *
 * <p>所有 OAuth / API 地址均为**空字符串**开局：未配置时客户端不发起任何网络请求，
 * 界面显示「未配置」。真实地址以玄剑服务端与 XBed 服务端提供的契约为准（见 docs/API.md），
 * 严禁在代码里硬编码猜测的地址。</p>
 */
public class ClientConfig {

    public OAuth oauth = new OAuth();
    public Api api = new Api();
    public Capture capture = new Capture();
    public Upload upload = new Upload();
    public Ui ui = new Ui();

    public static class OAuth {
        public String authorizeUrl = "";
        public String tokenUrl = "";
        public String clientId = "";
        public String scopes = "openid profile device";
        public int redirectPort = 17667;
        public String redirectPath = "/oauth/callback";
        public String redirectHost = "127.0.0.1";
    }

    public static class Api {
        /** 例如 https://xbed.example.com（末尾不带斜杠）。 */
        public String baseUrl = "";
        /** 用 OAuth 授权码换取 XBed Device Token。 */
        public String deviceAuthorizePath = "/api/client/device/authorize";
        /** 增量拉取赛事生命周期事件。 */
        public String eventsPath = "/api/client/matches/events";
        /** 证据提交意向（比赛开始时声明本场将上传）。 */
        public String intentPath = "/api/client/matches/{matchId}/intent";
        /** multipart 上传回放/日志。 */
        public String uploadPath = "/api/client/evidence";
        /** 设备状态（撤销检测）。 */
        public String devicePath = "/api/client/device";
        public int connectTimeoutMs = 10000;
        public int readTimeoutMs = 30000;
    }

    public static class Capture {
        /** 默认开启自动录制（规范要求：默认开启，但日志需单独授权）。 */
        public boolean autoRecord = true;
        public boolean autoUpload = true;
        /** 日志采集：必须用户显式同意后才为 true。 */
        public boolean logCapture = false;
        public boolean logConsentAccepted = false;
        public long logConsentAcceptedAt = 0L;
        /** 手动指定日志目录（启动器不标准时使用）。 */
        public String logDirOverride = "";
        /** 单场日志切片上限，超出则标记不完整。 */
        public long maxLogBytes = 8L * 1024L * 1024L;
    }

    public static class Upload {
        public int maxAttempts = 8;
        public long initialBackoffMs = 1000L;
        public long maxBackoffMs = 300000L;
    }

    public static class Ui {
        public boolean hud = true;
        public int hudX = 4;
        public int hudY = 4;
    }

    public boolean isApiConfigured() {
        return api != null && api.baseUrl != null && !api.baseUrl.trim().isEmpty();
    }

    public boolean isOAuthConfigured() {
        return oauth != null && !oauth.authorizeUrl.trim().isEmpty()
                && !oauth.tokenUrl.trim().isEmpty()
                && !oauth.clientId.trim().isEmpty();
    }

    public File resolveLogDirOverride() {
        if (capture == null || capture.logDirOverride == null || capture.logDirOverride.trim().isEmpty()) {
            return null;
        }
        return new File(capture.logDirOverride.trim());
    }

    /** 读取配置；文件不存在或损坏时返回默认配置（不猜测任何地址）。 */
    public static ClientConfig load(File file) {
        try {
            if (file != null && file.isFile()) {
                String text = top.xuanjian.xbed.util.Io.read(file);
                ClientConfig cfg = top.xuanjian.xbed.util.Json.GSON.fromJson(text, ClientConfig.class);
                if (cfg != null) {
                    cfg.normalize();
                    return cfg;
                }
            }
        } catch (Exception e) {
            top.xuanjian.xbed.util.Logs.warn("读取配置失败，使用默认值: {}", e.getMessage());
        }
        ClientConfig cfg = new ClientConfig();
        cfg.normalize();
        return cfg;
    }

    public void save(File file) {
        try {
            top.xuanjian.xbed.util.Io.writeAtomic(file, top.xuanjian.xbed.util.Json.PRETTY.toJson(this));
        } catch (Exception e) {
            top.xuanjian.xbed.util.Logs.error("写入配置失败", e);
        }
    }

    private void normalize() {
        if (oauth == null) {
            oauth = new OAuth();
        }
        if (api == null) {
            api = new Api();
        }
        if (capture == null) {
            capture = new Capture();
        }
        if (upload == null) {
            upload = new Upload();
        }
        if (ui == null) {
            ui = new Ui();
        }
    }
}
