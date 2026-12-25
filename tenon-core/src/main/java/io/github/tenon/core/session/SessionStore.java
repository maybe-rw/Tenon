package io.github.tenon.core.session;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.ContentPart;
import io.github.tenon.core.model.ImagePart;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.SystemMessage;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.model.UserMessage;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

public final class SessionStore {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();
    private static final DateTimeFormatter ID_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final AtomicLong LAST_ID_MILLIS = new AtomicLong();
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");
    private static final String EXTENSION = ".jsonl";
    private static final int TITLE_LIMIT = 60;

    private final Path workingDirectory;

    public SessionStore(Path workingDirectory) {
        this.workingDirectory = Objects.requireNonNull(workingDirectory, "workingDirectory")
                .toAbsolutePath()
                .normalize();
    }

    public Path sessionsDir() {
        return workingDirectory.resolve(".tenon").resolve("sessions");
    }

    public SessionRecorder newRecorder(String model) {
        long now = System.currentTimeMillis();
        long candidate = LAST_ID_MILLIS.updateAndGet(previous -> Math.max(now, previous + 1));
        String id;
        while (true) {
            Instant instant = Instant.ofEpochMilli(candidate);
            id = ID_FORMAT.format(LocalDateTime.ofInstant(instant, ZoneId.systemDefault()));
            if (!Files.exists(fileFor(id))) {
                SessionMeta meta = new SessionMeta(id, "", instant, instant, model, workingDirectory.toString(), 0);
                return new SessionRecorder(fileFor(id), meta, false);
            }
            long base = candidate;
            candidate = LAST_ID_MILLIS.updateAndGet(previous -> Math.max(base + 1, previous + 1));
        }
    }

    public SessionRecorder recorderFor(SessionMeta meta) {
        Objects.requireNonNull(meta, "meta");
        return new SessionRecorder(fileFor(meta.id()), meta, Files.exists(fileFor(meta.id())));
    }

