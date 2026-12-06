package top.xuanjian.xbed.auth;

/**
 * 本机令牌存储结构。落盘文件权限 600，不上传、不打印。
 *
 * <p>字段与 XBed 服务端 {@code /api/client/auth/*} 响应一一对应；
 * 时间统一为毫秒时间戳（服务端给 ISO8601，由 AuthManager 用 Instant.parse 转换）。</p>
 */
public class Token {

    public String accessToken;
    public long accessExpiresAt;
    public String refreshToken;
    public long refreshExpiresAt;
    public String userId;
    public String gameId;
    public String deviceId;
    public String username;
    public String nickname;

    public boolean hasAccessToken() {
        return accessToken != null && !accessToken.isEmpty();
    }

    public boolean accessTokenValid(long now, long skewMs) {
        return hasAccessToken() && accessExpiresAt - skewMs > now;
    }

    public boolean hasRefreshToken() {
        return refreshToken != null && !refreshToken.isEmpty();
    }

    /** 日志用：绝不输出令牌原文。 */
    public String describe() {
        return "Token{user=" + userId + ", device=" + (deviceId == null ? "-" : deviceId)
                + ", accessToken=" + mask(accessToken) + "}";
    }

    private static String mask(String v) {
        if (v == null || v.isEmpty()) {
            return "none";
        }
        return v.length() <= 8 ? "***" : v.substring(0, 4) + "***" + v.substring(v.length() - 4);
    }
}
