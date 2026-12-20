package io.github.tenon.core.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.provider.AbortSignal;
import io.github.tenon.core.tool.AskUserOption;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolRegistry;
import io.github.tenon.core.tool.ToolResult;
import io.github.tenon.core.tool.ToolSessionState;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class InteractionToolsTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private static ToolCall call(Tool tool, Object args) {
        return new ToolCall("call_1", tool.name(), MAPPER.writeValueAsString(args));
    }

    private static ToolContext context(ToolSessionState session, java.util.function.BiFunction<String, List<AskUserOption>, String> askUser) {
        return new ToolContext(AbortSignal.NONE, null, session, askUser == null ? null : askUser::apply);
    }

    @Test
    void todoWriteReplacesListAndClearsWhenAllCompleted() {
        TodoWriteTool tool = new TodoWriteTool();
        ToolSessionState session = new ToolSessionState();

        ToolResult updated = tool.execute(
                call(tool, Map.of(
                        "explanation", "starting",
                        "todos", List.of(
                                Map.of("content", "Read code", "activeForm", "Reading code", "status", "in_progress"),
                                Map.of("content", "Run tests", "status", "pending")))),
                context(session, null));

        assertFalse(updated.isError(), updated.text());
        assertEquals(2, session.todos().size());
        assertEquals("Read code", session.todos().get(0).content());
        assertEquals("in_progress", session.todos().get(0).status());
        assertEquals("pending", session.todos().get(1).status());
        assertTrue(updated.text().contains("[in_progress] Read code"));

        ToolResult cleared = tool.execute(
                call(tool, Map.of("todos", List.of(
                        Map.of("content", "Read code", "status", "completed"),
                        Map.of("content", "Run tests", "status", "completed")))),
                context(session, null));
        assertFalse(cleared.isError(), cleared.text());
        assertTrue(cleared.text().contains("cleared"), cleared.text());
        assertTrue(session.todos().isEmpty());

        ToolResult invalid = tool.execute(
                call(tool, Map.of("todos", List.of(Map.of("content", "x", "status", "bogus")))),
                context(session, null));
        assertTrue(invalid.isError());
        assertTrue(invalid.text().contains("Invalid todo status"));
    }

    @Test
    void planModeToolsToggleSessionState() {
        EnterPlanModeTool enter = new EnterPlanModeTool();
        ExitPlanModeTool exit = new ExitPlanModeTool();
        ToolSessionState session = new ToolSessionState();

        ToolResult entered = enter.execute(call(enter, Map.of("topic", "refactor-core")), context(session, null));
        assertFalse(entered.isError(), entered.text());
        assertTrue(session.planMode());
        assertTrue(entered.text().contains("refactor-core"));

        ToolResult exited = exit.execute(call(exit, Map.of("plan", "1. Do it")), context(session, null));
        assertFalse(exited.isError(), exited.text());
        assertFalse(session.planMode());
        assertTrue(exited.text().contains("1. Do it"));
    }

    @Test
    void askUserDelegatesToHandlerAndValidatesOptions() {
        AskUserTool tool = new AskUserTool();
        AtomicReference<String> askedQuestion = new AtomicReference<>();
        List<AskUserOption> askedOptions = new ArrayList<>();
        Map<String, Object> args = Map.of(
                "question", "Which database?",
                "options", List.of(
                        Map.of("label", "Postgres (Recommended)", "description", "Relational"),
                        Map.of("label", "SQLite", "description", "Embedded")));

        ToolResult result = tool.execute(call(tool, args), context(new ToolSessionState(), (question, options) -> {
            askedQuestion.set(question);
            askedOptions.addAll(options);
            return "Postgres (Recommended)";
        }));

        assertFalse(result.isError(), result.text());
        assertEquals("Postgres (Recommended)", result.text());
        assertEquals("Which database?", askedQuestion.get());
        assertEquals(2, askedOptions.size());
        assertEquals("SQLite", askedOptions.get(1).label());

        ToolResult noHandler = tool.execute(call(tool, args), context(new ToolSessionState(), null));
        assertTrue(noHandler.isError());
        assertTrue(noHandler.text().contains("not available"));

        ToolResult tooFew = tool.execute(
                call(tool, Map.of("question", "Q?", "options", List.of(Map.of("label", "Only", "description", "x")))),
                context(new ToolSessionState(), (q, o) -> "x"));
        assertTrue(tooFew.isError());
        assertTrue(tooFew.text().contains("between 2 and 4"));
    }

    @Test
    void builtinRegistryExposesExpectedTools() {
        ToolRegistry registry = BuiltinTools.registry();

        assertEquals(
                java.util.Set.of(
                        "readFile", "writeFile", "edit", "glob", "grep", "listDir", "shell",
                        "todoWrite", "enterPlanMode", "exitPlanMode", "askUser"),
                registry.names());
        assertEquals(11, registry.definitions().size());
        for (var definition : registry.definitions()) {
            assertEquals("object", definition.parametersSchema().get("type"), definition.name());
        }
        assertTrue(registry.find("writeFile").orElseThrow().writeTool());
        assertTrue(registry.find("edit").orElseThrow().writeTool());
        assertTrue(registry.find("shell").orElseThrow().writeTool());
        assertFalse(registry.find("readFile").orElseThrow().writeTool());
    }
}
