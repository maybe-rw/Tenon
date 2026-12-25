package io.github.tenon.core.session;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.Usage;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

public final class SessionRecorder implements ConversationJournal {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final Path file;
    private final SessionMeta meta;
    private boolean metaWritten;
    private IOException lastError;

    SessionRecorder(Path file, SessionMeta meta, boolean metaWritten) {
        this.file = Objects.requireNonNull(file, "file");
        this.meta = Objects.requireNonNull(meta, "meta");
        this.metaWritten = metaWritten;
    }

    public String sessionId() {
        return meta.id();
    }

    public Path filePath() {
        return file;
    }

    public IOException lastError() {
        return lastError;
    }

    @Override
    public synchronized void onMessage(Message message) {
        if (message == null) {
            return;
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("type", "message");
        entry.put("message", SessionStore.messageToMap(message));
        append(entry);
    }

    @Override
    public synchronized void onCompaction(
            List<Message> messages, int beforeTokens, int afterTokens, int droppedMessages) {
        List<Message> snapshot = messages == null ? List.of() : List.copyOf(messages);
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("type", "compaction");
        entry.put("messages", SessionStore.messagesToList(snapshot));
        entry.put("beforeTokens", beforeTokens);
        entry.put("afterTokens", afterTokens);
        entry.put("droppedMessages", droppedMessages);
        append(entry);
    }

    @Override
    public synchronized void onUsage(Usage usage) {
        if (usage == null
                || (usage.totalTokens() == 0
                        && usage.cacheReadInputTokens() == 0
                        && usage.cacheWriteInputTokens() == 0)) {
            return;
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("type", "usage");
        entry.put("inputTokens", usage.inputTokens());
        entry.put("outputTokens", usage.outputTokens());
        entry.put("cacheReadInputTokens", usage.cacheReadInputTokens());
        entry.put("cacheWriteInputTokens", usage.cacheWriteInputTokens());
        append(entry);
    }

    @Override
    public synchronized void onClear() {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("type", "clear");
        append(entry);
    }

    private void append(Map<String, Object> entry) {
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            String serializedEntry = MAPPER.writeValueAsString(entry);
            boolean writeMeta = !metaWritten;
            String payload = writeMeta
                    ? MAPPER.writeValueAsString(metaMap()) + "\n" + serializedEntry + "\n"
                    : serializedEntry + "\n";
            Files.writeString(
                    file,
                    payload,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
            if (writeMeta) {
                metaWritten = true;
            }
        } catch (IOException | RuntimeException e) {
            lastError = e instanceof IOException io ? io : new IOException(e.getMessage(), e);
        }
    }

    private Map<String, Object> metaMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", "meta");
        map.put("version", 1);
        map.put("sessionId", meta.id());
        map.put("createdAt", meta.createdAt().toString());
        map.put("model", meta.model());
        map.put("workingDirectory", meta.workingDirectory());
        return map;
    }
}
