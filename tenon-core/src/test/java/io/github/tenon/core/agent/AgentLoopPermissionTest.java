package io.github.tenon.core.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.FinishReason;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.permission.PermissionManager;
import io.github.tenon.core.permission.PermissionReply;
import io.github.tenon.core.provider.ChatRequest;
import io.github.tenon.core.tools.BuiltinTools;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class AgentLoopPermissionTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    @TempDir
    Path tempDir;

    private static String args(Object... pairs) {
        java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return MAPPER.writeValueAsString(map);
    }

    private static List<String> toolNames(ChatRequest request) {
        return request.tools().stream().map(tool -> tool.name()).toList();
    }

    @Test
    void writesFileThroughLoopWhenPermissionPromptAllows() throws IOException {
        AtomicInteger prompts = new AtomicInteger();
        PermissionManager permissions = new PermissionManager(tempDir, request -> {
            prompts.incrementAndGet();
            return PermissionReply.allow();
        });
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(
                        Usage.ZERO,
                        new ToolCall("c1", "writeFile", args("filePath", "note.txt", "content", "hello")))
                .thenText("done");
        AgentLoop loop = new AgentLoop(
                model,
                BuiltinTools.registry(),
                AgentConfig.defaults(),
                new AgentEnvironment(tempDir, permissions, null));
        LoopState state = new LoopState("sys");

        AgentResult result = loop.run("write note", state);

        assertEquals("done", result.text());
        assertEquals(FinishReason.STOP, result.finishReason());
        assertEquals(1, prompts.get());
        assertEquals("hello", Files.readString(tempDir.resolve("note.txt")));
        ToolResultMessage toolResult = assertInstanceOf(ToolResultMessage.class, state.messages().get(2));
        assertFalse(toolResult.isError());
        assertTrue(toolResult.isError() == false && toolResult.toolName().equals("writeFile"));
    }

    @Test
    void deniesWriteWithoutPromptAndFeedsErrorBackToModel() throws IOException {
        PermissionManager permissions = new PermissionManager(tempDir, null);
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(
                        Usage.ZERO,
                        new ToolCall("c1", "writeFile", args("filePath", "blocked.txt", "content", "no")))
                .thenText("cannot write");
        AgentLoop loop = new AgentLoop(
                model,
                BuiltinTools.registry(),
                AgentConfig.defaults(),
                new AgentEnvironment(tempDir, permissions, null));
        LoopState state = new LoopState("sys");

        AgentResult result = loop.run("write blocked", state);

        assertEquals("cannot write", result.text());
        assertFalse(Files.exists(tempDir.resolve("blocked.txt")));
        ToolResultMessage toolResult = assertInstanceOf(ToolResultMessage.class, state.messages().get(2));
        assertTrue(toolResult.isError());
        assertTrue(text(toolResult).contains("Permission required for tool writeFile"), text(toolResult));
        assertEquals(2, model.requests().size());
    }

    @Test
    void denialFeedbackIsIncludedInToolResult() throws IOException {
        PermissionManager permissions = new PermissionManager(tempDir, request -> PermissionReply.deny("not now"));
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(
                        Usage.ZERO,
                        new ToolCall("c1", "writeFile", args("filePath", "x.txt", "content", "x")))
                .thenText("ok");
        AgentLoop loop = new AgentLoop(
                model,
                BuiltinTools.registry(),
                AgentConfig.defaults(),
                new AgentEnvironment(tempDir, permissions, null));
        LoopState state = new LoopState("sys");

        loop.run("write", state);

        assertFalse(Files.exists(tempDir.resolve("x.txt")));
        ToolResultMessage toolResult = assertInstanceOf(ToolResultMessage.class, state.messages().get(2));
        assertTrue(toolResult.isError());
        assertTrue(text(toolResult).contains("Permission denied for tool writeFile: not now"), text(toolResult));
    }

    @Test
    void readFileIsAutoAllowedRelativeToWorkingDirectory() throws IOException {
        Files.writeString(tempDir.resolve("readme.txt"), "content here");
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(Usage.ZERO, new ToolCall("c1", "readFile", args("filePath", "readme.txt")))
                .thenText("read it");
        AgentLoop loop = new AgentLoop(
                model,
                BuiltinTools.registry(),
                AgentConfig.defaults(),
                new AgentEnvironment(tempDir, new PermissionManager(tempDir, null), null));
        LoopState state = new LoopState("sys");

        AgentResult result = loop.run("read", state);

        assertEquals("read it", result.text());
        ToolResultMessage toolResult = assertInstanceOf(ToolResultMessage.class, state.messages().get(2));
        assertFalse(toolResult.isError());
        assertTrue(text(toolResult).contains("content here"), text(toolResult));
    }

    @Test
    void planModeFiltersWriteToolsAndRejectsWrites() throws IOException {
        PermissionManager permissions = new PermissionManager(tempDir, null, true);
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(Usage.ZERO, new ToolCall("c1", "enterPlanMode", "{}"))
                .thenToolCalls(
                        Usage.ZERO,
                        new ToolCall("c2", "writeFile", args("filePath", "planned.txt", "content", "x")))
                .thenText("planning done");
        AgentLoop loop = new AgentLoop(
                model,
                BuiltinTools.registry(),
                AgentConfig.defaults(),
                new AgentEnvironment(tempDir, permissions, null));
        LoopState state = new LoopState("sys");

        AgentResult result = loop.run("plan", state);

        assertEquals("planning done", result.text());
        assertTrue(state.toolState().planMode());
        assertFalse(Files.exists(tempDir.resolve("planned.txt")));
        List<String> secondRequestTools = toolNames(model.requests().get(1));
        assertTrue(secondRequestTools.contains("readFile"));
        assertTrue(secondRequestTools.contains("enterPlanMode"));
        assertTrue(secondRequestTools.contains("exitPlanMode"));
        assertFalse(secondRequestTools.contains("writeFile"));
        assertFalse(secondRequestTools.contains("edit"));
        assertFalse(secondRequestTools.contains("shell"));
        ToolResultMessage writeResult = assertInstanceOf(ToolResultMessage.class, state.messages().get(4));
        assertEquals("writeFile", writeResult.toolName());
        assertTrue(writeResult.isError());
        assertTrue(text(writeResult).contains("not available in plan mode"), text(writeResult));
    }

    @Test
    void exitPlanModeRestoresWriteTools() throws IOException {
        PermissionManager permissions = new PermissionManager(tempDir, null, true);
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(Usage.ZERO, new ToolCall("c1", "enterPlanMode", "{}"))
                .thenToolCalls(Usage.ZERO, new ToolCall("c2", "exitPlanMode", args("plan", "do it")))
                .thenToolCalls(
                        Usage.ZERO,
                        new ToolCall("c3", "writeFile", args("filePath", "after.txt", "content", "yes")))
                .thenText("done");
        AgentLoop loop = new AgentLoop(
                model,
                BuiltinTools.registry(),
                AgentConfig.defaults(),
                new AgentEnvironment(tempDir, permissions, null));
        LoopState state = new LoopState("sys");

        AgentResult result = loop.run("plan then implement", state);

        assertEquals("done", result.text());
        assertFalse(state.toolState().planMode());
        assertEquals("yes", Files.readString(tempDir.resolve("after.txt")));
        assertTrue(toolNames(model.requests().get(2)).contains("writeFile"));
        AssistantMessage finalAssistant = assertInstanceOf(AssistantMessage.class, state.messages().getLast());
        assertTrue(finalAssistant.toolCalls().isEmpty());
    }

    @Test
    void askUserUsesEnvironmentHandler() {
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(
                        Usage.ZERO,
                        new ToolCall(
                                "c1",
                                "askUser",
                                args(
                                        "question", "Pick one?",
                                        "options", List.of(
                                                java.util.Map.of("label", "A (Recommended)", "description", "first"),
                                                java.util.Map.of("label", "B", "description", "second")))))
                .thenText("answer received");
        AgentLoop loop = new AgentLoop(
                model,
                BuiltinTools.registry(),
                AgentConfig.defaults(),
                new AgentEnvironment(tempDir, new PermissionManager(tempDir, null), (question, options) -> {
                    assertEquals("Pick one?", question);
                    assertEquals(2, options.size());
                    return "A (Recommended)";
                }));
        LoopState state = new LoopState("sys");

        loop.run("ask", state);

        ToolResultMessage toolResult = assertInstanceOf(ToolResultMessage.class, state.messages().get(2));
        assertFalse(toolResult.isError());
        assertEquals("A (Recommended)", text(toolResult));
    }

    private static String text(ToolResultMessage message) {
        return message.content().stream()
                .filter(io.github.tenon.core.model.TextPart.class::isInstance)
                .map(part -> ((io.github.tenon.core.model.TextPart) part).text())
                .reduce("", String::concat);
    }
}
