package io.github.tenon.core.agent;

public record CompressionPolicy(int contextWindowTokens, double threshold, int keepRecentTokens) {

    public static final CompressionPolicy DEFAULT = new CompressionPolicy(200_000, 0.8, 20_000);

    public CompressionPolicy {
        if (contextWindowTokens <= 0) {
            throw new IllegalArgumentException("contextWindowTokens must be positive");
        }
        if (threshold <= 0 || threshold > 1.0) {
            throw new IllegalArgumentException("threshold must be in (0, 1]");
        }
        if (keepRecentTokens < 0) {
            throw new IllegalArgumentException("keepRecentTokens must not be negative");
        }
    }

    public int thresholdTokens() {
        return Math.max(1, (int) Math.floor(contextWindowTokens * threshold));
    }
}
