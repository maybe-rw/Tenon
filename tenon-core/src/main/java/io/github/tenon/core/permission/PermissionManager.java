package io.github.tenon.core.permission;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tools.ShellCommands;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

public final class PermissionManager {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private static final Set<String> ALWAYS_ALLOW_TOOLS = Set.of(
            "readFile",
            "glob",
            "grep",
            "listDir",
            "askUser",
            "todoWrite",
            "enterPlanMode",
            "exitPlanMode",
            "skill");

    private final Path workingDirectory;
    private final PermissionPrompt prompt;
    private final boolean trustMode;
    private final PermissionStore store;
    private final List<PermissionRule> persistedRules;
    private final List<PermissionRule> sessionRules = new ArrayList<>();

    public PermissionManager(Path workingDirectory, PermissionPrompt prompt, boolean trustMode) {
        this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
        this.prompt = prompt;
        this.trustMode = trustMode;
        this.store = new PermissionStore(this.workingDirectory);
        this.persistedRules = new ArrayList<>(store.load());
    }

    public PermissionManager(Path workingDirectory, PermissionPrompt prompt) {
        this(workingDirectory, prompt, false);
    }

    public PermissionLevel levelFor(String toolName, String argumentsJson) {
        if (ALWAYS_ALLOW_TOOLS.contains(toolName)) {
            return PermissionLevel.ALWAYS_ALLOW;
        }
        if ("writeFile".equals(toolName) || "edit".equals(toolName)) {
            return PermissionLevel.ASK;
        }
        if ("shell".equals(toolName)) {
            return classifyShell(commandOf(argumentsJson));
        }
        return PermissionLevel.ASK;
    }

    public PermissionGateResult check(ToolCall call) {
        PermissionLevel level = levelFor(call.name(), call.argumentsJson());
        if (level == PermissionLevel.DENY) {
            return PermissionGateResult.deny("Permission denied: destructive command");
        }
        if (level == PermissionLevel.ALWAYS_ALLOW || trustMode) {
            return PermissionGateResult.allow();
        }
        if (matchesRules(call)) {
            return PermissionGateResult.allow();
        }
        if (prompt == null) {
            return PermissionGateResult.deny(
                    "Permission required for tool " + call.name() + " (no interactive prompt available)");
        }
        PermissionReply reply;
        try {
            reply = prompt.ask(new PermissionRequest(call.id(), call.name(), call.argumentsJson(), level));
        } catch (RuntimeException e) {
            return PermissionGateResult.deny("Permission prompt failed: " + e.getMessage());
        }
        if (reply == null) {
            return PermissionGateResult.deny("Permission denied for tool " + call.name());
        }
        return switch (reply.choice()) {
            case ALLOW -> PermissionGateResult.allow();
            case ALWAYS_ALLOW -> {
                rememberRules(call);
                yield PermissionGateResult.allow();
            }
            case DENY -> {
                String feedback = reply.feedback();
                String message = "Permission denied for tool " + call.name();
                if (feedback != null && !feedback.isBlank()) {
                    message += ": " + feedback;
                }
                yield PermissionGateResult.deny(message);
            }
        };
    }

    public List<PermissionRule> persistedRules() {
        return List.copyOf(persistedRules);
    }

    public List<PermissionRule> sessionRules() {
        return List.copyOf(sessionRules);
    }

    private static PermissionLevel classifyShell(String command) {
        if (command == null || command.isBlank()) {
            return PermissionLevel.ASK;
        }
        if (ShellCommands.isDestructive(command)) {
            return PermissionLevel.DENY;
        }
        List<String> subCommands = ShellCommands.split(command);
        if (subCommands.isEmpty()) {
            return PermissionLevel.ASK;
        }
        if (subCommands.stream().anyMatch(ShellCommands::isDestructive)) {
            return PermissionLevel.DENY;
        }
        if (subCommands.stream().allMatch(ShellCommands::isReadOnly)) {
            return PermissionLevel.ALWAYS_ALLOW;
        }
        return PermissionLevel.ASK;
    }

