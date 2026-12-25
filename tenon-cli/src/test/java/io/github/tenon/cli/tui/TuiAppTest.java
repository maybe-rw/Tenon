package io.github.tenon.cli.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.tenon.cli.FakeModel;
import io.github.tenon.core.TenonVersion;
import io.github.tenon.core.agent.AgentConfig;
import io.github.tenon.core.context.ProjectContext;
import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.model.UserMessage;
import io.github.tenon.core.provider.ModelEvent;
import io.github.tenon.core.provider.ModelException;
import io.github.tenon.core.session.SessionData;
import io.github.tenon.core.session.SessionMeta;
import io.github.tenon.core.session.SessionRecorder;
import io.github.tenon.core.session.SessionStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class TuiAppTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    @TempDir
    Path tempDir;

    private record Running(TuiApp app, FakeTuiTerminal terminal, Thread thread, AtomicInteger exitCode) {}

    private Running start(FakeModel model, boolean trustMode, boolean planMode) {
        FakeTuiTerminal terminal = new FakeTuiTerminal(100, 30);
        TuiApp app = new TuiApp(
                terminal,
                model,
                "fake:model",
                tempDir,
                AgentConfig.defaults(),
                trustMode,
                planMode,
                null,
                null,
                new ProjectContext(tempDir, tempDir.resolve("home")));
        AtomicInteger exitCode = new AtomicInteger(-1);
        Thread thread = Thread.ofVirtual().start(() -> exitCode.set(app.run()));
        return new Running(app, terminal, thread, exitCode);
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String args(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return MAPPER.writeValueAsString(map);
    }

    private static void exitCleanly(Running run) throws Exception {
        pause(120);
        run.terminal.send("/exit\r");
        run.thread.join(3000);
        assertEquals(0, run.exitCode.get(), run.terminal.plainOutput());
        assertTrue(run.terminal.closed());
    }

    @Test
    void streamsResponseAndExitsOnSlashExit() throws Exception {
        FakeModel model = new FakeModel().thenText("hello from tui");
        Running run = start(model, false, false);

        assertTrue(run.terminal.awaitPlain("Tenon " + TenonVersion.VERSION, 3000), run.terminal.plainOutput());
        assertTrue(run.terminal.plainOutput().contains("fake:model"));
        run.terminal.send("hi\r");
        assertTrue(run.terminal.awaitPlain("hello from tui", 3000), run.terminal.plainOutput());
        exitCleanly(run);

        assertEquals(1, model.requests().size());
        assertTrue(model.requests().getFirst().messages().getFirst().toString().contains("hi"));
        assertTrue(run.terminal.rawOutput().contains("\u001b[?1049l"));
    }

    @Test
    void permissionDialogAllowWritesFile() throws Exception {
        FakeModel model = new FakeModel()
                .thenToolCalls(new ToolCall(
                        "c1", "writeFile", args("filePath", "note.txt", "content", "hello")))
                .thenText("done");
        Running run = start(model, false, false);
        assertTrue(run.terminal.awaitPlain("Tenon", 3000));

        run.terminal.send("write\r");
        assertTrue(run.terminal.awaitPlain("Permission required", 3000), run.terminal.plainOutput());
        assertTrue(run.terminal.plainOutput().contains("writeFile"), run.terminal.plainOutput());
        run.terminal.send("y");
        assertTrue(run.terminal.awaitPlain("done", 3000), run.terminal.plainOutput());

        assertEquals("hello", Files.readString(tempDir.resolve("note.txt")));
        exitCleanly(run);
    }

    @Test
    void permissionDialogDenyFeedsErrorBack() throws Exception {
        FakeModel model = new FakeModel()
                .thenToolCalls(new ToolCall(
                        "c1", "writeFile", args("filePath", "blocked.txt", "content", "no")))
                .thenText("denied-ok");
        Running run = start(model, false, false);
        assertTrue(run.terminal.awaitPlain("Tenon", 3000));

        run.terminal.send("write\r");
        assertTrue(run.terminal.awaitPlain("Permission required", 3000), run.terminal.plainOutput());
        run.terminal.send("n");
        assertTrue(run.terminal.awaitPlain("denied-ok", 3000), run.terminal.plainOutput());

        assertFalse(Files.exists(tempDir.resolve("blocked.txt")));
        assertEquals(2, model.requests().size());
        ToolResultMessage toolResult = model.requests().get(1).messages().stream()
                .filter(ToolResultMessage.class::isInstance)
                .map(ToolResultMessage.class::cast)
                .findFirst()
                .orElseThrow();
        assertTrue(toolResult.isError());
        exitCleanly(run);
    }

    @Test
    void askUserDialogSelectsOptionByName() throws Exception {
        FakeModel model = new FakeModel()
                .thenToolCalls(new ToolCall(
                        "c1",
                        "askUser",
                        args(
                                "question", "Pick one?",
                                "options", List.of(
                                        Map.of("label", "A (Recommended)", "description", "first"),
                                        Map.of("label", "B", "description", "second")))))
                .thenText("chosen");
        Running run = start(model, false, false);
        assertTrue(run.terminal.awaitPlain("Tenon", 3000));

        run.terminal.send("ask\r");
        assertTrue(run.terminal.awaitPlain("Pick one?", 3000), run.terminal.plainOutput());
        run.terminal.send("2");
        assertTrue(run.terminal.awaitPlain("chosen", 3000), run.terminal.plainOutput());

        ToolResultMessage toolResult = model.requests().get(1).messages().stream()
                .filter(ToolResultMessage.class::isInstance)
                .map(ToolResultMessage.class::cast)
                .findFirst()
                .orElseThrow();
        assertTrue(toolResult.content().getFirst().toString().contains("B"), toolResult.toString());
        exitCleanly(run);
    }

    @Test
    void escAbortsRunningTurn() throws Exception {
        FakeModel model = new FakeModel().then((request, listener, abort) -> {
            listener.accept(new ModelEvent.TextDelta("working"));
            while (!abort.isAborted()) {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            throw ModelException.aborted();
        });
        Running run = start(model, false, false);
        assertTrue(run.terminal.awaitPlain("Tenon", 3000));

        run.terminal.send("long task\r");
        assertTrue(run.terminal.awaitPlain("working", 3000), run.terminal.plainOutput());
        run.terminal.sendBytes(27);
        assertTrue(run.terminal.awaitPlain("Aborted.", 3000), run.terminal.plainOutput());
        exitCleanly(run);
    }

    @Test
    void ctrlCExitsWhenIdle() throws Exception {
        Running run = start(new FakeModel(), false, false);
        assertTrue(run.terminal.awaitPlain("Tenon", 3000));

        run.terminal.sendBytes(3);
        run.thread.join(3000);

        assertEquals(0, run.exitCode.get());
        assertTrue(run.terminal.closed());
        assertTrue(run.terminal.rawOutput().contains("\u001b[?1049l"));
    }

    @Test
    void supportsHelpClearAndResize() throws Exception {
        FakeModel model = new FakeModel().thenText("first reply");
        Running run = start(model, false, false);
        assertTrue(run.terminal.awaitPlain("Tenon", 3000));

        run.terminal.send("/help\r");
        assertTrue(run.terminal.awaitPlain("Commands: /help", 3000), run.terminal.plainOutput());

        run.terminal.resize(60, 20);
        pause(150);
        run.terminal.send("hello\r");
        assertTrue(run.terminal.awaitPlain("first reply", 3000), run.terminal.plainOutput());

        pause(120);
        run.terminal.send("/clear\r");
        assertTrue(run.terminal.awaitPlain("Conversation cleared.", 3000), run.terminal.plainOutput());
        exitCleanly(run);
    }

    @Test
    void trustModeSkipsPermissionDialog() throws Exception {
        FakeModel model = new FakeModel()
                .thenToolCalls(new ToolCall(
                        "c1", "writeFile", args("filePath", "trusted.txt", "content", "ok")))
                .thenText("trusted-done");
        Running run = start(model, true, false);
        assertTrue(run.terminal.awaitPlain("Tenon", 3000));

        run.terminal.send("write\r");
        assertTrue(run.terminal.awaitPlain("trusted-done", 3000), run.terminal.plainOutput());

        assertEquals("ok", Files.readString(tempDir.resolve("trusted.txt")));
        assertFalse(run.terminal.plainOutput().contains("Permission required"));
        exitCleanly(run);
    }

    @Test
    void persistsSessionAndSupportsUsageCompactAndSessionsCommands() throws Exception {
        FakeModel model = new FakeModel().thenText("tui reply");
        Running run = start(model, false, false);
        assertTrue(run.terminal.awaitPlain("Tenon", 3000));

        run.terminal.send("hi tui\r");
        assertTrue(run.terminal.awaitPlain("tui reply", 3000), run.terminal.plainOutput());
        pause(100);
        run.terminal.send("/usage\r");
        assertTrue(
                run.terminal.awaitPlain("Tokens: input 10 · output 5 · total 15", 3000),
                run.terminal.plainOutput());
        run.terminal.send("/compact\r");
        assertTrue(run.terminal.awaitPlain("Nothing to compact", 3000), run.terminal.plainOutput());
        run.terminal.send("/sessions\r");
        assertTrue(run.terminal.awaitPlain("Saved sessions", 3000), run.terminal.plainOutput());
        exitCleanly(run);

        SessionStore store = new SessionStore(tempDir);
        SessionMeta meta = store.latest().orElseThrow();
        SessionData data = store.load(meta.id());
        assertEquals("hi tui", meta.title());
        assertEquals(2, data.messages().size());
        assertEquals("hi tui", ((TextPart) ((UserMessage) data.messages().get(0)).content().getFirst()).text());
        assertEquals("tui reply", ((TextPart) ((AssistantMessage) data.messages().get(1)).content().getFirst()).text());
        assertEquals(new Usage(10, 5, 0, 0), data.usage());
        assertTrue(run.terminal.plainOutput().contains(meta.id()), run.terminal.plainOutput());
    }

    @Test
    void resumesSessionIntoTuiWithRestoredHistory() throws Exception {
        SessionStore store = new SessionStore(tempDir);
        SessionRecorder original = store.newRecorder("fake:model");
        original.onMessage(UserMessage.ofText("earlier question"));
        original.onMessage(AssistantMessage.text("earlier answer"));
        original.onUsage(new Usage(10, 5, 0, 0));
        SessionData restored = store.load(original.sessionId());

        FakeModel model = new FakeModel().thenText("follow-up reply");
        FakeTuiTerminal terminal = new FakeTuiTerminal(100, 30);
        TuiApp app = new TuiApp(
                terminal,
                model,
                "fake:model",
                tempDir,
                AgentConfig.defaults(),
                false,
                false,
                store.recorderFor(restored.meta()),
                restored,
                new ProjectContext(tempDir, tempDir.resolve("home")));
        AtomicInteger exitCode = new AtomicInteger(-1);
        Thread thread = Thread.ofVirtual().start(() -> exitCode.set(app.run()));
        Running run = new Running(app, terminal, thread, exitCode);

        assertTrue(run.terminal.awaitPlain("earlier question", 3000), run.terminal.plainOutput());
        assertTrue(run.terminal.awaitPlain("earlier answer", 3000), run.terminal.plainOutput());
        run.terminal.send("follow up\r");
        assertTrue(run.terminal.awaitPlain("follow-up reply", 3000), run.terminal.plainOutput());
        pause(100);
        run.terminal.send("/usage\r");
        assertTrue(
                run.terminal.awaitPlain("Tokens: input 20 · output 10 · total 30", 3000),
                run.terminal.plainOutput());
        exitCleanly(run);

        assertEquals(1, model.requests().size());
        assertEquals(3, model.requests().getFirst().messages().size());
        assertEquals(
                "earlier question",
                ((TextPart) ((UserMessage) model.requests().getFirst().messages().get(0)).content().getFirst()).text());
        assertEquals(
                "follow up",
                ((TextPart) ((UserMessage) model.requests().getFirst().messages().get(2)).content().getFirst()).text());
        SessionData reloaded = store.load(restored.meta().id());
        assertEquals(4, reloaded.messages().size());
        assertEquals(new Usage(20, 10, 0, 0), reloaded.usage());
    }

    @Test
    void customCommandsAndSkillsWorkInTui() throws Exception {
        Path commands = tempDir.resolve(".tenon/commands");
        Files.createDirectories(commands);
        Files.writeString(commands.resolve("greet.md"), "---\ndescription: Greet someone\n---\nSay hello to $ARGUMENTS");
        Path skillDir = tempDir.resolve(".tenon/skills/tdd");
        Files.createDirectories(skillDir);
        Files.writeString(
                skillDir.resolve("SKILL.md"),
                "---\nname: tdd\ndescription: Test first\n---\nWrite a failing test first.");

        FakeModel model = new FakeModel().thenText("greeted");
        Running run = start(model, false, false);
        assertTrue(run.terminal.awaitPlain("Tenon", 3000));

        run.terminal.send("/greet Alice\r");
        assertTrue(run.terminal.awaitPlain("greeted", 3000), run.terminal.plainOutput());
        assertEquals(1, model.requests().size());
        UserMessage sent = (UserMessage) model.requests().getFirst().messages().getLast();
        assertEquals("Say hello to Alice", ((TextPart) sent.content().getFirst()).text());
        assertTrue(model.requests().getFirst().systemPrompt().contains("- tdd: Test first"));

        pause(100);
        run.terminal.send("/skills\r");
        assertTrue(run.terminal.awaitPlain("tdd - Test first [project]", 3000), run.terminal.plainOutput());
        pause(100);
        run.terminal.send("/refresh\r");
        assertTrue(run.terminal.awaitPlain("Context reloaded.", 3000), run.terminal.plainOutput());
        exitCleanly(run);
    }
}
