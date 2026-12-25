package io.github.tenon.core.hook;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import io.github.tenon.core.provider.AbortSignal;
import io.github.tenon.core.tools.ShellProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

public final class HookEngine {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();
    private static final long DEFAULT_TIMEOUT_MS = 10_000;
    private static final int MAX_OUTPUT_CHARS = 64_000;

    public record HookCommand(String command, long timeoutMs) {}

    private final Path workingDirectory;
    private final Path userHome;
    private volatile Map<HookEvent, List<HookCommand>> hooks = Map.of();
    private volatile String sessionId = "";

    private HookEngine() {
        this.workingDirectory = Path.of("").toAbsolutePath().normalize();
        this.userHome = null;
        this.hooks = Map.of();
    }

    public HookEngine(Path workingDirectory, Path userHome) {
        this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
        this.userHome = userHome == null ? null : userHome.toAbsolutePath().normalize();
        reload();
    }

    public static HookEngine disabled() {
        return new HookEngine();
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId == null ? "" : sessionId;
    }

    public String sessionId() {
        return sessionId;
    }

    public synchronized void reload() {
        Map<HookEvent, List<HookCommand>> loaded = new EnumMap<>(HookEvent.class);
        if (userHome != null) {
            loadFile(userHome.resolve("hooks.json"), loaded);
        }
        loadFile(workingDirectory.resolve(".tenon").resolve("hooks.json"), loaded);
        Map<HookEvent, List<HookCommand>> immutable = new EnumMap<>(HookEvent.class);
        for (Map.Entry<HookEvent, List<HookCommand>> entry : loaded.entrySet()) {
            immutable.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.hooks = immutable;
    }

    public boolean isEmpty() {
        return hooks.isEmpty();
    }

    public HookOutcome run(HookEvent event, HookPayload payload, AbortSignal abort) {
        List<HookCommand> commands = hooks.getOrDefault(event, List.of());
        if (commands.isEmpty()) {
            return HookOutcome.ok("");
        }
        String contextJson = payloadJson(event, payload);
        StringBuilder output = new StringBuilder();
        int exitCode = 0;
        boolean timedOut = false;
        boolean aborted = false;
        for (HookCommand hook : commands) {
            if (abort != null && abort.isAborted()) {
                aborted = true;
                exitCode = -1;
                break;
            }
            ExecResult result = execute(hook, event, contextJson, abort);
            if (!result.output.isEmpty()) {
                if (output.length() > 0) {
                    output.append('\n');
                }
                output.append(result.output);
            }
            exitCode = result.exitCode;
            timedOut = result.timedOut;
            aborted = result.aborted;
            if (exitCode != 0 || timedOut || aborted) {
                break;
            }
        }
        boolean blocked = aborted || timedOut || exitCode != 0;
        String text = output.toString().strip();
        if (timedOut) {
            text = text.isEmpty() ? "Hook timed out" : text + "\nHook timed out";
        }
        if (aborted) {
            text = text.isEmpty() ? "Hook aborted" : text + "\nHook aborted";
        }
        if (blocked) {
            return HookOutcome.blocked(text, exitCode, timedOut);
        }
        return HookOutcome.ok(text);
    }

    private void loadFile(Path file, Map<HookEvent, List<HookCommand>> target) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        JsonNode root;
        try {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            if (content.startsWith("\uFEFF")) {
                content = content.substring(1);
            }
            if (content.isBlank()) {
                return;
            }
            root = MAPPER.readTree(content);
        } catch (IOException | RuntimeException e) {
            return;
        }
        if (root == null || !root.isObject()) {
            return;
        }
        JsonNode hooksNode = root.get("hooks");
        JsonNode container = hooksNode != null && hooksNode.isObject() ? hooksNode : root;
        for (HookEvent event : HookEvent.values()) {
            JsonNode entries = container.get(event.key());
            if (entries == null || !entries.isArray()) {
                continue;
            }
            List<HookCommand> list = target.computeIfAbsent(event, ignored -> new ArrayList<>());
            for (JsonNode entry : entries) {
                HookCommand command = parseCommand(entry);
                if (command != null) {
                    list.add(command);
                }
            }
        }
    }

