package io.github.tenon.core.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.ContentPart;
import io.github.tenon.core.model.FinishReason;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolDefinition;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.model.UserMessage;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class OpenAiCompatibleProviderTest {

    private static String data(String json) {
        return "data: " + json + "\n\n";
    }

    private static OpenAiCompatibleProvider provider(TestHttpServer server, Duration idleTimeout) {
        return new OpenAiCompatibleProvider(
                "openai",
                "gpt-test",
                server.baseUrl() + "/v1",
                "sk-test",
                Map.of(),
                Duration.ofSeconds(2),
                idleTimeout);
    }

    @Test
    void streamsTextUsageAndSendsExpectedRequest() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> TestHttpServer.sse(
                exchange,
                data("{\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"Hel\"},\"finish_reason\":null}]}"),
                data("{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"lo\"},\"finish_reason\":null}]}"),
                data("{\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}"),
                data("{\"choices\":[],\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":3,\"prompt_tokens_details\":{\"cached_tokens\":4}}}"),
                data("[DONE]")))) {
            ToolDefinition tool = new ToolDefinition(
                    "readFile", "Read a file", Map.of("type", "object", "properties", Map.of("path", Map.of("type", "string"))));
            ChatRequest request = new ChatRequest(
                    "You are tenon.", List.of(UserMessage.ofText("hi")), List.of(tool), 256, 0.2);

            List<ModelEvent> events = new ArrayList<>();
            provider(server, Duration.ofSeconds(5)).stream(request, events::add);

            assertEquals(3, events.size());
            assertEquals(new ModelEvent.TextDelta("Hel"), events.get(0));
            assertEquals(new ModelEvent.TextDelta("lo"), events.get(1));
            ModelEvent.Completed completed = assertInstanceOf(ModelEvent.Completed.class, events.get(2));
            assertEquals(FinishReason.STOP, completed.finishReason());
            assertEquals(List.of(), completed.toolCalls());
            assertEquals(new Usage(12, 3, 4, 0), completed.usage());

            TestHttpServer.RecordedRequest recorded = server.lastRequest();
            assertEquals("POST", recorded.method());
            assertEquals("/v1/chat/completions", recorded.path());
            assertEquals("Bearer sk-test", recorded.header("Authorization"));
            JsonNode body = recorded.json();
            assertEquals("gpt-test", body.path("model").asString());
            assertTrue(body.path("stream").asBoolean());
            assertTrue(body.path("stream_options").path("include_usage").asBoolean());
            assertEquals(256, body.path("max_tokens").asInt());
            assertEquals(0.2, body.path("temperature").asDouble(), 0.0001);
            assertEquals("system", body.path("messages").get(0).path("role").asString());
            assertEquals("You are tenon.", body.path("messages").get(0).path("content").asString());
            assertEquals("user", body.path("messages").get(1).path("role").asString());
            assertEquals("hi", body.path("messages").get(1).path("content").asString());
            assertEquals("readFile", body.path("tools").get(0).path("function").path("name").asString());
        }
    }

    @Test
    void assemblesToolCallFragments() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> TestHttpServer.sse(
                exchange,
                data("{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\",\"function\":{\"name\":\"readFile\",\"arguments\":\"{\\\"pa\"}}]}}]}"),
                data("{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"th\\\":\\\"a.txt\\\"}\"}}]}}]}"),
                data("{\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"tool_calls\"}]}"),
                data("[DONE]")))) {
            List<ModelEvent> events = new ArrayList<>();
            provider(server, Duration.ofSeconds(5))
                    .stream(ChatRequest.of(null, UserMessage.ofText("read")), events::add);

            ModelEvent.Completed completed = assertInstanceOf(ModelEvent.Completed.class, events.getLast());
            assertEquals(FinishReason.TOOL_CALLS, completed.finishReason());
            assertEquals(List.of(new ToolCall("call_1", "readFile", "{\"path\":\"a.txt\"}")), completed.toolCalls());
        }
    }

    @Test
    void emitsReasoningDeltas() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> TestHttpServer.sse(
                exchange,
                data("{\"choices\":[{\"index\":0,\"delta\":{\"reasoning_content\":\"think\"}}]}"),
                data("{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}"),
                data("[DONE]")))) {
            List<ModelEvent> events = new ArrayList<>();
            provider(server, Duration.ofSeconds(5))
                    .stream(ChatRequest.of(null, UserMessage.ofText("hi")), events::add);

            assertEquals(new ModelEvent.ReasoningDelta("think"), events.get(0));
            assertEquals(new ModelEvent.TextDelta("ok"), events.get(1));
        }
    }

    @Test
    void serializesConversationWithImagesAndToolMessages() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> TestHttpServer.sse(
                exchange, data("{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}"), data("[DONE]")))) {
            List<io.github.tenon.core.model.Message> messages = List.of(
                    new UserMessage(List.of(ContentPart.text("look"), ContentPart.image("image/png", "AAAA"))),
                    new AssistantMessage(
                            List.of(ContentPart.text("calling")),
                            List.of(new ToolCall("call_1", "readFile", "{\"path\":\"a.txt\"}"))),
                    ToolResultMessage.ofText("call_1", "readFile", "file body"));
            List<ModelEvent> events = new ArrayList<>();
            provider(server, Duration.ofSeconds(5)).stream(ChatRequest.of(null, messages), events::add);

            JsonNode sent = server.lastRequest().json().path("messages");
            JsonNode user = sent.get(0);
            assertEquals("user", user.path("role").asString());
            assertEquals("text", user.path("content").get(0).path("type").asString());
            assertEquals("image_url", user.path("content").get(1).path("type").asString());
            assertEquals(
                    "data:image/png;base64,AAAA",
                    user.path("content").get(1).path("image_url").path("url").asString());
            JsonNode assistant = sent.get(1);
            assertEquals("assistant", assistant.path("role").asString());
            assertEquals("calling", assistant.path("content").asString());
            assertEquals("call_1", assistant.path("tool_calls").get(0).path("id").asString());
            assertEquals("readFile", assistant.path("tool_calls").get(0).path("function").path("name").asString());
            JsonNode tool = sent.get(2);
            assertEquals("tool", tool.path("role").asString());
            assertEquals("call_1", tool.path("tool_call_id").asString());
            assertEquals("file body", tool.path("content").asString());
        }
    }

    @Test
    void mapsHttpErrorsToModelExceptions() throws Exception {
        try (TestHttpServer server = new TestHttpServer(
                (exchange, request) -> TestHttpServer.jsonError(exchange, 429, "{\"error\":\"rate limited\"}"))) {
            ModelException error = assertThrows(
                    ModelException.class,
                    () -> provider(server, Duration.ofSeconds(5))
                            .stream(ChatRequest.of(null, UserMessage.ofText("hi")), event -> {}));

            assertEquals("http_429", error.code());
            assertEquals(429, error.statusCode());
            assertTrue(error.retryable());

            try (TestHttpServer unauthorized = new TestHttpServer(
                    (exchange, request) -> TestHttpServer.jsonError(exchange, 401, "{\"error\":\"bad key\"}"))) {
                ModelException authError = assertThrows(
                        ModelException.class,
                        () -> provider(unauthorized, Duration.ofSeconds(5))
                                .stream(ChatRequest.of(null, UserMessage.ofText("hi")), event -> {}));

                assertEquals("http_401", authError.code());
                assertFalse(authError.retryable());
            }
        }
    }

    @Test
    void timesOutWhenStreamGoesIdle() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> {
            TestHttpServer.sseOpen(exchange, data("{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"a\"}}]}"));
            Thread.sleep(5000);
        })) {
            long started = System.nanoTime();
            ModelException error = assertThrows(
                    ModelException.class,
                    () -> provider(server, Duration.ofMillis(150))
                            .stream(ChatRequest.of(null, UserMessage.ofText("hi")), event -> {}));
            long elapsedMillis = Duration.ofNanos(System.nanoTime() - started).toMillis();

            assertEquals("timeout", error.code());
            assertTrue(error.retryable());
            assertTrue(elapsedMillis < 2000, "timed out too slowly: " + elapsedMillis + "ms");
        }
    }

    @Test
    void abortsMidStream() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> {
            TestHttpServer.sseOpen(exchange, data("{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"a\"}}]}"));
            Thread.sleep(5000);
        })) {
            AtomicBoolean aborted = new AtomicBoolean(false);
            long started = System.nanoTime();
            ModelException error = assertThrows(
                    ModelException.class,
                    () -> provider(server, Duration.ofSeconds(10))
                            .stream(
                                    ChatRequest.of(null, UserMessage.ofText("hi")),
                                    event -> {
                                        if (event instanceof ModelEvent.TextDelta) {
                                            aborted.set(true);
                                        }
                                    },
                                    aborted::get));
            long elapsedMillis = Duration.ofNanos(System.nanoTime() - started).toMillis();

            assertEquals("aborted", error.code());
            assertFalse(error.retryable());
            assertTrue(elapsedMillis < 2000, "abort took too long: " + elapsedMillis + "ms");
        }
    }

    @Test
    void completedEventWithoutDoneMarkerStillCompletes() throws Exception {
        try (TestHttpServer server = new TestHttpServer((exchange, request) -> TestHttpServer.sse(
                exchange, data("{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"hi\"},\"finish_reason\":\"stop\"}]}")))) {
            List<ModelEvent> events = new ArrayList<>();
            provider(server, Duration.ofSeconds(5))
                    .stream(ChatRequest.of(null, UserMessage.ofText("hi")), events::add);

            assertNotNull(events.getLast());
            ModelEvent.Completed completed = assertInstanceOf(ModelEvent.Completed.class, events.getLast());
            assertEquals(FinishReason.STOP, completed.finishReason());
        }
    }
}
