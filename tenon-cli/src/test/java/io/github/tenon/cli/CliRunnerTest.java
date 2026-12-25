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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.tenon.core.TenonVersion;
import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.model.UserMessage;
import io.github.tenon.core.provider.ProviderConfigException;
import io.github.tenon.core.session.SessionData;
import io.github.tenon.core.session.SessionMeta;
import io.github.tenon.core.session.SessionStore;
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
                args -> new CliRunner.ModelBinding(model, "fake:model"),
                tempDir.resolve("home"));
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
    void sessionsFlagListsSavedSessionsAndHandlesEmptyStore() {
        assertEquals(0, runner("", new FakeModel()).run(new String[] {"--sessions"}));
        assertEquals("No saved sessions.", outText().trim());

        out.reset();
        FakeModel model = new FakeModel().thenText("ok");
        assertEquals(0, runner("", model).run(new String[] {"-p", "list me please"}));
        SessionMeta meta = new SessionStore(tempDir).latest().orElseThrow();
        assertEquals("list me please", meta.title());
        assertEquals(2, meta.messageCount());
        assertEquals("fake:model", meta.model());

        out.reset();
        err.reset();
        assertEquals(0, runner("", new FakeModel()).run(new String[] {"--sessions"}));
        String listed = outText();
        assertTrue(listed.contains("Saved sessions"), listed);
        assertTrue(listed.contains(meta.id()), listed);
        assertTrue(listed.contains("list me please"), listed);
        assertTrue(listed.contains("2 msgs"), listed);
        assertTrue(listed.contains("fake:model"), listed);
    }

    @Test
    void continueResumesLatestSessionWithRecordedModelWhenModelNotGiven() throws Exception {
        FakeModel first = new FakeModel().thenText("saved reply");
        assertEquals(0, runner("", first).run(new String[] {"-p", "remember alpha"}));

        FakeModel second = new FakeModel().thenText("second reply");
        List<String> requestedModels = new ArrayList<>();
        CliRunner resuming = new CliRunner(
                new ByteArrayInputStream("what did I say?".getBytes(StandardCharsets.UTF_8)),
                outStream(),
                errStream(),
                tempDir,
                args -> {
                    requestedModels.add(args.model());
                    return new CliRunner.ModelBinding(second, "fake:model");
                },
                tempDir.resolve("home"));
        out.reset();
        err.reset();

        int exitCode = resuming.run(new String[] {"--continue", "-p", "what did I say?"});

        assertEquals(0, exitCode);
        assertEquals(List.of("fake:model"), requestedModels);
        assertEquals("second reply\n", outText());
        assertEquals(1, second.requests().size());
        List<Message> sent = second.requests().getFirst().messages();
        assertEquals(3, sent.size());
        assertEquals("remember alpha", textOf(sent.get(0)));
        assertEquals("saved reply", textOf(sent.get(1)));
        assertEquals("what did I say?", textOf(sent.get(2)));

        SessionStore store = new SessionStore(tempDir);
        SessionData data = store.load(store.latest().orElseThrow().id());
        assertEquals(4, data.messages().size());
        assertEquals(new Usage(20, 10, 0, 0), data.usage());
        assertEquals("remember alpha", data.meta().title());
    }

    @Test
    void resumeByPrefixAndErrorsForMissingOrConflictingFlags() {
        FakeModel first = new FakeModel().thenText("stored");
        assertEquals(0, runner("", first).run(new String[] {"-p", "resume source"}));
        SessionMeta meta = new SessionStore(tempDir).latest().orElseThrow();
        String prefix = meta.id().substring(0, meta.id().length() - 2);

        FakeModel second = new FakeModel().thenText("continued");
        out.reset();
        err.reset();
        int exitCode = runner("", second).run(new String[] {"--resume", prefix, "-p", "next"});

        assertEquals(0, exitCode);
        assertEquals("continued\n", outText());
        assertEquals(3, second.requests().getFirst().messages().size());

        out.reset();
        err.reset();
        assertEquals(1, runner("", new FakeModel()).run(new String[] {"--resume", "nope", "-p", "next"}));
        assertTrue(errText().contains("Session not found: nope"), errText());

        out.reset();
        err.reset();
        assertEquals(2, runner("", new FakeModel()).run(new String[] {"--continue", "--resume", meta.id(), "-p", "x"}));
        assertTrue(errText().contains("use either --continue or --resume"), errText());
    }

    @Test
    void continueWithoutSessionsExitsOne() {
        int exitCode = runner("", new FakeModel()).run(new String[] {"--continue"});

        assertEquals(1, exitCode);
        assertTrue(errText().contains("no saved sessions to continue"), errText());
    }

    @Test
    void replSupportsCompactUsageSessionsAndPersistsClear() throws Exception {
        FakeModel model = new FakeModel().thenText("first reply").thenText("second reply");
        String input = "first question\nsecond question\n/help\n/compact\n/usage\n/sessions\n/clear\n/usage\n/exit\n";

        int exitCode = runner(input, model).run(new String[] {"--plain"});

        assertEquals(0, exitCode);
        String output = outText();
        assertTrue(output.contains("Commands: /help  /clear  /compact  /usage  /sessions  /exit"), output);
        assertTrue(output.contains("Nothing to compact"), output);
        assertTrue(output.contains("Session:"), output);
        assertTrue(output.contains("Tokens: input 20 · output 10 · total 30"), output);
        assertTrue(output.contains("Context: ~"), output);
        assertTrue(output.contains("Saved sessions"), output);
        assertTrue(output.contains("first question"), output);
        assertTrue(output.contains("Conversation cleared."), output);
        assertTrue(output.contains("Tokens: input 0 · output 0 · total 0"), output);

        SessionStore store = new SessionStore(tempDir);
        SessionData session = store.load(store.latest().orElseThrow().id());
        assertTrue(session.messages().isEmpty());
        assertEquals(Usage.ZERO, session.usage());
        assertEquals("first question", session.meta().title());
        assertEquals(2, model.requests().size());
        assertTrue(output.contains("session: " + session.meta().id()), output);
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
                },
                tempDir.resolve("home"));

        int exitCode = failing.run(new String[] {"-p", "hi"});

        assertEquals(1, exitCode);
        assertTrue(errText().contains("No API key found"));
    }

    @Test
    void customCommandExpandsInPrintAndRepl() throws Exception {
        Path commands = tempDir.resolve(".tenon/commands");
        Files.createDirectories(commands);
        Files.writeString(
                commands.resolve("review.md"),
                "---\ndescription: review code\nargument-hint: <path>\n---\nPlease review $ARGUMENTS in depth.");

        FakeModel printModel = new FakeModel().thenText("print-reviewed");
        assertEquals(0, runner("", printModel).run(new String[] {"-p", "/review src"}));
        assertEquals(
                "Please review src in depth.",
                textOf(printModel.requests().getFirst().messages().getFirst()));
        assertTrue(printModel.requests().getFirst().tools().stream().anyMatch(tool -> tool.name().equals("skill")));

        out.reset();
        err.reset();
        FakeModel replModel = new FakeModel().thenText("repl-reviewed");
        int exitCode = runner("/commands\n/review lib\n/exit\n", replModel).run(new String[0]);

        assertEquals(0, exitCode);
        assertTrue(outText().contains("/review <path> - review code"), outText());
        assertEquals(
                "Please review lib in depth.",
                textOf(replModel.requests().getFirst().messages().getFirst()));
    }

    @Test
    void skillsCommandsListLoadAndRefresh() throws Exception {
        Path skillDir = tempDir.resolve(".tenon/skills/reviewer");
        Files.createDirectories(skillDir);
        Files.writeString(
                skillDir.resolve("SKILL.md"),
                "---\nname: reviewer\ndescription: Reviews code\n---\nRead the diff before commenting.");
        Files.writeString(tempDir.resolve("AGENTS.md"), "Always write focused tests.");

        FakeModel model = new FakeModel().thenText("skill-applied");
        int exitCode = runner("/skills\n/skill reviewer\n/no-such-command\n/refresh\n/exit\n", model)
                .run(new String[0]);

        assertEquals(0, exitCode);
        assertTrue(outText().contains("reviewer - Reviews code [project]"), outText());
        assertTrue(outText().contains("Context reloaded."), outText());
        assertTrue(errText().contains("unknown command: /no-such-command"), errText());
        String systemPrompt = model.requests().getFirst().systemPrompt();
        assertTrue(systemPrompt.contains("Always write focused tests."), systemPrompt);
        assertTrue(systemPrompt.contains("- reviewer: Reviews code"), systemPrompt);
        String sent = textOf(model.requests().getFirst().messages().getFirst());
        assertTrue(sent.contains("Use the skill \"reviewer\""), sent);
        assertTrue(sent.contains("Read the diff before commenting."), sent);
    }
}
