package top.xuanjian.xbed.auth;

import top.xuanjian.xbed.util.Io;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * OAuth 2.0 PKCE（RFC 7636）工具：S256 challenge + state。
 * 纯算法，无网络、无 Minecraft 依赖，便于单元测试。
 */
public final class Pkce {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private Pkce() {
    }

    /** 32 字节随机 → 43 字符 base64url（符合 RFC 7636 的 43~128 长度要求）。 */
    public static String createVerifier() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return URL_ENCODER.encodeToString(bytes);
    }

    public static String challengeS256(String verifier) {
        byte[] digest = Io.newSha256().digest(verifier.getBytes(StandardCharsets.US_ASCII));
        return URL_ENCODER.encodeToString(digest);
    }

    /** state：24 字节随机，仅用于防 CSRF，长度无硬性要求。 */
    public static String createState() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return URL_ENCODER.encodeToString(bytes);
    }

    /** 恒定时间比较，避免时序侧信道。 */
    public static boolean safeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        byte[] x = a.getBytes(StandardCharsets.UTF_8);
        byte[] y = b.getBytes(StandardCharsets.UTF_8);
        if (x.length != y.length) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < x.length; i++) {
            diff |= x[i] ^ y[i];
        }
        return diff == 0;
    }
}
