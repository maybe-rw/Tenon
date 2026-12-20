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

public final class OpenAiCompatibleProvider implements LanguageModel {

    static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(15);
    static final Duration DEFAULT_IDLE_TIMEOUT = Duration.ofSeconds(120);

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final String providerId;
    private final String modelId;
    private final String baseUrl;
    private final String apiKey;
    private final Map<String, String> extraHeaders;
    private final HttpClient client;
    private final Duration idleTimeout;

    public OpenAiCompatibleProvider(String providerId, String modelId, String baseUrl, String apiKey) {
        this(providerId, modelId, baseUrl, apiKey, Map.of(), DEFAULT_CONNECT_TIMEOUT, DEFAULT_IDLE_TIMEOUT);
    }

    public OpenAiCompatibleProvider(
            String providerId,
            String modelId,
            String baseUrl,
            String apiKey,
            Map<String, String> extraHeaders,
            Duration connectTimeout,
            Duration idleTimeout) {
        this.providerId = Objects.requireNonNull(providerId, "providerId");
        this.modelId = Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(baseUrl, "baseUrl");
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.apiKey = apiKey == null ? "" : apiKey;
        this.extraHeaders = extraHeaders == null ? Map.of() : Map.copyOf(extraHeaders);
        this.client = HttpStreams.newClient(Objects.requireNonNull(connectTimeout, "connectTimeout"));
        this.idleTimeout = Objects.requireNonNull(idleTimeout, "idleTimeout");
    }

    @Override
    public String providerId() {
        return providerId;
    }

    @Override
    public String modelId() {
        return modelId;
    }

    String endpoint() {
        return baseUrl + "/chat/completions";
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

        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(URI.create(endpoint()))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + apiKey);
        extraHeaders.forEach(requestBuilder::setHeader);
        HttpRequest httpRequest = requestBuilder
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();

        Map<Integer, ToolCallBuilder> toolCalls = new TreeMap<>();
        FinishReason finishReason = null;
        Usage usage = Usage.ZERO;

        try (InputStream body = HttpStreams.sendStreaming(client, httpRequest);
                SseReader reader = new SseReader(body)) {
            while (true) {
                SseReader.Event event = reader.nextEvent(idleTimeout, abort);
                if (event == null) {
                    break;
                }
                String data = event.data().trim();
                if (data.isEmpty()) {
                    continue;
                }
                if (data.equals("[DONE]")) {
                    break;
                }
                JsonNode chunk;
                try {
                    chunk = MAPPER.readTree(data);
                } catch (RuntimeException e) {
                    throw ModelException.invalidResponse("Malformed SSE JSON: " + e.getMessage(), e);
                }
                JsonNode usageNode = chunk.get("usage");
                if (usageNode != null && usageNode.isObject()) {
                    usage = parseUsage(usageNode, usage);
                }
                JsonNode choices = chunk.get("choices");
                if (choices == null || !choices.isArray() || choices.isEmpty()) {
                    continue;
                }
                JsonNode choice = choices.get(0);
                JsonNode delta = choice.get("delta");
                if (delta != null && delta.isObject()) {
                    emitDelta(delta, listener, toolCalls);
                }
                String reason = stringField(choice, "finish_reason");
                if (reason != null && !reason.isEmpty()) {
                    finishReason = mapFinishReason(reason);
                }
            }
        } catch (IOException e) {
            throw ModelException.network("Stream close failed: " + e.getMessage(), e);
        }

