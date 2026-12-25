package io.github.tenon.core.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.ImagePart;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.SystemMessage;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.model.UserMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SessionStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void newRecorderIsLazyAndRoundTripsAllMessageTypes() throws Exception {
        SessionStore store = new SessionStore(tempDir);
        SessionRecorder recorder = store.newRecorder("qianwen:qwen3.8-max");

        assertFalse(Files.exists(recorder.filePath()));
        assertTrue(store.list().isEmpty());
        assertTrue(store.latest().isEmpty());

        UserMessage user = UserMessage.ofText("hello session");
        AssistantMessage assistant = new AssistantMessage(
                List.of(new TextPart("working on it")),
                List.of(new ToolCall("c1", "writeFile", "{\"filePath\":\"a.txt\"}")));
        ToolResultMessage tool = new ToolResultMessage("c1", "writeFile", List.of(new TextPart("ok")), false);
        SystemMessage system = new SystemMessage("[compacted]");
        UserMessage withImage = new UserMessage(List.of(new TextPart("look"), new ImagePart("image/png", "AAAA")));

        recorder.onMessage(user);
        recorder.onMessage(assistant);
        recorder.onMessage(tool);
        recorder.onMessage(system);
        recorder.onMessage(withImage);
        recorder.onUsage(new Usage(100, 50, 10, 5));

        assertTrue(Files.exists(recorder.filePath()));
        assertNull(recorder.lastError());
        SessionData loaded = store.load(recorder.sessionId());

        assertEquals(recorder.sessionId(), loaded.meta().id());
        assertEquals("hello session", loaded.meta().title());
        assertEquals("qianwen:qwen3.8-max", loaded.meta().model());
        assertEquals(tempDir.toAbsolutePath().normalize().toString(), loaded.meta().workingDirectory());
        assertEquals(5, loaded.meta().messageCount());
        assertEquals(List.of(user, assistant, tool, system, withImage), loaded.messages());
        assertEquals(new Usage(100, 50, 10, 5), loaded.usage());
        assertEquals(1, store.list().size());
        assertEquals(recorder.sessionId(), store.latest().orElseThrow().id());
    }

    @Test
    void compactionAndClearCreateBoundaries() throws Exception {
        SessionStore store = new SessionStore(tempDir);
        SessionRecorder recorder = store.newRecorder("fake:model");
        recorder.onMessage(UserMessage.ofText("first question"));
        recorder.onMessage(AssistantMessage.text("first answer"));
        recorder.onMessage(UserMessage.ofText("second question"));
        recorder.onMessage(AssistantMessage.text("second answer"));
        recorder.onUsage(new Usage(10, 5, 0, 0));

        List<Message> compacted = List.of(
                new SystemMessage("[Conversation compacted: 2 earlier messages were omitted to save context]"),
                UserMessage.ofText("second question"),
                AssistantMessage.text("second answer"));
        recorder.onCompaction(compacted, 120, 45, 2);
        SessionData afterCompaction = store.load(recorder.sessionId());

        assertEquals(compacted, afterCompaction.messages());
        assertEquals("first question", afterCompaction.meta().title());
        assertEquals(3, afterCompaction.meta().messageCount());
        assertEquals(new Usage(10, 5, 0, 0), afterCompaction.usage());

        recorder.onClear();
        recorder.onUsage(new Usage(2, 1, 0, 0));
        SessionData afterClear = store.load(recorder.sessionId());

        assertTrue(afterClear.messages().isEmpty());
        assertEquals(new Usage(2, 1, 0, 0), afterClear.usage());
        assertEquals("first question", afterClear.meta().title());
        assertEquals(0, afterClear.meta().messageCount());
    }

    @Test
    void listsNewestFirstAndResolvesPrefixesAndAppendsOnResume() throws Exception {
        SessionStore store = new SessionStore(tempDir);
        SessionRecorder first = store.newRecorder("p:m1");
        first.onMessage(UserMessage.ofText("alpha session"));
        Thread.sleep(30);
        SessionRecorder second = store.newRecorder("p:m2");
        second.onMessage(UserMessage.ofText("beta session"));

        List<SessionMeta> listed = store.list();
        assertEquals(2, listed.size());
        assertEquals(second.sessionId(), listed.get(0).id());
        assertEquals(first.sessionId(), listed.get(1).id());
        assertEquals(second.sessionId(), store.latest().orElseThrow().id());

        String firstId = first.sessionId();
        String secondId = second.sessionId();
        int differing = 0;
        while (differing < firstId.length()
                && differing < secondId.length()
                && firstId.charAt(differing) == secondId.charAt(differing)) {
            differing++;
        }
        String prefix = firstId.substring(0, differing + 1);
        SessionData loaded = store.load(prefix);
        assertEquals(first.sessionId(), loaded.meta().id());

        SessionRecorder resumed = store.recorderFor(loaded.meta());
        resumed.onMessage(AssistantMessage.text("resumed reply"));
        SessionData reloaded = store.load(first.sessionId());
        assertEquals(2, reloaded.messages().size());
        assertEquals(AssistantMessage.text("resumed reply"), reloaded.messages().get(1));
        assertNull(resumed.lastError());
    }

    @Test
    void rejectsUnknownAmbiguousAndUnsafeReferences() throws Exception {
        SessionStore store = new SessionStore(tempDir);
        SessionRecorder recorder = store.newRecorder("p:m");
        recorder.onMessage(UserMessage.ofText("only one"));

        IOException missing = assertThrows(IOException.class, () -> store.load("missing-id"));
        assertTrue(missing.getMessage().contains("Session not found"));

        IOException unsafe = assertThrows(IOException.class, () -> store.load("../outside"));
        assertTrue(unsafe.getMessage().contains("Invalid session reference"));

        String content = Files.readString(recorder.filePath(), StandardCharsets.UTF_8);
        Files.writeString(store.sessionsDir().resolve("abc-one.jsonl"), content, StandardCharsets.UTF_8);
        Files.writeString(store.sessionsDir().resolve("abc-two.jsonl"), content, StandardCharsets.UTF_8);
        IOException ambiguous = assertThrows(IOException.class, () -> store.load("abc-"));
        assertTrue(ambiguous.getMessage().contains("Ambiguous session reference"));
        assertEquals(recorder.sessionId(), store.load(recorder.sessionId()).meta().id());
    }

    @Test
    void skipsCorruptLinesAndNonSessionFiles() throws Exception {
        SessionStore store = new SessionStore(tempDir);
        Files.createDirectories(store.sessionsDir());
        Path file = store.sessionsDir().resolve("20260101-000000-000.jsonl");
        String content = String.join(
                "\n",
                "{\"type\":\"meta\",\"version\":1,\"sessionId\":\"20260101-000000-000\","
                        + "\"createdAt\":\"2026-01-01T00:00:00Z\",\"model\":\"p:m\",\"workingDirectory\":\"/tmp\"}",
                "{this is not json",
                "",
                "{\"type\":\"message\",\"message\":{\"role\":\"user\","
                        + "\"content\":[{\"type\":\"text\",\"text\":\"recovered\"}]}}",
                "{\"type\":\"message\",\"message\":{\"role\":\"assistant\",\"content\":[{\"type\":\"text\",\"text\":\"partial\"}],\"toolCalls\":[",
                "{\"type\":\"unknown-future\"}",
                "{\"type\":\"usage\",\"inputTokens\":7,\"outputTokens\":3}")
                + "\n";
        Files.writeString(file, content, StandardCharsets.UTF_8);
        Files.writeString(store.sessionsDir().resolve("notes.txt"), "ignore me", StandardCharsets.UTF_8);

        SessionData loaded = store.load("20260101-000000-000");

        assertEquals(1, loaded.messages().size());
        assertEquals(UserMessage.ofText("recovered"), loaded.messages().getFirst());
        assertEquals("recovered", loaded.meta().title());
        assertEquals("p:m", loaded.meta().model());
        assertEquals("2026-01-01T00:00:00Z", loaded.meta().createdAt().toString());
        assertEquals(new Usage(7, 3, 0, 0), loaded.usage());
        assertEquals(1, store.list().size());
    }
}
