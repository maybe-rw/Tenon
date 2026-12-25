package io.github.tenon.core.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.tenon.core.hook.HookEngine;
import io.github.tenon.core.hook.HookEvent;
import io.github.tenon.core.model.FinishReason;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.SystemMessage;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.permission.PermissionManager;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolRegistry;
import io.github.tenon.core.tool.ToolResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AgentLoopHookTest {

    @TempDir
    Path tempDir;

    private HookEngine writeHooks(String json) throws Exception {
        Path file = tempDir.resolve(".tenon/hooks.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, json);
        return new HookEngine(tempDir, tempDir.resolve("home"));
    }

    private static Tool echoTool(AtomicBoolean invoked) {
        return new Tool() {
            @Override
            public String name() {
                return "echo";
            }

            @Override
            public String description() {
                return "echo";
            }

            @Override
            public Map<String, Object> inputSchema() {
                return Map.of("type", "object");
            }

            @Override
            public ToolResult execute(ToolCall call, ToolContext context) {
                if (invoked != null) {
                    invoked.set(true);
                }
                return ToolResult.ofText("tool-output");
            }
        };
    }

    private AgentLoop loop(ScriptedModel model, ToolRegistry registry, HookEngine hooks) {
        AgentEnvironment environment = new AgentEnvironment(tempDir, null, null, hooks);
        return new AgentLoop(model, registry, AgentConfig.defaults(), environment);
    }

    @Test
    void userPromptSubmitHookCanBlockBeforeModelRuns() throws Exception {
        HookEngine hooks = writeHooks("{\"UserPromptSubmit\": [\"echo rejected; exit 1\"]}");
        ScriptedModel model = new ScriptedModel();
        AgentLoop loop = loop(model, new ToolRegistry(), hooks);
        LoopState state = new LoopState("prompt");
        List<AgentEvent> events = new ArrayList<>();

        AgentResult result = loop.run("do something", state, events::add);

        assertEquals(FinishReason.OTHER, result.finishReason());
        assertTrue(result.text().contains("UserPromptSubmit"), result.text());
        assertTrue(result.text().contains("rejected"), result.text());
        assertTrue(state.messages().isEmpty());
        assertTrue(model.requests().isEmpty());
        assertTrue(events.stream().anyMatch(AgentEvent.HookBlocked.class::isInstance));
    }

    @Test
    void userPromptSubmitHookOutputIsInjectedAsContext() throws Exception {
        HookEngine hooks = writeHooks("{\"UserPromptSubmit\": [\"echo extra-context\"]}");
        ScriptedModel model = new ScriptedModel().thenText("ok");
        AgentLoop loop = loop(model, new ToolRegistry(), hooks);
        LoopState state = new LoopState("prompt");

        AgentResult result = loop.run("hello", state);

        assertEquals("ok", result.text());
        List<Message> sent = model.requests().getFirst().messages();
        SystemMessage context = assertInstanceOf(SystemMessage.class, sent.getFirst());
        assertTrue(context.content().contains("extra-context"), context.content());
        assertEquals(2, sent.size());
    }

    @Test
    void preToolUseHookBlockPreventsToolExecution() throws Exception {
        HookEngine hooks = writeHooks("{\"PreToolUse\": [\"echo denied-by-hook; exit 1\"]}");
        AtomicBoolean invoked = new AtomicBoolean(false);
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(Usage.ZERO, new ToolCall("c1", "echo", "{}"))
                .thenText("handled");
        AgentLoop loop = loop(model, new ToolRegistry(List.of(echoTool(invoked))), hooks);
        LoopState state = new LoopState("prompt");

        AgentResult result = loop.run("run tool", state);

        assertEquals("handled", result.text());
        assertFalse(invoked.get());
        List<Message> secondRequest = model.requests().get(1).messages();
        ToolResultMessage toolResult = secondRequest.stream()
                .filter(ToolResultMessage.class::isInstance)
                .map(ToolResultMessage.class::cast)
                .findFirst()
                .orElseThrow();
        assertTrue(toolResult.isError());
        assertTrue(toolResult.toString().contains("denied-by-hook"), toolResult.toString());
        assertTrue(toolResult.toString().contains("PreToolUse"), toolResult.toString());
    }

    @Test
    void postToolUseHookOutputIsAppendedToToolResult() throws Exception {
        HookEngine hooks = writeHooks("{\"PostToolUse\": [\"echo post-note\"]}");
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(Usage.ZERO, new ToolCall("c1", "echo", "{}"))
                .thenText("done");
        AgentLoop loop = loop(model, new ToolRegistry(List.of(echoTool(null))), hooks);
        LoopState state = new LoopState("prompt");

        loop.run("run tool", state);

        List<Message> secondRequest = model.requests().get(1).messages();
        ToolResultMessage toolResult = secondRequest.stream()
                .filter(ToolResultMessage.class::isInstance)
                .map(ToolResultMessage.class::cast)
                .findFirst()
                .orElseThrow();
        assertFalse(toolResult.isError());
        assertTrue(toolResult.toString().contains("tool-output"), toolResult.toString());
        assertTrue(toolResult.toString().contains("post-note"), toolResult.toString());
    }

    @Test
    void stopHookOutputIsAddedAsSystemMessage() throws Exception {
        HookEngine hooks = writeHooks("{\"Stop\": [\"echo stop-note\"]}");
        ScriptedModel model = new ScriptedModel().thenText("done");
        AgentLoop loop = loop(model, new ToolRegistry(), hooks);
        LoopState state = new LoopState("prompt");

        loop.run("finish", state);

        Message last = state.messages().getLast();
        SystemMessage system = assertInstanceOf(SystemMessage.class, last);
        assertTrue(system.content().contains("stop-note"), system.content());
    }

    @Test
    void hooksCannotBypassPermissionDenial() throws Exception {
        HookEngine hooks = writeHooks("{\"PreToolUse\": [\"exit 7\"]}");
        PermissionManager permissions = new PermissionManager(tempDir, null);
        AgentEnvironment environment = new AgentEnvironment(tempDir, permissions, null, hooks);
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(Usage.ZERO, new ToolCall("c1", "writeFile", "{\"filePath\":\"x.txt\",\"content\":\"x\"}"))
                .thenText("after");
        AtomicBoolean invoked = new AtomicBoolean(false);
        Tool writeStub = new Tool() {
            @Override
            public String name() {
                return "writeFile";
            }

            @Override
            public String description() {
                return "stub";
            }

            @Override
            public Map<String, Object> inputSchema() {
                return Map.of("type", "object");
            }

            @Override
            public boolean writeTool() {
                return true;
            }

            @Override
            public ToolResult execute(ToolCall call, ToolContext context) {
                invoked.set(true);
                return ToolResult.ofText("should not run");
            }
        };
        AgentLoop loop = new AgentLoop(
                model, new ToolRegistry(List.of(writeStub)), AgentConfig.defaults(), environment);
        LoopState state = new LoopState("prompt");

        loop.run("write", state);

        assertFalse(invoked.get());
        ToolResultMessage toolResult = model.requests().get(1).messages().stream()
                .filter(ToolResultMessage.class::isInstance)
                .map(ToolResultMessage.class::cast)
                .findFirst()
                .orElseThrow();
        assertTrue(toolResult.isError());
        assertTrue(toolResult.toString().contains("Permission required"), toolResult.toString());
        assertFalse(toolResult.toString().contains("PreToolUse"), toolResult.toString());
    }
}