    private boolean matchesRules(ToolCall call) {
        List<PermissionRule> all = new ArrayList<>(persistedRules);
        all.addAll(sessionRules);
        if (all.isEmpty()) {
            return false;
        }
        if ("shell".equals(call.name())) {
            String command = commandOf(call.argumentsJson());
            if (command == null || command.isBlank()) {
                return false;
            }
            List<String> subCommands = ShellCommands.split(command);
            if (subCommands.isEmpty()) {
                return false;
            }
            List<String> shellPatterns = all.stream()
                    .filter(rule -> "shell".equals(rule.toolName()))
                    .map(PermissionRule::pattern)
                    .toList();
            if (shellPatterns.isEmpty()) {
                return false;
            }
            for (String sub : subCommands) {
                if (ShellCommands.isReadOnly(sub) && !ShellCommands.isDestructive(sub)) {
                    continue;
                }
                boolean matched = shellPatterns.stream()
                        .anyMatch(pattern -> "*".equals(pattern) || ShellCommands.matchesRulePrefix(sub, pattern));
                if (!matched) {
                    return false;
                }
            }
            return true;
        }
        if ("writeFile".equals(call.name()) || "edit".equals(call.name())) {
            String resolved = resolvedFilePath(call.argumentsJson());
            if (resolved == null) {
                return false;
            }
            return all.stream()
                    .filter(rule -> rule.toolName().equals(call.name()))
                    .anyMatch(rule -> "*".equals(rule.pattern()) || rule.pattern().equals(resolved));
        }
        return all.stream().anyMatch(rule -> rule.toolName().equals(call.name()) && "*".equals(rule.pattern()));
    }

    private void rememberRules(ToolCall call) {
        List<PermissionRule> newRules = buildRules(call);
        Set<PermissionRule> mergedSession = new LinkedHashSet<>(sessionRules);
        mergedSession.addAll(newRules);
        sessionRules.clear();
        sessionRules.addAll(mergedSession);

        Set<PermissionRule> mergedPersisted = new LinkedHashSet<>(persistedRules);
        boolean changed = mergedPersisted.addAll(newRules);
        if (changed) {
            persistedRules.clear();
            persistedRules.addAll(mergedPersisted);
            try {
                store.save(persistedRules);
            } catch (IOException ignored) {
                // session rules still apply even if persistence fails
            }
        }
    }

    private List<PermissionRule> buildRules(ToolCall call) {
        if ("shell".equals(call.name())) {
            String command = commandOf(call.argumentsJson());
            if (command != null && !command.isBlank()) {
                List<String> prefixes = ShellCommands.rulePrefixes(command);
                if (!prefixes.isEmpty()) {
                    return prefixes.stream().map(prefix -> new PermissionRule("shell", prefix)).toList();
                }
            }
            return List.of(new PermissionRule("shell", "*"));
        }
        if ("writeFile".equals(call.name()) || "edit".equals(call.name())) {
            String resolved = resolvedFilePath(call.argumentsJson());
            if (resolved != null) {
                return List.of(new PermissionRule(call.name(), resolved));
            }
        }
        return List.of(new PermissionRule(call.name(), "*"));
    }

    private String resolvedFilePath(String argumentsJson) {
        JsonNode root = parseArgs(argumentsJson);
        JsonNode filePathNode = root.get("filePath");
        if (filePathNode == null || !filePathNode.isString() || filePathNode.stringValue().isBlank()) {
            return null;
        }
        try {
            Path path = Path.of(filePathNode.stringValue());
            if (!path.isAbsolute()) {
                path = workingDirectory.resolve(path);
            }
            return path.toAbsolutePath().normalize().toString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String commandOf(String argumentsJson) {
        JsonNode node = parseArgs(argumentsJson).get("command");
        return node != null && node.isString() ? node.stringValue() : null;
    }

    private static JsonNode parseArgs(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return MAPPER.createObjectNode();
        }
        try {
            JsonNode node = MAPPER.readTree(argumentsJson);
            return node != null && node.isObject() ? node : MAPPER.createObjectNode();
        } catch (RuntimeException e) {
            return MAPPER.createObjectNode();
        }
    }
}
