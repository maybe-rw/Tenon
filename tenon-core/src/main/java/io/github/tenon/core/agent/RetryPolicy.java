package io.github.tenon.core.agent;

public record RetryPolicy(int maxRetries, long initialDelayMillis, long maxDelayMillis) {

    public static final RetryPolicy DEFAULT = new RetryPolicy(3, 500, 8_000);

    public RetryPolicy {
        if (maxRetries < 0) {
            throw new IllegalArgumentException("maxRetries must not be negative");
        }
        if (initialDelayMillis < 0 || maxDelayMillis < 0) {
            throw new IllegalArgumentException("retry delays must not be negative");
        }
        if (maxDelayMillis < initialDelayMillis) {
            throw new IllegalArgumentException("maxDelayMillis must be >= initialDelayMillis");
        }
    }

    public long delayForAttempt(int attempt) {
        long delay = initialDelayMillis;
        for (int i = 0; i < attempt && delay < maxDelayMillis; i++) {
            delay = delay > maxDelayMillis / 2 ? maxDelayMillis : delay * 2;
        }
        return Math.min(delay, maxDelayMillis);
    }
}
