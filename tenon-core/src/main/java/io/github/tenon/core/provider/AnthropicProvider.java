package io.github.tenon.core.provider;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Consumer;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.ContentPart;
import io.github.tenon.core.model.FinishReason;
import io.github.tenon.core.model.ImagePart;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.SystemMessage;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolDefinition;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.model.UserMessage;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

public final class AnthropicProvider implements LanguageModel {

    static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(15);
    static final Duration DEFAULT_IDLE_TIMEOUT = Duration.ofSeconds(120);
    static final int DEFAULT_MAX_TOKENS = 8192;

    private static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final String modelId;
    private final String endpoint;
    private final String apiKey;
    private final Map<String, String> extraHeaders;
    private final HttpClient client;
    private final Duration idleTimeout;

    public AnthropicProvider(String modelId, String apiKey) {
        this(modelId, "https://api.anthropic.com", apiKey);
    }

    public AnthropicProvider(String modelId, String baseUrl, String apiKey) {
        this(modelId, baseUrl, apiKey, Map.of(), DEFAULT_CONNECT_TIMEOUT, DEFAULT_IDLE_TIMEOUT);
    }

    public AnthropicProvider(
            String modelId,
            String baseUrl,
            String apiKey,
            Map<String, String> extraHeaders,
            Duration connectTimeout,
            Duration idleTimeout) {
        this.modelId = Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(baseUrl, "baseUrl");
        String normalized = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.endpoint = normalized.endsWith("/v1") ? normalized + "/messages" : normalized + "/v1/messages";
        this.apiKey = apiKey == null ? "" : apiKey;
        this.extraHeaders = extraHeaders == null ? Map.of() : Map.copyOf(extraHeaders);
        this.client = HttpStreams.newClient(Objects.requireNonNull(connectTimeout, "connectTimeout"));
        this.idleTimeout = Objects.requireNonNull(idleTimeout, "idleTimeout");
    }

    @Override
    public String providerId() {
        return "anthropic";
    }

    @Override
    public String modelId() {
        return modelId;
    }

    String endpoint() {
        return endpoint;
    }

    @Override
    public void stream(ChatRequest request, Consumer<ModelEvent> listener, AbortSignal abort) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(listener, "listener");
        Objects.requireNonNull(abort, "abort");
        if (abort.isAborted()) {
            throw ModelException.aborted();
        }

        String payload;
        try {
            payload = MAPPER.writeValueAsString(buildRequestBody(request));
        } catch (RuntimeException e) {
            throw ModelException.invalidResponse("Failed to serialize request: " + e.getMessage(), e);
        }

        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(URI.create(endpoint))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("x-api-key", apiKey)
                .header("anthropic-version", ANTHROPIC_VERSION);
        extraHeaders.forEach(requestBuilder::setHeader);
        HttpRequest httpRequest = requestBuilder
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();

        Map<Integer, ToolCallBuilder> toolCalls = new TreeMap<>();
        long inputTokens = 0;
        long outputTokens = 0;
        long cacheRead = 0;
        long cacheWrite = 0;
        String stopReason = null;
        boolean finished = false;