        List<ToolCall> calls = new ArrayList<>();
        for (Map.Entry<Integer, ToolCallBuilder> entry : toolCalls.entrySet()) {
            calls.add(entry.getValue().build(entry.getKey()));
        }
        FinishReason finalReason = finishReason != null
                ? finishReason
                : (calls.isEmpty() ? FinishReason.STOP : FinishReason.TOOL_CALLS);
        listener.accept(new ModelEvent.Completed(finalReason, calls, usage));
    }

    private void emitDelta(
            JsonNode delta, Consumer<ModelEvent> listener, Map<Integer, ToolCallBuilder> toolCalls) {
        String content = stringField(delta, "content");
        if (content != null && !content.isEmpty()) {
            listener.accept(new ModelEvent.TextDelta(content));
        }
        String reasoning = stringField(delta, "reasoning_content");
        if (reasoning == null) {
            reasoning = stringField(delta, "reasoning");
        }
        if (reasoning != null && !reasoning.isEmpty()) {
            listener.accept(new ModelEvent.ReasoningDelta(reasoning));
        }
        JsonNode calls = delta.get("tool_calls");
        if (calls != null && calls.isArray()) {
            for (JsonNode call : calls) {
                int index = call.path("index").asInt(0);
                ToolCallBuilder builder = toolCalls.computeIfAbsent(index, ignored -> new ToolCallBuilder());
                String id = stringField(call, "id");
                if (id != null && !id.isEmpty()) {
                    builder.id = id;
                }
                JsonNode function = call.get("function");
                if (function != null && function.isObject()) {
                    String name = stringField(function, "name");
                    if (name != null && !name.isEmpty()) {
                        builder.name.append(name);
                    }
                    String arguments = stringField(function, "arguments");
                    if (arguments != null && !arguments.isEmpty()) {
                        builder.arguments.append(arguments);
                    }
                }
            }
        }
    }

    private Map<String, Object> buildRequestBody(ChatRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", modelId);
        body.put("stream", true);
        body.put("stream_options", Map.of("include_usage", true));
        if (request.maxOutputTokens() != null) {
            body.put("max_tokens", request.maxOutputTokens());
        }
        if (request.temperature() != null) {
            body.put("temperature", request.temperature());
        }
        body.put("messages", buildMessages(request));
        if (!request.tools().isEmpty()) {
            body.put("tools", buildTools(request.tools()));
        }
        return body;
    }

    private List<Map<String, Object>> buildMessages(ChatRequest request) {
        List<Map<String, Object>> messages = new ArrayList<>();
        if (request.systemPrompt() != null && !request.systemPrompt().isBlank()) {
            Map<String, Object> system = new LinkedHashMap<>();
            system.put("role", "system");
            system.put("content", request.systemPrompt());
            messages.add(system);
        }
        for (Message message : request.messages()) {
            switch (message) {
                case SystemMessage m -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("role", "system");
                    out.put("content", m.content());
                    messages.add(out);
                }
                case UserMessage m -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("role", "user");
                    out.put("content", userContent(m.content()));
                    messages.add(out);
                }
                case AssistantMessage m -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("role", "assistant");
                    String text = joinText(m.content());
                    out.put("content", text.isEmpty() && !m.toolCalls().isEmpty() ? null : text);
                    if (!m.toolCalls().isEmpty()) {
                        List<Map<String, Object>> toolCalls = new ArrayList<>();
                        for (ToolCall call : m.toolCalls()) {
                            Map<String, Object> function = new LinkedHashMap<>();
                            function.put("name", call.name());
                            function.put("arguments", call.argumentsJson());
                            Map<String, Object> outCall = new LinkedHashMap<>();
                            outCall.put("id", call.id());
                            outCall.put("type", "function");
                            outCall.put("function", function);
                            toolCalls.add(outCall);
                        }
                        out.put("tool_calls", toolCalls);
                    }
                    messages.add(out);
                }
                case ToolResultMessage m -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("role", "tool");
                    out.put("tool_call_id", m.toolCallId());
                    out.put("content", joinText(m.content()));
                    messages.add(out);
                }
            }
        }
        return messages;
    }

    private Object userContent(List<ContentPart> parts) {
        boolean hasImage = parts.stream().anyMatch(ImagePart.class::isInstance);
        if (!hasImage) {
            return joinText(parts);
        }
        List<Map<String, Object>> blocks = new ArrayList<>();
        for (ContentPart part : parts) {
            switch (part) {
                case TextPart text -> {
                    Map<String, Object> block = new LinkedHashMap<>();
                    block.put("type", "text");
                    block.put("text", text.text());
                    blocks.add(block);
                }
                case ImagePart image -> {
                    Map<String, Object> url = new LinkedHashMap<>();
                    url.put("url", "data:" + image.mediaType() + ";base64," + image.base64Data());
                    Map<String, Object> block = new LinkedHashMap<>();
                    block.put("type", "image_url");
                    block.put("image_url", url);
                    blocks.add(block);
                }
            }
        }
        return blocks;
    }

    private List<Map<String, Object>> buildTools(List<ToolDefinition> tools) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ToolDefinition tool : tools) {
            Map<String, Object> function = new LinkedHashMap<>();
            function.put("name", tool.name());
            function.put("description", tool.description());
            function.put("parameters", tool.parametersSchema());
            Map<String, Object> outTool = new LinkedHashMap<>();
            outTool.put("type", "function");
            outTool.put("function", function);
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

    private static Usage parseUsage(JsonNode node, Usage previous) {
        long input = node.has("prompt_tokens") ? node.path("prompt_tokens").asLong(previous.inputTokens()) : previous.inputTokens();
        long output = node.has("completion_tokens")
                ? node.path("completion_tokens").asLong(previous.outputTokens())
                : previous.outputTokens();
        long cacheRead = previous.cacheReadInputTokens();
        JsonNode details = node.get("prompt_tokens_details");
        if (details != null && details.isObject() && details.has("cached_tokens")) {
            cacheRead = details.path("cached_tokens").asLong(cacheRead);
        }
        if (node.has("prompt_cache_hit_tokens")) {
            cacheRead = node.path("prompt_cache_hit_tokens").asLong(cacheRead);
        }
        return new Usage(input, output, cacheRead, previous.cacheWriteInputTokens());
    }

    private static FinishReason mapFinishReason(String reason) {
        return switch (reason) {
            case "stop" -> FinishReason.STOP;
            case "length" -> FinishReason.LENGTH;
            case "tool_calls", "function_call" -> FinishReason.TOOL_CALLS;
            case "content_filter" -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.OTHER;
        };
    }
}
