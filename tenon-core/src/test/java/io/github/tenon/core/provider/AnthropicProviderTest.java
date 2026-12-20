package io.github.tenon.core.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.FinishReason;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolDefinition;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.model.UserMessage;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class AnthropicProviderTest {

    private static String event(String name, String json) {
        return "event: " + name + "\ndata: " + json + "\n\n";
    }

    private static AnthropicProvider provider(TestHttpServer server) {
        return new AnthropicProvider(
                "claude-test",
                server.baseUrl(),
                "ant-key",
                Map.of(),
                Duration.ofSeconds(2),
                Duration.ofSeconds(5));
    }

    @Test
    void streamsTextThinkingUsageAndSendsExpectedRequest() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> TestHttpServer.sse(
                exchange,
                event("message_start", "{\"type\":\"message_start\",\"message\":{\"id\":\"m1\",\"usage\":{\"input_tokens\":20,\"output_tokens\":1,\"cache_read_input_tokens\":5,\"cache_creation_input_tokens\":2}}}"),
                event("content_block_start", "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"thinking\",\"thinking\":\"\"}}"),
                event("content_block_delta", "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"hmm\"}}"),
                event("content_block_start", "{\"type\":\"content_block_start\",\"index\":1,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}"),
                event("content_block_delta", "{\"type\":\"content_block_delta\",\"index\":1,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hi\"}}"),
                event("message_delta", "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":4}}"),
                event("message_stop", "{\"type\":\"message_stop\"}")))) {
            ToolDefinition tool = new ToolDefinition(
                    "readFile", "Read a file", Map.of("type", "object", "properties", Map.of("path", Map.of("type", "string"))));
            ChatRequest request = new ChatRequest(
                    "You are tenon.", List.of(UserMessage.ofText("yo")), List.of(tool), 512, null);

            List<ModelEvent> events = new ArrayList<>();
            provider(server).stream(request, events::add);

            assertEquals(3, events.size());
            assertEquals(new ModelEvent.ReasoningDelta("hmm"), events.get(0));
            assertEquals(new ModelEvent.TextDelta("Hi"), events.get(1));
            ModelEvent.Completed completed = assertInstanceOf(ModelEvent.Completed.class, events.get(2));
            assertEquals(FinishReason.STOP, completed.finishReason());
            assertEquals(List.of(), completed.toolCalls());
            assertEquals(new Usage(20, 4, 5, 2), completed.usage());

            TestHttpServer.RecordedRequest recorded = server.lastRequest();
            assertEquals("POST", recorded.method());
            assertEquals("/v1/messages", recorded.path());
            assertEquals("ant-key", recorded.header("x-api-key"));
            assertEquals("2023-06-01", recorded.header("anthropic-version"));
            JsonNode body = recorded.json();
            assertEquals("claude-test", body.path("model").asString());
            assertEquals(512, body.path("max_tokens").asInt());
            assertTrue(body.path("stream").asBoolean());
            JsonNode system = body.path("system");
            assertEquals("text", system.get(0).path("type").asString());
            assertEquals("You are tenon.", system.get(0).path("text").asString());
            assertEquals("ephemeral", system.get(0).path("cache_control").path("type").asString());
            JsonNode messages = body.path("messages");
            assertEquals("user", messages.get(0).path("role").asString());
            assertEquals("text", messages.get(0).path("content").get(0).path("type").asString());
            assertEquals("yo", messages.get(0).path("content").get(0).path("text").asString());
            assertEquals("readFile", body.path("tools").get(0).path("name").asString());
            assertEquals("object", body.path("tools").get(0).path("input_schema").path("type").asString());
        }
    }

    @Test
    void assemblesToolUseAndConvertsConversation() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> TestHttpServer.sse(
                exchange,
                event("content_block_start", "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"tool_use\",\"id\":\"toolu_1\",\"name\":\"readFile\",\"input\":{}}}"),
                event("content_block_delta", "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"{\\\"path\\\":\"}}"),
                event("content_block_delta", "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"\\\"a.txt\\\"}\"}}"),
                event("content_block_stop", "{\"type\":\"content_block_stop\",\"index\":0}"),
                event("message_delta", "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"tool_use\"},\"usage\":{\"output_tokens\":7}}"),
                event("message_stop", "{\"type\":\"message_stop\"}")))) {
            List<io.github.tenon.core.model.Message> messages = List.of(
                    UserMessage.ofText("read a.txt"),
                    new AssistantMessage(
                            List.of(), List.of(new ToolCall("toolu_1", "readFile", "{\"path\":\"a.txt\"}"))),
                    ToolResultMessage.ofText("toolu_1", "readFile", "content"));
            List<ModelEvent> events = new ArrayList<>();
            provider(server).stream(ChatRequest.of(null, messages), events::add);

            ModelEvent.Completed completed = assertInstanceOf(ModelEvent.Completed.class, events.getLast());
            assertEquals(FinishReason.TOOL_CALLS, completed.finishReason());
            assertEquals(List.of(new ToolCall("toolu_1", "readFile", "{\"path\":\"a.txt\"}")), completed.toolCalls());
            assertEquals(new Usage(0, 7, 0, 0), completed.usage());

            JsonNode sent = server.lastRequest().json().path("messages");
            assertEquals(3, sent.size());
            assertEquals("user", sent.get(0).path("role").asString());
            assertEquals("assistant", sent.get(1).path("role").asString());
            JsonNode toolUse = sent.get(1).path("content").get(0);
            assertEquals("tool_use", toolUse.path("type").asString());
            assertEquals("toolu_1", toolUse.path("id").asString());
            assertEquals("a.txt", toolUse.path("input").path("path").asString());
            JsonNode toolResult = sent.get(2).path("content").get(0);
            assertEquals("user", sent.get(2).path("role").asString());
            assertEquals("tool_result", toolResult.path("type").asString());
            assertEquals("toolu_1", toolResult.path("tool_use_id").asString());
            assertEquals("content", toolResult.path("content").asString());
        }
    }

    @Test
    void mergesAdjacentToolResultsIntoOneUserMessage() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> TestHttpServer.sse(
                exchange,
                event("message_delta", "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":1}}"),
                event("message_stop", "{\"type\":\"message_stop\"}")))) {
            List<io.github.tenon.core.model.Message> messages = List.of(
                    UserMessage.ofText("run two"),
                    AssistantMessage.toolCalls(List.of(
                            new ToolCall("toolu_1", "a", "{}"), new ToolCall("toolu_2", "b", "{}"))),
                    ToolResultMessage.ofText("toolu_1", "a", "one"),
                    ToolResultMessage.ofError("toolu_2", "b", "boom"));
            List<ModelEvent> events = new ArrayList<>();
            provider(server).stream(ChatRequest.of(null, messages), events::add);

            JsonNode sent = server.lastRequest().json().path("messages");
            assertEquals(3, sent.size());
            JsonNode last = sent.get(2);
            assertEquals("user", last.path("role").asString());
            assertEquals(2, last.path("content").size());
            assertEquals("tool_result", last.path("content").get(0).path("type").asString());
            assertFalse(last.path("content").get(0).path("is_error").asBoolean(false));
            assertEquals("tool_result", last.path("content").get(1).path("type").asString());
            assertTrue(last.path("content").get(1).path("is_error").asBoolean(true));
        }
    }

    @Test
    void throwsRetryableModelExceptionOnErrorEvent() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> TestHttpServer.sse(
                exchange,
                event("error", "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}")))) {
            ModelException error = assertThrows(
                    ModelException.class,
                    () -> provider(server).stream(ChatRequest.of(null, UserMessage.ofText("hi")), event -> {}));

            assertEquals("overloaded_error", error.code());
            assertTrue(error.getMessage().contains("Overloaded"));
            assertTrue(error.retryable());
        }
    }

    @Test
    void usesDefaultMaxTokensWhenNotSpecified() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> TestHttpServer.sse(
                exchange,
                event("message_delta", "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                event("message_stop", "{\"type\":\"message_stop\"}")))) {
            provider(server).stream(ChatRequest.of(null, UserMessage.ofText("hi")), event -> {});

            assertEquals(8192, server.lastRequest().json().path("max_tokens").asInt());
        }
    }
}
