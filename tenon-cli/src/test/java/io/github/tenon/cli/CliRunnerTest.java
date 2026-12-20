package io.github.tenon.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import io.github.tenon.core.TenonVersion;
import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.UserMessage;
import io.github.tenon.core.provider.ProviderConfigException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class CliRunnerTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @TempDir
    Path tempDir;

    private PrintStream outStream() {
        return new PrintStream(out, true, StandardCharsets.UTF_8);
    }

    private PrintStream errStream() {
        return new PrintStream(err, true, StandardCharsets.UTF_8);
    }

    private CliRunner runner(String input, FakeModel model) {
        return new CliRunner(
                new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                outStream(),
                errStream(),
                tempDir,
                args -> new CliRunner.ModelBinding(model, "fake:model"));
    }

    private String outText() {
        return out.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private String errText() {
        return err.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String textOf(Message message) {
        if (message instanceof UserMessage user) {
            return ((TextPart) user.content().getFirst()).text();
        }
        if (message instanceof AssistantMessage assistant) {
            return assistant.content().stream()
                    .filter(TextPart.class::isInstance)
                    .map(part -> ((TextPart) part).text())
                    .reduce("", String::concat);
        }
        return "";
    }

    private static String args(Object... pairs) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return MAPPER.writeValueAsString(map);
    }

    @Test
    void versionPrintsVersionAndExitsZero() {
        int exitCode = runner("", new FakeModel()).run(new String[] {"--version"});

        assertEquals(0, exitCode);
        assertEquals("tenon " + TenonVersion.VERSION, outText().trim());
        assertEquals("", errText());
    }

    @Test
    void helpPrintsUsageAndExitsZero() {
        int exitCode = runner("", new FakeModel()).run(new String[] {"--help"});

        assertEquals(0, exitCode);
        assertTrue(outText().contains("Usage: tenon"));
        assertTrue(outText().contains("--print"));
        assertTrue(outText().contains("--model"));
    }

    @Test
    void rejectsInvalidInvocations() {
        assertEquals(2, runner("", new FakeModel()).run(new String[] {"--nope"}));
        assertTrue(errText().contains("Unknown option: --nope"));
    }

    @Test
    void printWithoutPromptOrUnexpectedPositionalExitsTwo() {
        assertEquals(2, runner("", new FakeModel()).run(new String[] {"--print"}));
        assertTrue(errText().contains("no prompt provided"));

        out.reset();
        err.reset();
        assertEquals(2, runner("", new FakeModel()).run(new String[] {"hello"}));
        assertTrue(errText().contains("unexpected arguments"));
    }

    @Test
    void resumeAndContinueReportNotAvailable() {
        assertEquals(2, runner("", new FakeModel()).run(new String[] {"--continue"}));
        assertTrue(errText().contains("session resume is not available yet"));

        err.reset();
        assertEquals(2, runner("", new FakeModel()).run(new String[] {"--resume", "abc"}));
        assertTrue(errText().contains("session resume is not available yet"));
    }

    @Test
    void printModeStreamsTextAndSendsSystemPrompt() {
        FakeModel model = new FakeModel().thenText("po", "ng");

        int exitCode = runner("", model).run(new String[] {"-p", "say hi"});

        assertEquals(0, exitCode);
        assertEquals("pong\n", outText());
        assertEquals("", errText());
        assertEquals(1, model.requests().size());
        assertEquals(1, model.requests().getFirst().messages().size());
        assertEquals("say hi", textOf(model.requests().getFirst().messages().getFirst()));
        assertTrue(model.requests().getFirst().systemPrompt().contains("Working directory: " + tempDir.toAbsolutePath().normalize()));
    }

    @Test
    void printModePromptsForPermissionAndWritesFile() throws Exception {
        FakeModel model = new FakeModel()
                .thenToolCalls(new ToolCall(
                        "c1", "writeFile", args("filePath", "note.txt", "content", "hello from cli")))
                .thenText("done");

        int exitCode = runner("y\n", model).run(new String[] {"-p", "write note"});

        assertEquals(0, exitCode);
        assertEquals("done\n", outText());
        assertTrue(errText().contains("Permission required for writeFile"), errText());
        assertTrue(errText().contains("[tool] writeFile ok"), errText());
        assertEquals("hello from cli", Files.readString(tempDir.resolve("note.txt")));
    }

    @Test
    void printModeTrustSkipsPermissionPromptAndDeniedWriteIsNotApplied() throws Exception {
        FakeModel trustingModel = new FakeModel()
                .thenToolCalls(new ToolCall(
                        "c1", "writeFile", args("filePath", "trusted.txt", "content", "ok")))
                .thenText("done");
        assertEquals(0, runner("", trustingModel).run(new String[] {"--trust", "-p", "write"}));
        assertEquals("ok", Files.readString(tempDir.resolve("trusted.txt")));
        assertFalse(errText().contains("Permission required"), errText());

        out.reset();
        err.reset();
        FakeModel deniedModel = new FakeModel()
                .thenToolCalls(new ToolCall(
                        "c1", "writeFile", args("filePath", "denied.txt", "content", "no")))
                .thenText("ok");
        assertEquals(0, runner("n\n", deniedModel).run(new String[] {"-p", "write"}));
        assertEquals("ok\n", outText());
        assertTrue(errText().contains("Permission required for writeFile"), errText());
        assertFalse(Files.exists(tempDir.resolve("denied.txt")));
    }

    @Test
    void planFlagFiltersWriteTools() {
        FakeModel model = new FakeModel().thenText("planned");

        int exitCode = runner("", model).run(new String[] {"--plan", "-p", "think"});

        assertEquals(0, exitCode);
        List<String> toolNames =
                model.requests().getFirst().tools().stream().map(tool -> tool.name()).toList();
        assertFalse(toolNames.contains("writeFile"));
        assertFalse(toolNames.contains("edit"));
        assertFalse(toolNames.contains("shell"));
        assertTrue(toolNames.contains("readFile"));
    }

    @Test
    void replRunsMultipleTurnsAndKeepsHistory() {
        FakeModel model = new FakeModel().thenText("first reply").thenText("second reply");

        int exitCode = runner("hello\nsecond\n/exit\n", model).run(new String[0]);

        assertEquals(0, exitCode);
        assertTrue(outText().contains("Tenon " + TenonVersion.VERSION));
        assertTrue(outText().contains("first reply"), outText());
        assertTrue(outText().contains("second reply"), outText());
        assertEquals(2, model.requests().size());
        assertEquals(1, model.requests().get(0).messages().size());
        assertEquals(3, model.requests().get(1).messages().size());
        assertEquals("hello", textOf(model.requests().get(0).messages().getFirst()));
        assertEquals("second", textOf(model.requests().get(1).messages().getLast()));
    }

    @Test
    void replClearResetsHistoryAndReportsUnknownCommands() {
        FakeModel model = new FakeModel().thenText("A").thenText("B");

        int exitCode = runner("one\n/clear\ntwo\n/bogus\n/exit\n", model).run(new String[0]);

        assertEquals(0, exitCode);
        assertEquals(2, model.requests().size());
        assertEquals(1, model.requests().get(1).messages().size());
        assertEquals("two", textOf(model.requests().get(1).messages().getFirst()));
        assertTrue(outText().contains("Conversation cleared."));
        assertTrue(errText().contains("unknown command: /bogus"), errText());
    }

    @Test
    void replStopsCleanlyOnEof() {
        int exitCode = runner("", new FakeModel()).run(new String[0]);

        assertEquals(0, exitCode);
        assertTrue(outText().contains("Type /help for commands, /exit to quit."));
    }

    @Test
    void modelResolutionFailureExitsOne() {
        CliRunner failing = new CliRunner(
                new ByteArrayInputStream(new byte[0]),
                outStream(),
                errStream(),
                tempDir,
                args -> {
                    throw new ProviderConfigException("No API key found");
                });

        int exitCode = failing.run(new String[] {"-p", "hi"});

        assertEquals(1, exitCode);
        assertTrue(errText().contains("No API key found"));
    }
}
