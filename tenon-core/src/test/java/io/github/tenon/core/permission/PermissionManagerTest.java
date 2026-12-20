package io.github.tenon.core.permission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.tenon.core.model.ToolCall;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class PermissionManagerTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    @TempDir
    Path tempDir;

    private static ToolCall call(String toolName, Map<String, Object> args) {
        return new ToolCall("call_1", toolName, MAPPER.writeValueAsString(args));
    }

    private static ToolCall shell(String command) {
        return call("shell", Map.of("command", command));
    }

    private static ToolCall writeFile(String filePath) {
        return call("writeFile", Map.of("filePath", filePath, "content", "x"));
    }

    @Test
    void classifiesToolAndShellPermissionLevels() {
        PermissionManager manager = new PermissionManager(tempDir, null);

        assertEquals(PermissionLevel.ALWAYS_ALLOW, manager.levelFor("readFile", "{}"));
        assertEquals(PermissionLevel.ALWAYS_ALLOW, manager.levelFor("glob", "{}"));
        assertEquals(PermissionLevel.ALWAYS_ALLOW, manager.levelFor("grep", "{}"));
        assertEquals(PermissionLevel.ALWAYS_ALLOW, manager.levelFor("listDir", "{}"));
        assertEquals(PermissionLevel.ALWAYS_ALLOW, manager.levelFor("todoWrite", "{}"));
        assertEquals(PermissionLevel.ALWAYS_ALLOW, manager.levelFor("enterPlanMode", "{}"));
        assertEquals(PermissionLevel.ALWAYS_ALLOW, manager.levelFor("exitPlanMode", "{}"));
        assertEquals(PermissionLevel.ALWAYS_ALLOW, manager.levelFor("askUser", "{}"));
        assertEquals(PermissionLevel.ASK, manager.levelFor("writeFile", "{}"));
        assertEquals(PermissionLevel.ASK, manager.levelFor("edit", "{}"));
        assertEquals(PermissionLevel.ASK, manager.levelFor("unknownTool", "{}"));
        assertEquals(PermissionLevel.ALWAYS_ALLOW, manager.levelFor("shell", "{\"command\":\"ls -la\"}"));
        assertEquals(PermissionLevel.ALWAYS_ALLOW, manager.levelFor("shell", "{\"command\":\"git status && ls\"}"));
        assertEquals(PermissionLevel.ASK, manager.levelFor("shell", "{\"command\":\"npm test\"}"));
        assertEquals(PermissionLevel.DENY, manager.levelFor("shell", "{\"command\":\"rm -rf build\"}"));
        assertEquals(PermissionLevel.DENY, manager.levelFor("shell", "{\"command\":\"git status && rm -rf build\"}"));
    }

    @Test
    void failsClosedWithoutPromptAndHonorsTrustMode() {
        AtomicInteger prompts = new AtomicInteger();
        PermissionManager noPrompt = new PermissionManager(tempDir, null);

        assertTrue(noPrompt.check(call("readFile", Map.of("filePath", "a.txt"))).approved());

        PermissionGateResult denied = noPrompt.check(writeFile("a.txt"));
        assertFalse(denied.approved());
        assertTrue(denied.message().contains("Permission required for tool writeFile"), denied.message());

        PermissionManager trusting = new PermissionManager(tempDir, request -> {
            prompts.incrementAndGet();
            return PermissionReply.allow();
        }, true);
        assertTrue(trusting.check(writeFile("a.txt")).approved());
        assertEquals(0, prompts.get());

        PermissionGateResult destructive = trusting.check(shell("rm -rf build"));
        assertFalse(destructive.approved());
        assertTrue(destructive.message().contains("destructive"), destructive.message());
        assertEquals(0, prompts.get());
    }

    @Test
    void promptDecisionsAllowDenyWithFeedbackAndAlwaysAllow() {
        AtomicInteger prompts = new AtomicInteger();
        PermissionReply[] next = {PermissionReply.allow()};
        PermissionManager manager = new PermissionManager(tempDir, request -> {
            prompts.incrementAndGet();
            return next[0];
        });

        assertTrue(manager.check(writeFile("a.txt")).approved());
        assertEquals(1, prompts.get());

        next[0] = PermissionReply.deny("use the CLI instead");
        PermissionGateResult denied = manager.check(writeFile("a.txt"));
        assertFalse(denied.approved());
        assertTrue(denied.message().contains("Permission denied for tool writeFile"));
        assertTrue(denied.message().contains("use the CLI instead"));
        assertEquals(2, prompts.get());

        next[0] = PermissionReply.allow();
        PermissionManager noTrust = new PermissionManager(tempDir, null);
        assertFalse(noTrust.check(writeFile("a.txt")).approved());
    }

    @Test
    void alwaysAllowPersistsRulesAndReloadsThem() throws IOException {
        AtomicInteger prompts = new AtomicInteger();
        PermissionManager manager = new PermissionManager(tempDir, request -> {
            prompts.incrementAndGet();
            return PermissionReply.alwaysAllow();
        });

        assertTrue(manager.check(writeFile("a.txt")).approved());
        assertEquals(1, prompts.get());
        assertTrue(Files.exists(tempDir.resolve(".tenon/permissions.json")));

        assertTrue(manager.check(writeFile("a.txt")).approved());
        assertEquals(1, prompts.get());
        assertEquals(1, manager.persistedRules().size());
        assertEquals(1, manager.sessionRules().size());

        PermissionManager reloaded = new PermissionManager(tempDir, null);
        assertTrue(reloaded.check(writeFile("a.txt")).approved());
        PermissionGateResult otherFile = reloaded.check(writeFile("b.txt"));
        assertFalse(otherFile.approved());
        assertTrue(reloaded.persistedRules().stream().anyMatch(rule -> rule.pattern().endsWith("a.txt")));
    }

    @Test
    void alwaysAllowForShellBuildsPrefixRulesForCompoundCommands() {
        AtomicInteger prompts = new AtomicInteger();
        PermissionManager manager = new PermissionManager(tempDir, request -> {
            prompts.incrementAndGet();
            return PermissionReply.alwaysAllow();
        });

        assertTrue(manager.check(shell("git status && npm test --watch")).approved());
        assertEquals(1, prompts.get());

        assertTrue(manager.check(shell("npm test")).approved());
        assertTrue(manager.check(shell("npm test --watch")).approved());
        assertTrue(manager.check(shell("git status && npm test")).approved());
        assertEquals(1, prompts.get());

        PermissionManager strict = new PermissionManager(tempDir, null);
        assertTrue(strict.check(shell("npm test")).approved());
        PermissionGateResult other = strict.check(shell("npm run build"));
        assertFalse(other.approved());
    }

    @Test
    void corruptPermissionFileIsIgnored() throws IOException {
        Path file = tempDir.resolve(".tenon/permissions.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{not json");

        PermissionManager manager = new PermissionManager(tempDir, null);

        assertTrue(manager.persistedRules().isEmpty());
        assertFalse(manager.check(writeFile("a.txt")).approved());
    }
}
