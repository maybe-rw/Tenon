package io.github.tenon.core.agent;

public record AgentConfig(
        Integer maxOutputTokens,
        Double temperature,
        int maxTurns,
        RetryPolicy retry,
        CompressionPolicy compression,
        int maxToolResultChars) {

    public static final int DEFAULT_MAX_TURNS = 50;
    public static final int DEFAULT_MAX_TOOL_RESULT_CHARS = 30_000;

    public AgentConfig {
        if (maxTurns <= 0) {
            throw new IllegalArgumentException("maxTurns must be positive");
        }
        retry = retry == null ? RetryPolicy.DEFAULT : retry;
        compression = compression == null ? CompressionPolicy.DEFAULT : compression;
        if (maxToolResultChars <= 0) {
            throw new IllegalArgumentException("maxToolResultChars must be positive");
        }
    }

    public static AgentConfig defaults() {
        return new AgentConfig(
                null, null, DEFAULT_MAX_TURNS, RetryPolicy.DEFAULT, CompressionPolicy.DEFAULT, DEFAULT_MAX_TOOL_RESULT_CHARS);
    }

    public AgentConfig withMaxTurns(int maxTurns) {
        return new AgentConfig(maxOutputTokens, temperature, maxTurns, retry, compression, maxToolResultChars);
    }

    public AgentConfig withRetry(RetryPolicy retry) {
        return new AgentConfig(maxOutputTokens, temperature, maxTurns, retry, compression, maxToolResultChars);
    }

    public AgentConfig withCompression(CompressionPolicy compression) {
        return new AgentConfig(maxOutputTokens, temperature, maxTurns, retry, compression, maxToolResultChars);
    }

    public AgentConfig withMaxToolResultChars(int maxToolResultChars) {
        return new AgentConfig(maxOutputTokens, temperature, maxTurns, retry, compression, maxToolResultChars);
    }
}
