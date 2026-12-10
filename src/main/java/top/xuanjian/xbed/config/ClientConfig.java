package top.xuanjian.xbed.config;

import java.io.File;

/**
 * 客户端配置。
 *
 * <p>{@code api.baseUrl} 默认指向 XBed 正式服务（{@code https://xbed.xuanjian.top}），开箱即用；
 * 需要连自建环境时改这一项即可。授权、事件、上传全部走 XBed 服务端契约
 * （见 xbed-website docs/CLIENT-PROTOCOL.md），客户端不携带任何 OAuth 密钥，
 * 路径常量集中在 {@code api/HttpXBedApi}。</p>
 */
public class ClientConfig {

    public Auth auth = new Auth();
    public Api api = new Api();
    public Capture capture = new Capture();
    public Upload upload = new Upload();
    public Ui ui = new Ui();

    public static class Api {
        /** XBed 服务地址（末尾不带斜杠）；默认正式环境。 */
        public String baseUrl = "https://xbed.xuanjian.top";
        public int connectTimeoutMs = 10000;
        public int readTimeoutMs = 30000;
        /** 回放最大 300MB，上传超时必须远大于读超时。 */
        public int uploadTimeoutMs = 600000;
    }

    public static class Auth {
        /** 服务端未返回 pollIntervalSeconds 时的兜底轮询间隔。 */
        public int pollIntervalMs = 2000;
        /** 浏览器授权总超时。 */
        public long authorizationTimeoutMs = 180000L;
        /** 设备名；留空则自动生成。 */
        public String deviceName = "";
        public String clientVersion = "0.3.0";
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

    /** 授权只依赖 XBed 服务端地址：客户端不持有任何 OAuth 配置。 */
    public boolean isAuthConfigured() {
        return isApiConfigured();
    }

    public File resolveLogDirOverride() {
        if (capture == null || capture.logDirOverride == null || capture.logDirOverride.trim().isEmpty()) {
            return null;
        }
        return new File(capture.logDirOverride.trim());
    }

    /**
     * 读取配置。文件不存在时返回默认配置；文件损坏时**先备份再回退默认**，
     * 绝不原地覆盖用户的文件（否则手改的内容会在下一次保存时丢失）。
     */
    public static ClientConfig load(File file) {
        if (file != null && file.isFile()) {
            try {
                String text = top.xuanjian.xbed.util.Io.read(file);
                ClientConfig cfg = top.xuanjian.xbed.util.Json.GSON.fromJson(text, ClientConfig.class);
                if (cfg != null) {
                    cfg.normalize();
                    return cfg;
                }
            } catch (Exception e) {
                top.xuanjian.xbed.util.Logs.warn("读取配置失败，已备份为 {}.broken 并使用默认值: {}",
                        file.getName(), e.getMessage());
                backup(file);
            }
        }
        ClientConfig cfg = new ClientConfig();
        cfg.normalize();
        return cfg;
    }

    private static void backup(File file) {
        try {
            File broken = new File(file.getParentFile(), file.getName() + ".broken");
            top.xuanjian.xbed.util.Io.deleteQuietly(broken);
            java.nio.file.Files.move(file.toPath(), broken.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {
            // 备份失败不阻塞启动
        }
    }

    public void save(File file) {
        try {
            top.xuanjian.xbed.util.Io.writeAtomic(file, top.xuanjian.xbed.util.Json.PRETTY.toJson(this));
        } catch (Exception e) {
            top.xuanjian.xbed.util.Logs.error("写入配置失败", e);
        }
    }

    private void normalize() {
        if (auth == null) {
            auth = new Auth();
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
