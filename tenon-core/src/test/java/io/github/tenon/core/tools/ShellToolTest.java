package io.github.tenon.core.tools;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.provider.AbortSignal;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;
import io.github.tenon.core.tool.ToolSessionState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class ShellToolTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    @TempDir
    Path tempDir;

    private ToolContext context(AbortSignal abort) {
        return new ToolContext(abort, tempDir, new ToolSessionState(), null);
    }

    private static ToolCall call(Object... pairs) {
        Map<String, Object> args = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            args.put((String) pairs[i], pairs[i + 1]);
        }
        return new ToolCall("call_1", "shell", MAPPER.writeValueAsString(args));
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    // Shell syntax differs between PowerShell and POSIX sh; select the equivalent command per platform.
    private static String sleepCommand() {
        return isWindows() ? "Start-Sleep -Seconds 5" : "sleep 5";
    }

    @Test
    void runsCommandAndCapturesOutput() {
        ShellTool tool = new ShellTool();

        ToolResult result = tool.execute(call("command", "echo hello"), context(AbortSignal.NONE));

        assertFalse(result.isError(), result.text());
        assertTrue(result.text().contains("hello"), result.text());
    }

    @Test
    void reportsNonZeroExitCodeAsError() {
        ShellTool tool = new ShellTool();

        ToolResult result = tool.execute(call("command", "exit 7"), context(AbortSignal.NONE));

        assertTrue(result.isError());
        assertTrue(result.text().contains("[exit code: 7]"), result.text());
    }

    @Test
    void killsCommandOnTimeout() {
        ShellTool tool = new ShellTool();
        long started = System.nanoTime();

        ToolResult result = tool.execute(
                call("command", sleepCommand(), "timeout", 200), context(AbortSignal.NONE));
        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;

        assertTrue(result.isError());
        assertTrue(result.text().contains("timed out"), result.text());
        assertTrue(elapsedMillis < 4000, "timeout took too long: " + elapsedMillis + "ms");
    }

    @Test
    void killsCommandOnAbort() throws Exception {
        ShellTool tool = new ShellTool();
        AtomicBoolean aborted = new AtomicBoolean(false);
        Thread aborter = Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(150);
            } catch (InterruptedException ignored) {
                return;
            }
            aborted.set(true);
        });
        long started = System.nanoTime();

        ToolResult result = tool.execute(call("command", sleepCommand(), "timeout", 10_000), context(aborted::get));
        aborter.join();
        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;

        assertTrue(result.isError());
        assertTrue(result.text().contains("aborted"), result.text());
        assertTrue(elapsedMillis < 4000, "abort took too long: " + elapsedMillis + "ms");
    }

    @Test
    void rejectsMissingWorkingDirectory() {
        ShellTool tool = new ShellTool();

        ToolResult result = tool.execute(
                call("command", "echo hi", "cwd", "does-not-exist"), context(AbortSignal.NONE));

        assertTrue(result.isError());
        assertTrue(result.text().contains("Working directory not found"), result.text());
    }
}
