package io.github.tenon.core.tools;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;

public final class ShellTool implements Tool {

    private static final int DEFAULT_TIMEOUT_MS = 120_000;
    private static final int MAX_OUTPUT_CHARS = 256_000;

    @Override
    public String name() {
        return "shell";
    }

    @Override
    public String description() {
        return "Execute a shell command in the project directory. Uses PowerShell on Windows and sh on POSIX systems.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "command", Map.of("type", "string", "description", "The command to execute"),
                        "timeout", Map.of(
                                "type", "integer",
                                "minimum", 1,
                                "description", "Hard timeout in milliseconds (default " + DEFAULT_TIMEOUT_MS + ")"),
                        "cwd", Map.of("type", "string", "description", "Working directory, relative to the project directory")),
                "required", List.of("command"));
    }

    @Override
    public boolean writeTool() {
        return true;
    }

    @Override
    public ToolResult execute(ToolCall call, ToolContext context) {
        Process process = null;
        try {
            ToolArgs args = ToolArgs.of(call);
            String command = args.requireString("command");
            Integer timeoutArg = args.optionalInt("timeout");
            long timeoutMs = timeoutArg == null ? DEFAULT_TIMEOUT_MS : timeoutArg;
            if (timeoutMs <= 0) {
                throw new IllegalArgumentException("timeout must be positive");
            }
            String cwdArg = args.optionalString("cwd");
            Path workingDir = cwdArg == null
                    ? context.workingDirectory()
                    : ToolFiles.resolve(context.workingDirectory(), cwdArg);
            if (!Files.isDirectory(workingDir)) {
                return ToolResult.error("Working directory not found: " + workingDir);
            }
            if (context.abortSignal().isAborted()) {
                return ToolResult.error("Command aborted");
            }

            List<String> commandLine = ShellProvider.commandLine(command);
            process = new ProcessBuilder(commandLine)
                    .directory(workingDir.toFile())
                    .redirectErrorStream(true)
                    .start();

            StringBuilder output = new StringBuilder();
            int[] totalChars = {0};
            Process finalProcess = process;
            Thread readerThread = Thread.ofVirtual().name("tenon-shell-reader").start(() -> {
                try (Reader reader = new InputStreamReader(finalProcess.getInputStream(), StandardCharsets.UTF_8)) {
                    char[] buffer = new char[4096];
                    int read;
                    while ((read = reader.read(buffer)) != -1) {
                        synchronized (output) {
                            for (int i = 0; i < read; i++) {
                                if (totalChars[0] < MAX_OUTPUT_CHARS) {
                                    output.append(buffer[i]);
                                }
                                totalChars[0]++;
                            }
                        }
                    }
                } catch (IOException ignored) {
                    // process ended or stream closed
                }
            });

            long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
            while (!process.waitFor(50, TimeUnit.MILLISECONDS)) {
                if (context.abortSignal().isAborted()) {
                    killTree(process);
                    readerThread.join(1000);
                    return ToolResult.error(withPartial(output, "Command aborted"));
                }
                if (System.nanoTime() >= deadline) {
                    killTree(process);
                    readerThread.join(1000);
                    return ToolResult.error(withPartial(output, "Command timed out after " + timeoutMs + " ms"));
                }
            }
            readerThread.join(2000);

            String text;
            synchronized (output) {
                text = output.toString();
            }
            if (totalChars[0] > MAX_OUTPUT_CHARS) {
                text += "\n... [output truncated at " + MAX_OUTPUT_CHARS + " chars]";
            }
            int exitCode = process.exitValue();
            if (exitCode == 0) {
                return ToolResult.ofText(text.isEmpty() ? "(no output)" : text);
            }
            String suffix = "[exit code: " + exitCode + "]";
            return ToolResult.error(text.isEmpty() ? suffix : text + "\n" + suffix);
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) {
                killTree(process);
            }
            return ToolResult.error("Command interrupted");
        } catch (IOException e) {
            if (process != null) {
                killTree(process);
            }
            return ToolResult.error("Failed to start command: " + e.getMessage());
        }
    }

    private static String withPartial(StringBuilder output, String suffix) {
        String text;
        synchronized (output) {
            text = output.toString();
        }
        return text.isEmpty() ? suffix : text + "\n" + suffix;
    }

    private static void killTree(Process process) {
        try {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (RuntimeException ignored) {
            // best effort
        }
        process.destroyForcibly();
        try {
            process.waitFor(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
