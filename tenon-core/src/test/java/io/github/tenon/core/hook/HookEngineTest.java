package io.github.tenon.core.hook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HookEngineTest {

    @TempDir
    Path tempDir;

    private Path writeHooks(String json) throws Exception {
        Path file = tempDir.resolve(".tenon/hooks.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, json);
        return file;
    }

    @Test
    void missingAndCorruptConfigsAreTolerated() throws Exception {
        HookEngine missing = new HookEngine(tempDir, tempDir.resolve("home"));
        assertTrue(missing.isEmpty());
        assertFalse(missing.run(HookEvent.STOP, HookPayload.prompt("hi"), null).blocked());

        writeHooks("{not valid json");
        HookEngine corrupt = new HookEngine(tempDir, tempDir.resolve("home"));
        assertTrue(corrupt.isEmpty());
        HookOutcome outcome = corrupt.run(HookEvent.STOP, HookPayload.prompt("hi"), null);
        assertFalse(outcome.blocked());
        assertEquals("", outcome.output());
    }

    @Test
    void acceptsUtf8BomConfig() throws Exception {
        Path file = tempDir.resolve(".tenon/hooks.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "\uFEFF{\"Stop\": [\"echo bom-hook\"]}");
        HookEngine engine = new HookEngine(tempDir, tempDir.resolve("home"));

        HookOutcome outcome = engine.run(HookEvent.STOP, HookPayload.prompt("hi"), null);

        assertFalse(outcome.blocked(), outcome.output());
        assertTrue(outcome.output().contains("bom-hook"), outcome.output());
    }

    @Test
    void runsMatchingEventOnlyAndCapturesOutput() throws Exception {
        writeHooks("""
                {
                  "UserPromptSubmit": ["echo hook-output"],
                  "Stop": [{"command": "exit 1", "timeoutMs": 5000}]
                }
                """);
        HookEngine engine = new HookEngine(tempDir, tempDir.resolve("home"));

        HookOutcome submit = engine.run(HookEvent.USER_PROMPT_SUBMIT, HookPayload.prompt("hi"), null);
        assertFalse(submit.blocked());
        assertTrue(submit.output().contains("hook-output"), submit.output());

        HookOutcome preTool = engine.run(HookEvent.PRE_TOOL_USE, HookPayload.tool("readFile", "{}"), null);
        assertFalse(preTool.blocked());
        assertEquals("", preTool.output());
    }

    @Test
    void nonzeroExitBlocksAndReturnsOutput() throws Exception {
        writeHooks("""
                {"PreToolUse": ["echo blocked-reason; exit 3"]}
                """);
        HookEngine engine = new HookEngine(tempDir, tempDir.resolve("home"));

        HookOutcome outcome = engine.run(HookEvent.PRE_TOOL_USE, HookPayload.tool("shell", "{}"), null);

        assertTrue(outcome.blocked());
        assertEquals(3, outcome.exitCode());
        assertTrue(outcome.output().contains("blocked-reason"), outcome.output());
    }

    @Test
    void timeoutStopsSlowHook() throws Exception {
        writeHooks("""
                {"Stop": [{"command": "sleep 5", "timeoutMs": 200}]}
                """);
        HookEngine engine = new HookEngine(tempDir, tempDir.resolve("home"));
        long start = System.nanoTime();

        HookOutcome outcome = engine.run(HookEvent.STOP, HookPayload.prompt("hi"), null);

        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
        assertTrue(outcome.blocked(), outcome.toString());
        assertTrue(outcome.timedOut());
        assertTrue(elapsedMillis < 4000, "elapsed=" + elapsedMillis);
        assertTrue(outcome.output().contains("Hook timed out"), outcome.output());
    }

    @Test
    void passesEventAndPayloadThroughEnvironmentAndStdin() throws Exception {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        // The syntax for echoing environment variables and stdin differs between PowerShell and sh;
        // both branches assert the same hook contract (event name from env, payload JSON on stdin).
        String command = windows
                ? "Write-Output ($env:TENON_HOOK_EVENT + '|' + [Console]::In.ReadToEnd())"
                : "printf '%s|' \"$TENON_HOOK_EVENT\"; cat";
        writeHooks("""
                {"UserPromptSubmit": [{"command": %s, "timeoutMs": 10000}]}
                """.formatted(quote(command)));
        HookEngine engine = new HookEngine(tempDir, tempDir.resolve("home"));
        engine.setSessionId("session-123");

        HookOutcome outcome = engine.run(HookEvent.USER_PROMPT_SUBMIT, HookPayload.prompt("hello prompt"), null);

        assertFalse(outcome.blocked(), outcome.output());
        assertTrue(outcome.output().contains("UserPromptSubmit|"), outcome.output());
        assertTrue(outcome.output().contains("\"event\":\"UserPromptSubmit\""), outcome.output());
        assertTrue(outcome.output().contains("\"sessionId\":\"session-123\""), outcome.output());
        assertTrue(outcome.output().contains("\"prompt\":\"hello prompt\""), outcome.output());
    }

    @Test
    void mergesUserAndProjectConfigAndReloads() throws Exception {
        Path home = tempDir.resolve("home");
        Files.createDirectories(home);
        Files.writeString(home.resolve("hooks.json"), "{\"Stop\": [\"echo from-user\"]}");
        writeHooks("{\"Stop\": [\"echo from-project\"]}");
        HookEngine engine = new HookEngine(tempDir, home);

        HookOutcome outcome = engine.run(HookEvent.STOP, HookPayload.prompt("hi"), null);

        assertFalse(outcome.blocked());
        assertTrue(outcome.output().contains("from-user"), outcome.output());
        assertTrue(outcome.output().contains("from-project"), outcome.output());

        writeHooks("{}");
        Files.writeString(home.resolve("hooks.json"), "{}");
        engine.reload();
        assertTrue(engine.isEmpty());
        assertFalse(engine.run(HookEvent.STOP, HookPayload.prompt("hi"), null).output().contains("from-"));
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
