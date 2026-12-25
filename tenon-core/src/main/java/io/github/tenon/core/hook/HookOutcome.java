package io.github.tenon.core.hook;

public record HookOutcome(boolean blocked, String output, int exitCode, boolean timedOut) {

    public static HookOutcome ok(String output) {
        return new HookOutcome(false, output == null ? "" : output, 0, false);
    }

    public static HookOutcome blocked(String output, int exitCode, boolean timedOut) {
        return new HookOutcome(true, output == null ? "" : output, exitCode, timedOut);
    }
}
