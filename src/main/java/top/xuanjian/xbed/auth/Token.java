package top.xuanjian.xbed.auth;

/** 本机令牌存储结构。落盘文件权限 600，不上传、不打印。 */
public class Token {

    public String refreshToken;
    public String accessToken;
    public long accessTokenExpiresAt;
    public String deviceToken;
    public long deviceTokenExpiresAt;
    public String userId;
    public String gameId;
    public String deviceId;
    public String scope;

    public boolean hasDeviceToken() {
        return deviceToken != null && !deviceToken.isEmpty();
    }

    public boolean deviceTokenValid(long now, long skewMs) {
        return hasDeviceToken() && deviceTokenExpiresAt - skewMs > now;
    }

    public boolean hasRefreshToken() {
        return refreshToken != null && !refreshToken.isEmpty();
    }

    /** 日志用：绝不输出令牌原文。 */
    public String describe() {
        return "Token{user=" + userId + ", device=" + (deviceId == null ? "-" : deviceId)
                + ", deviceToken=" + mask(deviceToken) + "}";
    }

    private static String mask(String v) {
        if (v == null || v.isEmpty()) {
            return "none";
        }
        return v.length() <= 8 ? "***" : v.substring(0, 4) + "***" + v.substring(v.length() - 4);
    }
}
