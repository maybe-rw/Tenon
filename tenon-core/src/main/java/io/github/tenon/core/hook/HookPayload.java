package io.github.tenon.core.hook;

public record HookPayload(
        String prompt, String toolName, String argumentsJson, String toolResult, Boolean toolError) {

    public static HookPayload prompt(String prompt) {
        return new HookPayload(prompt, null, null, null, null);
    }

    public static HookPayload tool(String toolName, String argumentsJson) {
        return new HookPayload(null, toolName, argumentsJson, null, null);
    }

    public static HookPayload toolResult(String toolName, String argumentsJson, String result, boolean error) {
        return new HookPayload(null, toolName, argumentsJson, result, error);
    }
}