    private static HookCommand parseCommand(JsonNode entry) {
        if (entry == null || entry.isNull()) {
            return null;
        }
        if (entry.isString()) {
            String command = entry.stringValue();
            return command.isBlank() ? null : new HookCommand(command, DEFAULT_TIMEOUT_MS);
        }
        if (!entry.isObject()) {
            return null;
        }
        JsonNode commandNode = entry.get("command");
        if (commandNode == null || !commandNode.isString() || commandNode.stringValue().isBlank()) {
            return null;
        }
        long timeoutMs = DEFAULT_TIMEOUT_MS;
        JsonNode timeoutNode = entry.get("timeoutMs");
        if (timeoutNode != null && timeoutNode.isNumber() && timeoutNode.intValue() > 0) {
            timeoutMs = timeoutNode.intValue();
        }
        return new HookCommand(commandNode.stringValue(), timeoutMs);
    }

    private String payloadJson(HookEvent event, HookPayload payload) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("event", event.key());
        map.put("workingDirectory", workingDirectory.toString());
        map.put("sessionId", sessionId);
        if (payload != null) {
            if (payload.prompt() != null) {
                map.put("prompt", payload.prompt());
            }
            if (payload.toolName() != null) {
                map.put("toolName", payload.toolName());
            }
            if (payload.argumentsJson() != null) {
                map.put("toolArguments", payload.argumentsJson());
            }
            if (payload.toolResult() != null) {
                map.put("toolResult", payload.toolResult());
            }
            if (payload.toolError() != null) {
                map.put("toolError", payload.toolError());
            }
        }
        try {
            return MAPPER.writeValueAsString(map);
        } catch (RuntimeException e) {
            return "{}";
        }
    }

    private ExecResult execute(HookCommand hook, HookEvent event, String contextJson, AbortSignal abort) {
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(ShellProvider.commandLine(hook.command()));
            builder.directory(workingDirectory.toFile());
            builder.redirectErrorStream(true);
            builder.environment().put("TENON_HOOK_EVENT", event.key());
            builder.environment().put("TENON_WORKING_DIRECTORY", workingDirectory.toString());
            builder.environment().put("TENON_SESSION_ID", sessionId);
            process = builder.start();
            try (OutputStream stdin = process.getOutputStream()) {
                stdin.write(contextJson.getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
                // hook may exit before reading stdin
            }

            StringBuilder output = new StringBuilder();
            int[] totalChars = {0};
            Process running = process;
            Thread reader = Thread.ofVirtual().name("tenon-hook-reader").start(() -> {
                try (Reader stream = new InputStreamReader(running.getInputStream(), StandardCharsets.UTF_8)) {
                    char[] buffer = new char[2048];
                    int read;
                    while ((read = stream.read(buffer)) != -1) {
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
                    // process ended
                }
            });

            long deadline = System.nanoTime() + hook.timeoutMs() * 1_000_000L;
            while (!process.waitFor(25, TimeUnit.MILLISECONDS)) {
                if (abort != null && abort.isAborted()) {
                    killTree(process);
                    reader.join(500);
                    return new ExecResult(collected(output, totalChars[0]), -1, false, true);
                }
                if (System.nanoTime() >= deadline) {
                    killTree(process);
                    reader.join(500);
                    return new ExecResult(collected(output, totalChars[0]), -1, true, false);
                }
            }
            reader.join(1000);
            return new ExecResult(collected(output, totalChars[0]), process.exitValue(), false, false);
        } catch (IOException e) {
            if (process != null) {
                killTree(process);
            }
            return new ExecResult("Failed to start hook: " + e.getMessage(), -1, false, false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) {
                killTree(process);
            }
            return new ExecResult("Hook interrupted", -1, false, true);
        }
    }

    private static String collected(StringBuilder output, int totalChars) {
        String text;
        synchronized (output) {
            text = output.toString();
        }
        if (totalChars > MAX_OUTPUT_CHARS) {
            text += "\n... [hook output truncated]";
        }
        return text;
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

    private record ExecResult(String output, int exitCode, boolean timedOut, boolean aborted) {}
}
