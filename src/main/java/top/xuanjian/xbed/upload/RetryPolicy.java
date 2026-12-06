package top.xuanjian.xbed.upload;

/**
 * 指数退避策略（纯函数，便于单元测试）。
 * delay(n) = min(initial * 2^(n-1), max)，n 从 1 开始。
 */
public final class RetryPolicy {

    private final long initialMs;
    private final long maxMs;
    private final int maxAttempts;

    public RetryPolicy(long initialMs, long maxMs, int maxAttempts) {
        this.initialMs = Math.max(100L, initialMs);
        this.maxMs = Math.max(this.initialMs, maxMs);
        this.maxAttempts = Math.max(1, maxAttempts);
    }

    public long delayFor(int attempt) {
        if (attempt <= 1) {
            return initialMs;
        }
        long delay = initialMs;
        for (int i = 1; i < attempt; i++) {
            if (delay >= maxMs) {
                return maxMs;
            }
            delay *= 2L;
        }
        return Math.min(delay, maxMs);
    }

    public int maxAttempts() {
        return maxAttempts;
    }

    public boolean exhausted(int attemptsUsed) {
        return attemptsUsed >= maxAttempts;
    }
}
