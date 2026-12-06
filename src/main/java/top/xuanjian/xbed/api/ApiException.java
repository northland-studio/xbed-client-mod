package top.xuanjian.xbed.api;

/** API 调用异常。区分「可重试」与「需要重新授权」两类，供上传队列决策。 */
public class ApiException extends Exception {

    public final int httpCode;
    public final boolean retryable;
    public final boolean authFailure;

    public ApiException(String message, int httpCode, boolean retryable, boolean authFailure, Throwable cause) {
        super(message, cause);
        this.httpCode = httpCode;
        this.retryable = retryable;
        this.authFailure = authFailure;
    }

    public static ApiException network(Throwable cause) {
        return new ApiException("网络错误: " + cause, 0, true, false, cause);
    }

    public static ApiException http(int code, String body) {
        boolean auth = code == 401 || code == 403;
        boolean retryable = code == 408 || code == 425 || code == 429 || code >= 500;
        return new ApiException("HTTP " + code + ": " + trim(body), code, retryable && !auth, auth, null);
    }

    private static String trim(String body) {
        if (body == null) {
            return "";
        }
        String s = body.replace('\n', ' ');
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }
}