    public List<SessionMeta> list() {
        Path dir = sessionsDir();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<SessionMeta> sessions = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*" + EXTENSION)) {
            for (Path file : stream) {
                readSession(file).ifPresent(data -> sessions.add(data.meta()));
            }
        } catch (IOException | RuntimeException e) {
            return List.copyOf(sessions);
        }
        sessions.sort(Comparator.comparing(SessionMeta::updatedAt)
                .thenComparing(SessionMeta::id)
                .reversed());
        return List.copyOf(sessions);
    }

    public Optional<SessionMeta> latest() {
        return list().stream().findFirst();
    }

    public SessionData load(String reference) throws IOException {
        String id = resolveId(reference);
        return readSession(fileFor(id))
                .orElseThrow(() -> new IOException("Session is unreadable: " + id));
    }

    public String resolveId(String reference) throws IOException {
        if (reference == null || reference.isBlank()) {
            throw new IOException("Session reference is empty");
        }
        String ref = reference.trim();
        if (!SAFE_ID.matcher(ref).matches() || ref.equals(".") || ref.equals("..")) {
            throw new IOException("Invalid session reference: " + reference);
        }
        if (Files.isRegularFile(fileFor(ref))) {
            return ref;
        }
        Path dir = sessionsDir();
        if (!Files.isDirectory(dir)) {
            throw new IOException("Session not found: " + reference);
        }
        List<String> matches = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*" + EXTENSION)) {
            for (Path file : stream) {
                String name = file.getFileName().toString();
                String id = name.substring(0, name.length() - EXTENSION.length());
                if (id.startsWith(ref)) {
                    matches.add(id);
                }
            }
        }
        if (matches.isEmpty()) {
            throw new IOException("Session not found: " + reference);
        }
        if (matches.size() > 1) {
            throw new IOException("Ambiguous session reference: " + reference + " (matches " + matches.size() + ")");
        }
        return matches.get(0);
    }

    private Path fileFor(String id) {
        return sessionsDir().resolve(id + EXTENSION);
    }

    private Optional<SessionData> readSession(Path file) {
        String fileName = file.getFileName().toString();
        String id = fileName.endsWith(EXTENSION)
                ? fileName.substring(0, fileName.length() - EXTENSION.length())
                : fileName;
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
        Instant fileTime = fileTime(file);
        Instant createdAt = null;
        String model = "";
        String cwd = "";
        String title = "";
        List<Message> messages = new ArrayList<>();
        Usage usage = Usage.ZERO;

        for (String line : lines) {
            if (line == null || line.isBlank()) {
                continue;
            }
            JsonNode root;
            try {
                root = MAPPER.readTree(line);
            } catch (RuntimeException e) {
                continue;
            }
            if (root == null || !root.isObject()) {
                continue;
            }
            String type = text(root, "type");
            if (type == null) {
                continue;
            }
            switch (type) {
                case "meta" -> {
                    if (createdAt == null) {
                        createdAt = parseInstant(text(root, "createdAt"), fileTime);
                    }
                    String metaModel = text(root, "model");
                    if (metaModel != null && model.isEmpty()) {
                        model = metaModel;
                    }
                    String metaCwd = text(root, "workingDirectory");
                    if (metaCwd != null && cwd.isEmpty()) {
                        cwd = metaCwd;
                    }
                }
                case "message" -> {
                    Message message = parseMessage(root.get("message"));
                    if (message != null) {
                        messages.add(message);
                        if (title.isEmpty() && message instanceof UserMessage user) {
                            title = titleOf(user);
                        }
                    }
                }
                case "compaction" -> {
                    JsonNode snapshot = root.get("messages");
                    if (snapshot != null && snapshot.isArray()) {
                        List<Message> restored = new ArrayList<>();
                        for (JsonNode item : snapshot) {
                            Message message = parseMessage(item);
                            if (message != null) {
                                restored.add(message);
                            }
                        }
                        messages = restored;
                    }
                }
                case "clear" -> {
                    messages.clear();
                    usage = Usage.ZERO;
                }
                case "usage" -> usage = usage.plus(new Usage(
                        number(root, "inputTokens"),
                        number(root, "outputTokens"),
                        number(root, "cacheReadInputTokens"),
                        number(root, "cacheWriteInputTokens")));
                default -> {
                    // ignore unknown record types for forward compatibility
                }
            }
        }

        SessionMeta meta = new SessionMeta(
                id,
                title.isEmpty() ? "(empty)" : title,
                createdAt == null ? fileTime : createdAt,
                fileTime,
                model,
                cwd,
                messages.size());
        return Optional.of(new SessionData(meta, messages, usage));
    }

    private static Instant fileTime(Path file) {
        try {
            return Files.getLastModifiedTime(file).toInstant();
        } catch (IOException | RuntimeException e) {
            return Instant.EPOCH;
        }
    }

    private static Instant parseInstant(String value, Instant fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Instant.parse(value);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static String titleOf(UserMessage message) {
        String text = plainText(message.content()).replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) {
            return "";
        }
        return text.length() <= TITLE_LIMIT ? text : text.substring(0, TITLE_LIMIT) + "...";
    }

    private static String plainText(List<ContentPart> parts) {
        StringBuilder builder = new StringBuilder();
        for (ContentPart part : parts) {
            switch (part) {
                case TextPart text -> builder.append(text.text());
                case ImagePart ignored -> builder.append("[image]");
            }
        }
        return builder.toString();
    }

    static List<Object> messagesToList(List<Message> messages) {
        List<Object> out = new ArrayList<>(messages.size());
        for (Message message : messages) {
            out.add(messageToMap(message));
        }
        return out;
    }

    static Map<String, Object> messageToMap(Message message) {
        Map<String, Object> map = new LinkedHashMap<>();
        switch (message) {
            case SystemMessage system -> {
                map.put("role", "system");
                map.put("content", system.content());
            }
            case UserMessage user -> {
                map.put("role", "user");
                map.put("content", partsToList(user.content()));
            }
            case AssistantMessage assistant -> {
                map.put("role", "assistant");
                map.put("content", partsToList(assistant.content()));
                map.put("toolCalls", toolCallsToList(assistant.toolCalls()));
            }
            case ToolResultMessage result -> {
                map.put("role", "tool");
                map.put("toolCallId", result.toolCallId());
                map.put("toolName", result.toolName());
                map.put("content", partsToList(result.content()));
                map.put("isError", result.isError());
            }
        }
        return map;
    }

    private static List<Object> partsToList(List<ContentPart> parts) {
        List<Object> out = new ArrayList<>(parts.size());
        for (ContentPart part : parts) {
            switch (part) {
                case TextPart text -> {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("type", "text");
                    map.put("text", text.text());
                    out.add(map);
                }
                case ImagePart image -> {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("type", "image");
                    map.put("mediaType", image.mediaType());
                    map.put("data", image.base64Data());
                    out.add(map);
                }
            }
        }
        return out;
    }

    private static List<Object> toolCallsToList(List<ToolCall> toolCalls) {
        List<Object> out = new ArrayList<>(toolCalls.size());
        for (ToolCall call : toolCalls) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", call.id());
            map.put("name", call.name());
            map.put("argumentsJson", call.argumentsJson());
            out.add(map);
        }
        return out;
    }

    private static Message parseMessage(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        String role = text(node, "role");
        if (role == null) {
            return null;
        }
        try {
            return switch (role) {
                case "system" -> new SystemMessage(textOr(node, "content", ""));
                case "user" -> {
                    List<ContentPart> parts = parseParts(node.get("content"));
                    yield parts.isEmpty() ? null : new UserMessage(parts);
                }
                case "assistant" -> {
                    List<ContentPart> parts = parseParts(node.get("content"));
                    List<ToolCall> calls = parseToolCalls(node.get("toolCalls"));
                    yield new AssistantMessage(parts, calls);
                }
                case "tool" -> {
                    String callId = text(node, "toolCallId");
                    String toolName = text(node, "toolName");
                    if (callId == null || toolName == null) {
                        yield null;
                    }
                    yield new ToolResultMessage(
                            callId, toolName, parseParts(node.get("content")), bool(node, "isError"));
                }
                default -> null;
            };
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static List<ContentPart> parseParts(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<ContentPart> parts = new ArrayList<>();
        for (JsonNode item : node) {
            if (item == null || !item.isObject()) {
                continue;
            }
            String type = text(item, "type");
            if ("text".equals(type)) {
                parts.add(new TextPart(textOr(item, "text", "")));
            } else if ("image".equals(type)) {
                String mediaType = text(item, "mediaType");
                String data = text(item, "data");
                if (mediaType != null && data != null) {
                    parts.add(new ImagePart(mediaType, data));
                }
            }
        }
        return parts;
    }

    private static List<ToolCall> parseToolCalls(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<ToolCall> calls = new ArrayList<>();
        for (JsonNode item : node) {
            if (item == null || !item.isObject()) {
                continue;
            }
            String id = text(item, "id");
            String name = text(item, "name");
            if (id == null || name == null) {
                continue;
            }
            String arguments = textOr(item, "argumentsJson", "");
            calls.add(new ToolCall(id, name, arguments));
        }
        return calls;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isString() ? value.stringValue() : null;
    }

    private static String textOr(JsonNode node, String field, String fallback) {
        String value = text(node, field);
        return value == null ? fallback : value;
    }

    private static boolean bool(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.asBoolean(false);
    }

    private static long number(JsonNode node, String field) {
        JsonNode value = node.get(field);
        long parsed = value == null ? 0L : value.asLong(0L);
        return Math.max(0L, parsed);
    }
}