        try (InputStream body = HttpStreams.sendStreaming(client, httpRequest);
                SseReader reader = new SseReader(body)) {
            while (!finished) {
                SseReader.Event event = reader.nextEvent(idleTimeout, abort);
                if (event == null) {
                    break;
                }
                String data = event.data().trim();
                if (data.isEmpty()) {
                    continue;
                }
                JsonNode node;
                try {
                    node = MAPPER.readTree(data);
                } catch (RuntimeException e) {
                    throw ModelException.invalidResponse("Malformed SSE JSON: " + e.getMessage(), e);
                }
                String type = stringField(node, "type");
                if (type == null || type.isEmpty()) {
                    type = event.event() == null ? "" : event.event();
                }
                switch (type) {
                    case "message_start" -> {
                        JsonNode usage = node.path("message").path("usage");
                        if (usage.isObject()) {
                            inputTokens = usage.path("input_tokens").asLong(inputTokens);
                            outputTokens = usage.path("output_tokens").asLong(outputTokens);
                            cacheRead = usage.path("cache_read_input_tokens").asLong(cacheRead);
                            cacheWrite = usage.path("cache_creation_input_tokens").asLong(cacheWrite);
                        }
                    }
                    case "content_block_start" -> {
                        int index = node.path("index").asInt(0);
                        JsonNode block = node.path("content_block");
                        String blockType = block.path("type").asString("");
                        if ("tool_use".equals(blockType)) {
                            ToolCallBuilder builder = toolCalls.computeIfAbsent(index, ignored -> new ToolCallBuilder());
                            builder.id = block.path("id").asString("");
                            builder.name.append(block.path("name").asString(""));
                            JsonNode input = block.get("input");
                            if (input != null && input.isObject() && !input.isEmpty()) {
                                builder.arguments.append(MAPPER.writeValueAsString(input));
                            }
                        } else if ("text".equals(blockType)) {
                            String text = block.path("text").asString("");
                            if (!text.isEmpty()) {
                                listener.accept(new ModelEvent.TextDelta(text));
                            }
                        } else if ("thinking".equals(blockType)) {
                            String thinking = block.path("thinking").asString("");
                            if (!thinking.isEmpty()) {
                                listener.accept(new ModelEvent.ReasoningDelta(thinking));
                            }
                        }
                    }
                    case "content_block_delta" -> {
                        int index = node.path("index").asInt(0);
                        JsonNode delta = node.path("delta");
                        String deltaType = delta.path("type").asString("");
                        switch (deltaType) {
                            case "text_delta" -> {
                                String text = delta.path("text").asString("");
                                if (!text.isEmpty()) {
                                    listener.accept(new ModelEvent.TextDelta(text));
                                }
                            }
                            case "thinking_delta" -> {
                                String thinking = delta.path("thinking").asString("");
                                if (!thinking.isEmpty()) {
                                    listener.accept(new ModelEvent.ReasoningDelta(thinking));
                                }
                            }
                            case "input_json_delta" -> {
                                String partial = delta.path("partial_json").asString("");
                                if (!partial.isEmpty()) {
                                    ToolCallBuilder builder =
                                            toolCalls.computeIfAbsent(index, ignored -> new ToolCallBuilder());
                                    builder.arguments.append(partial);
                                }
                            }
                            default -> {
                                // signature_delta and future delta types are ignored
                            }
                        }
                    }
                    case "message_delta" -> {
                        JsonNode delta = node.path("delta");
                        if (delta.has("stop_reason")) {
                            stopReason = delta.path("stop_reason").asString(stopReason);
                        }
                        JsonNode usage = node.path("usage");
                        if (usage.isObject()) {
                            if (usage.has("input_tokens")) {
                                inputTokens = usage.path("input_tokens").asLong(inputTokens);
                            }
                            if (usage.has("output_tokens")) {
                                outputTokens = usage.path("output_tokens").asLong(outputTokens);
                            }
                            if (usage.has("cache_read_input_tokens")) {
                                cacheRead = usage.path("cache_read_input_tokens").asLong(cacheRead);
                            }
                            if (usage.has("cache_creation_input_tokens")) {
                                cacheWrite = usage.path("cache_creation_input_tokens").asLong(cacheWrite);
                            }
                        }
                    }
                    case "message_stop" -> finished = true;
                    case "error" -> {
                        JsonNode error = node.path("error");
                        String errorType = error.path("type").asString("error");
                        String message = error.path("message").asString("Anthropic stream error");
                        boolean retryable = switch (errorType) {
                            case "overloaded_error", "api_error", "rate_limit_error", "timeout_error" -> true;
                            default -> false;
                        };
                        throw new ModelException(errorType, message, retryable, null, null);
                    }
                    default -> {
                        // ping and unknown event types are ignored
                    }
                }
            }
        } catch (IOException e) {
            throw ModelException.network("Stream close failed: " + e.getMessage(), e);
        }

        List<ToolCall> calls = new ArrayList<>();
        for (Map.Entry<Integer, ToolCallBuilder> entry : toolCalls.entrySet()) {
            calls.add(entry.getValue().build(entry.getKey()));
        }
        FinishReason finishReason = mapStopReason(stopReason, calls);
        Usage usage = new Usage(inputTokens, outputTokens, cacheRead, cacheWrite);
        listener.accept(new ModelEvent.Completed(finishReason, calls, usage));
    }

    private Map<String, Object> buildRequestBody(ChatRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", modelId);
        body.put("max_tokens", request.maxOutputTokens() != null ? request.maxOutputTokens() : DEFAULT_MAX_TOKENS);
        if (request.temperature() != null) {
            body.put("temperature", request.temperature());
        }
        List<Map<String, Object>> systemBlocks = systemBlocks(request);
        if (!systemBlocks.isEmpty()) {
            body.put("system", systemBlocks);
        }
        body.put("messages", buildMessages(request.messages()));
        if (!request.tools().isEmpty()) {
            body.put("tools", buildTools(request.tools()));
        }
        body.put("stream", true);
        return body;
    }

    private List<Map<String, Object>> systemBlocks(ChatRequest request) {
        List<String> texts = new ArrayList<>();
        if (request.systemPrompt() != null && !request.systemPrompt().isBlank()) {
            texts.add(request.systemPrompt());
        }
        for (Message message : request.messages()) {
            if (message instanceof SystemMessage system && !system.content().isBlank()) {
                texts.add(system.content());
            }
        }
        List<Map<String, Object>> blocks = new ArrayList<>();
        for (String text : texts) {
            Map<String, Object> block = new LinkedHashMap<>();
            block.put("type", "text");
            block.put("text", text);
            blocks.add(block);
        }
        if (!blocks.isEmpty()) {
            blocks.getLast().put("cache_control", Map.of("type", "ephemeral"));
        }
        return blocks;
    }

    private List<Map<String, Object>> buildMessages(List<Message> messages) {
        List<OutMessage> merged = new ArrayList<>();
        for (Message message : messages) {
            String role;
            List<Map<String, Object>> blocks;
            switch (message) {
                case SystemMessage ignored -> {
                    continue;
                }
                case UserMessage m -> {
                    role = "user";
                    blocks = contentBlocks(m.content());
                }
                case AssistantMessage m -> {
                    role = "assistant";
                    blocks = assistantBlocks(m);
                }
                case ToolResultMessage m -> {
                    role = "user";
                    blocks = List.of(toolResultBlock(m));
                }
            }
            if (blocks.isEmpty()) {
                continue;
            }
            if (!merged.isEmpty() && merged.getLast().role.equals(role)) {
                merged.getLast().blocks.addAll(blocks);
            } else {
                OutMessage out = new OutMessage(role);
                out.blocks.addAll(blocks);
                merged.add(out);
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (OutMessage message : merged) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("role", message.role);
            out.put("content", message.blocks);
            result.add(out);
        }
        return result;
    }

    private List<Map<String, Object>> contentBlocks(List<ContentPart> parts) {
        List<Map<String, Object>> blocks = new ArrayList<>();
        for (ContentPart part : parts) {
            switch (part) {
                case TextPart text -> {
                    if (!text.text().isEmpty()) {
                        Map<String, Object> block = new LinkedHashMap<>();
                        block.put("type", "text");
                        block.put("text", text.text());
                        blocks.add(block);
                    }
                }
                case ImagePart image -> blocks.add(imageBlock(image));
            }
        }
        return blocks;
    }

    private List<Map<String, Object>> assistantBlocks(AssistantMessage message) {
        List<Map<String, Object>> blocks = new ArrayList<>(contentBlocks(message.content()));
        for (ToolCall call : message.toolCalls()) {
            Map<String, Object> block = new LinkedHashMap<>();
            block.put("type", "tool_use");
            block.put("id", call.id());
            block.put("name", call.name());
            block.put("input", parseToolInput(call.argumentsJson()));
            blocks.add(block);
        }
        return blocks;
    }

    private Map<String, Object> toolResultBlock(ToolResultMessage message) {
        Map<String, Object> block = new LinkedHashMap<>();
        block.put("type", "tool_result");
        block.put("tool_use_id", message.toolCallId());
        boolean hasImage = message.content().stream().anyMatch(ImagePart.class::isInstance);
        if (hasImage) {
            block.put("content", contentBlocks(message.content()));
        } else {
            block.put("content", joinText(message.content()));
        }
        if (message.isError()) {
            block.put("is_error", true);
        }
        return block;
    }

    private static Map<String, Object> imageBlock(ImagePart image) {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("type", "base64");
        source.put("media_type", image.mediaType());
        source.put("data", image.base64Data());
        Map<String, Object> block = new LinkedHashMap<>();
        block.put("type", "image");
        block.put("source", source);
        return block;
    }

    private static JsonNode parseToolInput(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return MAPPER.createObjectNode();
        }
        try {
            JsonNode node = MAPPER.readTree(argumentsJson);
            return node != null && node.isObject() ? node : MAPPER.createObjectNode();
        } catch (RuntimeException e) {
            throw new ModelException(
                    "invalid_request", "Invalid JSON in tool call arguments: " + e.getMessage(), false, null, e);
        }
    }

    private List<Map<String, Object>> buildTools(List<ToolDefinition> tools) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ToolDefinition tool : tools) {
            Map<String, Object> outTool = new LinkedHashMap<>();
            outTool.put("name", tool.name());
            outTool.put("description", tool.description());
            outTool.put("input_schema", tool.parametersSchema());
            out.add(outTool);
        }
        return out;
    }

    private static String joinText(List<ContentPart> parts) {
        StringBuilder text = new StringBuilder();
        for (ContentPart part : parts) {
            if (part instanceof TextPart textPart) {
                text.append(textPart.text());
            }
        }
        return text.toString();
    }

    private static String stringField(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isString() ? value.stringValue() : null;
    }

    private static FinishReason mapStopReason(String stopReason, List<ToolCall> calls) {
        if (stopReason == null) {
            return calls.isEmpty() ? FinishReason.STOP : FinishReason.TOOL_CALLS;
        }
        return switch (stopReason) {
            case "end_turn", "stop_sequence" -> FinishReason.STOP;
            case "max_tokens" -> FinishReason.LENGTH;
            case "tool_use" -> FinishReason.TOOL_CALLS;
            case "refusal" -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.OTHER;
        };
    }

    private static final class OutMessage {
        final String role;
        final List<Map<String, Object>> blocks = new ArrayList<>();

        OutMessage(String role) {
            this.role = role;
        }
    }
}
