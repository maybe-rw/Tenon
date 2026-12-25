package io.github.tenon.core.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.ContentPart;
import io.github.tenon.core.model.FinishReason;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.SystemMessage;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.model.UserMessage;
import io.github.tenon.core.provider.ChatRequest;
import io.github.tenon.core.provider.ModelEvent;
import io.github.tenon.core.provider.ModelException;
import io.github.tenon.core.session.ConversationJournal;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolRegistry;
import io.github.tenon.core.tool.ToolResult;
import org.junit.jupiter.api.Test;

class AgentLoopTest {

    private static Tool tool(String name, Function<ToolCall, ToolResult> handler) {
        return new Tool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return name + " tool";
            }

            @Override
            public Map<String, Object> inputSchema() {
                return Map.of("type", "object");
            }

            @Override
            public ToolResult execute(ToolCall call, ToolContext context) {
                return handler.apply(call);
            }
        };
    }

    private static String messageText(Message message) {
        List<ContentPart> content = switch (message) {
            case UserMessage m -> m.content();
            case AssistantMessage m -> m.content();
            case io.github.tenon.core.model.ToolResultMessage m -> m.content();
            case SystemMessage m -> List.of(new TextPart(m.content()));
        };
        return content.stream()
                .filter(TextPart.class::isInstance)
                .map(part -> ((TextPart) part).text())
                .reduce("", String::concat);
    }

    @Test
    void textRoundCompletesAndStoresHistory() {
        ScriptedModel model = new ScriptedModel().thenText("Hel", "lo");
        AgentLoop loop = new AgentLoop(model, new ToolRegistry(), AgentConfig.defaults());
        LoopState state = new LoopState("You are tenon.");
        List<AgentEvent> events = new ArrayList<>();

        AgentResult result = loop.run("hi", state, events::add);

        assertEquals("Hello", result.text());
        assertEquals(FinishReason.STOP, result.finishReason());
        assertEquals(1, result.rounds());
        assertEquals(ScriptedModel.DEFAULT_USAGE, result.usage());
        assertEquals(2, state.messages().size());
        UserMessage user = assertInstanceOf(UserMessage.class, state.messages().get(0));
        assertEquals("hi", messageText(user));
        AssistantMessage assistant = assertInstanceOf(AssistantMessage.class, state.messages().get(1));
        assertEquals("Hello", messageText(assistant));
        assertEquals(2, events.stream().filter(AgentEvent.TextDelta.class::isInstance).count());
        AgentEvent.TurnCompleted turnCompleted = assertInstanceOf(AgentEvent.TurnCompleted.class, events.getLast());
        assertEquals(result, turnCompleted.result());

        ChatRequest request = model.requests().getFirst();
        assertEquals("You are tenon.", request.systemPrompt());
        assertEquals(1, request.messages().size());
        assertEquals("hi", messageText(request.messages().get(0)));
    }

    @Test
    void systemPromptIsStableAcrossRoundsUntilInvalidated() {
        AtomicInteger renders = new AtomicInteger();
        SystemPromptBuilder builder = new SystemPromptBuilder(() -> {
            renders.incrementAndGet();
            return "stable prompt";
        });
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(Usage.ZERO, new ToolCall("c1", "echo", "{\"text\":\"a\"}"))
                .thenText("done")
                .thenText("second");
        ToolRegistry registry = new ToolRegistry(List.of(tool("echo", call -> ToolResult.ofText("ok"))));
        AgentLoop loop = new AgentLoop(model, registry, AgentConfig.defaults());
        LoopState state = new LoopState(builder);

        loop.run("first", state);
        assertEquals(1, renders.get());
        assertEquals("stable prompt", model.requests().get(0).systemPrompt());
        assertEquals("stable prompt", model.requests().get(1).systemPrompt());

        state.systemPrompt().invalidate();
        loop.run("second", state);
        assertEquals(2, renders.get());
        assertEquals("stable prompt", model.requests().get(2).systemPrompt());
    }

    @Test
    void toolCallRoundLoopsUntilStop() {
        AtomicReference<ToolCall> received = new AtomicReference<>();
        AtomicInteger toolInvocations = new AtomicInteger();
        ToolRegistry registry = new ToolRegistry(List.of(tool("echo", call -> {
            received.set(call);
            toolInvocations.incrementAndGet();
            return ToolResult.ofText("tool-output");
        })));
        ScriptedModel model = new ScriptedModel()
                .then((request, listener, abort) -> {
                    listener.accept(new ModelEvent.TextDelta("reading "));
                    listener.accept(new ModelEvent.Completed(
                            FinishReason.TOOL_CALLS,
                            List.of(new ToolCall("call_1", "echo", "{\"text\":\"hi\"}")),
                            new Usage(10, 5, 0, 0)));
                })
                .thenText("done");
        AgentLoop loop = new AgentLoop(model, registry, AgentConfig.defaults());
        LoopState state = new LoopState("sys");
        List<AgentEvent> events = new ArrayList<>();

        AgentResult result = loop.run("go", state, events::add);

        assertEquals("reading done", result.text());
        assertEquals(FinishReason.STOP, result.finishReason());
        assertEquals(2, result.rounds());
        assertEquals(new Usage(20, 10, 0, 0), result.usage());
        assertEquals(1, toolInvocations.get());
        assertEquals("{\"text\":\"hi\"}", received.get().argumentsJson());
        assertEquals(4, state.messages().size());
        UserMessage user = assertInstanceOf(UserMessage.class, state.messages().get(0));
        assertEquals("go", messageText(user));
        AssistantMessage assistant = assertInstanceOf(AssistantMessage.class, state.messages().get(1));
        assertEquals("reading ", messageText(assistant));
        assertEquals(1, assistant.toolCalls().size());
        ToolResultMessage toolResult = assertInstanceOf(ToolResultMessage.class, state.messages().get(2));
        assertEquals("call_1", toolResult.toolCallId());
        assertEquals("echo", toolResult.toolName());
        assertEquals("tool-output", messageText(toolResult));
        assertFalse(toolResult.isError());
        AssistantMessage finalAssistant = assertInstanceOf(AssistantMessage.class, state.messages().get(3));
        assertEquals("done", messageText(finalAssistant));

        assertTrue(events.stream().anyMatch(event -> event instanceof AgentEvent.ToolStart start
                && start.callId().equals("call_1")
                && start.toolName().equals("echo")));
        assertTrue(events.stream().anyMatch(event -> event instanceof AgentEvent.ToolEnd end
                && end.callId().equals("call_1")
                && end.result().text().equals("tool-output")));

        ChatRequest secondRequest = model.requests().get(1);
        assertEquals(3, secondRequest.messages().size());
        assertEquals(1, secondRequest.tools().size());
        assertEquals("echo", secondRequest.tools().getFirst().name());
    }

    @Test
    void invalidUnknownAndFailingToolsBecomeErrorResults() {
        Tool boom = new Tool() {
            @Override
            public String name() {
                return "boom";
            }

            @Override
            public String description() {
                return "always fails";
            }

            @Override
            public Map<String, Object> inputSchema() {
                return Map.of("type", "object");
            }

            @Override
            public ToolResult execute(ToolCall call, ToolContext context) throws Exception {
                throw new java.io.IOException("kaput");
            }
        };
        AtomicInteger echoCalls = new AtomicInteger();
        ToolRegistry registry = new ToolRegistry(List.of(
                boom, tool("echo", call -> {
                    echoCalls.incrementAndGet();
                    return ToolResult.ofText("should not run");
                })));
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(
                        Usage.ZERO,
                        new ToolCall("c1", "nope", "{}"),
                        new ToolCall("c2", "boom", "{}"),
                        new ToolCall("c3", "echo", "{not json"))
                .thenText("recovered");
        AgentLoop loop = new AgentLoop(model, registry, AgentConfig.defaults());
        LoopState state = new LoopState("sys");

        AgentResult result = loop.run("go", state);

        assertEquals("recovered", result.text());
        assertEquals(2, result.rounds());
        assertEquals(0, echoCalls.get());
        AssistantMessage assistant = assertInstanceOf(AssistantMessage.class, state.messages().get(1));
        assertEquals(3, assistant.toolCalls().size());
        assertEquals("{}", assistant.toolCalls().get(2).argumentsJson());
        ToolResultMessage first = assertInstanceOf(ToolResultMessage.class, state.messages().get(2));
        ToolResultMessage second = assertInstanceOf(ToolResultMessage.class, state.messages().get(3));
        ToolResultMessage third = assertInstanceOf(ToolResultMessage.class, state.messages().get(4));
        assertTrue(first.isError());
        assertTrue(messageText(first).contains("Unknown tool: nope"));
        assertTrue(second.isError());
        assertTrue(messageText(second).contains("Tool boom failed: kaput"));
        assertTrue(third.isError());
        assertTrue(messageText(third).contains("Invalid JSON arguments for tool echo"));
    }

    @Test
    void sanitizesFencedToolArgumentsAndTruncatesResults() {
        AtomicReference<String> receivedArgs = new AtomicReference<>();
        ToolRegistry registry = new ToolRegistry(List.of(tool("echo", call -> {
            receivedArgs.set(call.argumentsJson());
            return ToolResult.ofText("x".repeat(300));
        })));
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(Usage.ZERO, new ToolCall("c1", "echo", "```json\n{\"text\":\"hi\"}\n```"))
                .thenText("done");
        AgentConfig config = AgentConfig.defaults().withMaxToolResultChars(50);
        AgentLoop loop = new AgentLoop(model, registry, config);
        LoopState state = new LoopState("sys");
        List<AgentEvent> events = new ArrayList<>();

        loop.run("go", state, events::add);

        assertEquals("{\"text\":\"hi\"}", receivedArgs.get());
        ToolResultMessage toolResult = assertInstanceOf(ToolResultMessage.class, state.messages().get(2));
        String text = messageText(toolResult);
        assertTrue(text.startsWith("x".repeat(50)));
        assertTrue(text.contains("[truncated 250 chars]"), text);
        AgentEvent.ToolEnd toolEnd = events.stream()
                .filter(AgentEvent.ToolEnd.class::isInstance)
                .map(AgentEvent.ToolEnd.class::cast)
                .findFirst()
                .orElseThrow();
        assertTrue(toolEnd.result().text().contains("[truncated 250 chars]"));
    }

    @Test
    void retriesRetryableErrorBeforeAnyOutput() {
        ScriptedModel model = new ScriptedModel()
                .thenThrow(new ModelException("http_429", "rate limited", true, 429, null))
                .thenText("ok");
        AgentConfig config = AgentConfig.defaults().withRetry(new RetryPolicy(2, 1, 5));
        AgentLoop loop = new AgentLoop(model, new ToolRegistry(), config);
        LoopState state = new LoopState("sys");
        List<AgentEvent> events = new ArrayList<>();

        AgentResult result = loop.run("hi", state, events::add);

        assertEquals("ok", result.text());
        assertEquals(1, result.rounds());
        assertEquals(2, model.requests().size());
        List<AgentEvent.Retry> retries = events.stream()
                .filter(AgentEvent.Retry.class::isInstance)
                .map(AgentEvent.Retry.class::cast)
                .toList();
        assertEquals(1, retries.size());
        assertEquals(1, retries.getFirst().attempt());
        assertEquals(1, retries.getFirst().delayMillis());
        assertTrue(retries.getFirst().reason().contains("http_429"));
        assertEquals(2, state.messages().size());
    }

    @Test
    void doesNotRetryAfterPartialOutput() {
        ScriptedModel model = new ScriptedModel().then((request, listener, abort) -> {
            listener.accept(new ModelEvent.TextDelta("partial"));
            throw new ModelException("timeout", "idle timeout", true, null, null);
        });
        AgentConfig config = AgentConfig.defaults().withRetry(new RetryPolicy(3, 1, 5));
        AgentLoop loop = new AgentLoop(model, new ToolRegistry(), config);
        LoopState state = new LoopState("sys");
        List<AgentEvent> events = new ArrayList<>();

        ModelException error = assertThrows(ModelException.class, () -> loop.run("hi", state, events::add));

        assertEquals("timeout", error.code());
        assertEquals(1, model.requests().size());
        assertTrue(events.stream().noneMatch(AgentEvent.Retry.class::isInstance));
        assertEquals(1, state.messages().size());
    }

    @Test
    void doesNotRetryNonRetryableAndGivesUpAfterMaxRetries() {
        ScriptedModel nonRetryable = new ScriptedModel()
                .thenThrow(new ModelException("http_401", "bad key", false, 401, null))
                .thenText("unreachable");
        AgentConfig config = AgentConfig.defaults().withRetry(new RetryPolicy(2, 1, 5));
        ModelException authError = assertThrows(
                ModelException.class,
                () -> new AgentLoop(nonRetryable, new ToolRegistry(), config).run("hi", new LoopState("sys")));
        assertEquals("http_401", authError.code());
        assertEquals(1, nonRetryable.requests().size());

        ScriptedModel flaky = new ScriptedModel()
                .thenThrow(new ModelException("network_error", "boom", true, null, null))
                .thenThrow(new ModelException("network_error", "boom", true, null, null))
                .thenThrow(new ModelException("network_error", "boom", true, null, null))
                .thenText("unreachable");
        List<AgentEvent> events = new ArrayList<>();
        ModelException exhausted = assertThrows(
                ModelException.class,
                () -> new AgentLoop(flaky, new ToolRegistry(), config).run("hi", new LoopState("sys"), events::add));
        assertEquals("network_error", exhausted.code());
        assertEquals(3, flaky.requests().size());
        assertEquals(2, events.stream().filter(AgentEvent.Retry.class::isInstance).count());
    }

    @Test
    void abortBeforeStartReturnsAbortedWithoutMessages() {
        ScriptedModel model = new ScriptedModel();
        AgentLoop loop = new AgentLoop(model, new ToolRegistry(), AgentConfig.defaults());
        LoopState state = new LoopState("sys");
        List<AgentEvent> events = new ArrayList<>();

        AgentResult result = loop.run("hi", state, events::add, () -> true);

        assertEquals(FinishReason.ABORTED, result.finishReason());
        assertEquals(0, result.rounds());
        assertTrue(state.messages().isEmpty());
        assertTrue(model.requests().isEmpty());
        assertInstanceOf(AgentEvent.TurnCompleted.class, events.getLast());
    }

    @Test
    void abortDuringToolRoundFillsAllToolResults() {
        AtomicBoolean aborted = new AtomicBoolean(false);
        AtomicInteger secondCalls = new AtomicInteger();
        ToolRegistry registry = new ToolRegistry(List.of(
                tool("first", call -> {
                    aborted.set(true);
                    return ToolResult.ofText("first-ok");
                }),
                tool("second", call -> {
                    secondCalls.incrementAndGet();
                    return ToolResult.ofText("should not run");
                })));
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(
                        Usage.ZERO,
                        new ToolCall("c1", "first", "{}"),
                        new ToolCall("c2", "second", "{}"));
        AgentLoop loop = new AgentLoop(model, registry, AgentConfig.defaults());
        LoopState state = new LoopState("sys");

        AgentResult result = loop.run("go", state, event -> {}, aborted::get);

        assertEquals(FinishReason.ABORTED, result.finishReason());
        assertEquals(1, model.requests().size());
        assertEquals(0, secondCalls.get());
        assertEquals(4, state.messages().size());
        ToolResultMessage first = assertInstanceOf(ToolResultMessage.class, state.messages().get(2));
        ToolResultMessage second = assertInstanceOf(ToolResultMessage.class, state.messages().get(3));
        assertFalse(first.isError());
        assertEquals("first-ok", messageText(first));
        assertTrue(second.isError());
        assertEquals("c2", second.toolCallId());
        assertTrue(messageText(second).contains("aborted"));
    }

    @Test
    void maxTurnsStopsLoop() {
        ToolRegistry registry = new ToolRegistry(List.of(tool("echo", call -> ToolResult.ofText("ok"))));
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(Usage.ZERO, new ToolCall("c1", "echo", "{}"));
        AgentLoop loop = new AgentLoop(model, registry, AgentConfig.defaults().withMaxTurns(1));
        LoopState state = new LoopState("sys");

        AgentResult result = loop.run("go", state);

        assertEquals(FinishReason.OTHER, result.finishReason());
        assertEquals(1, result.rounds());
        assertEquals(1, model.requests().size());
        assertEquals(3, state.messages().size());
    }

    @Test
    void compactsHistoryBeforeModelRequest() {
        List<Message> initial = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            initial.add(UserMessage.ofText("u".repeat(40) + i));
            initial.add(AssistantMessage.text("a".repeat(400) + i));
        }
        List<Message> withNewUser = new ArrayList<>(initial);
        withNewUser.add(UserMessage.ofText("new question"));
        int fullTokens = TokenEstimator.estimateRequest("sys", withNewUser, List.of());
        CompressionPolicy policy = new CompressionPolicy((int) Math.ceil(fullTokens / 0.8) - 10, 0.8, 80);

        ScriptedModel model = new ScriptedModel().thenText("ok");
        AgentLoop loop = new AgentLoop(
                model,
                new ToolRegistry(),
                AgentConfig.defaults().withCompression(policy));
        LoopState state = new LoopState(SystemPromptBuilder.staticPrompt("sys"), initial);
        List<AgentEvent> events = new ArrayList<>();

        AgentResult result = loop.run("new question", state, events::add);

        assertEquals("ok", result.text());
        AgentEvent.Compacted compacted = events.stream()
                .filter(AgentEvent.Compacted.class::isInstance)
                .map(AgentEvent.Compacted.class::cast)
                .findFirst()
                .orElseThrow();
        assertTrue(compacted.droppedMessages() > 0);
        assertTrue(compacted.afterTokens() < compacted.beforeTokens());

        ChatRequest request = model.requests().getFirst();
        assertTrue(request.messages().size() < withNewUser.size());
        SystemMessage marker = assertInstanceOf(SystemMessage.class, request.messages().getFirst());
        assertTrue(marker.content().contains("Conversation compacted"));
        Message last = request.messages().getLast();
        assertInstanceOf(UserMessage.class, last);
        assertEquals("new question", messageText(last));
        assertTrue(request.messages().stream().noneMatch(ToolResultMessage.class::isInstance));
    }

    @Test
    void journalsMessagesAndUsageAcrossToolRounds() {
        ToolRegistry registry = new ToolRegistry(List.of(tool("echo", call -> ToolResult.ofText("ok"))));
        ScriptedModel model = new ScriptedModel()
                .thenToolCalls(new Usage(10, 5, 0, 0), new ToolCall("c1", "echo", "{}"))
                .thenText("done");
        List<Message> recorded = new ArrayList<>();
        List<Usage> recordedUsage = new ArrayList<>();
        List<Integer> compactions = new ArrayList<>();
        ConversationJournal journal = new ConversationJournal() {
            @Override
            public void onMessage(Message message) {
                recorded.add(message);
            }

            @Override
            public void onCompaction(
                    List<Message> messages, int beforeTokens, int afterTokens, int droppedMessages) {
                compactions.add(droppedMessages);
            }

            @Override
            public void onUsage(Usage usage) {
                recordedUsage.add(usage);
            }
        };
        AgentLoop loop = new AgentLoop(
                model, registry, AgentConfig.defaults(), AgentEnvironment.defaults(), journal);
        LoopState state = new LoopState("sys");

        AgentResult result = loop.run("go", state);

        assertEquals(state.messages(), recorded);
        assertEquals(4, recorded.size());
        assertEquals(List.of(result.usage()), recordedUsage);
        assertTrue(compactions.isEmpty());
    }

    @Test
    void journalsCompactionSnapshot() {
        List<Message> initial = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            initial.add(UserMessage.ofText("u".repeat(40) + i));
            initial.add(AssistantMessage.text("a".repeat(400) + i));
        }
        List<Message> withNewUser = new ArrayList<>(initial);
        withNewUser.add(UserMessage.ofText("new question"));
        int fullTokens = TokenEstimator.estimateRequest("sys", withNewUser, List.of());
        CompressionPolicy policy = new CompressionPolicy((int) Math.ceil(fullTokens / 0.8) - 10, 0.8, 80);
        List<Message> snapshot = new ArrayList<>();
        ConversationJournal journal = new ConversationJournal() {
            @Override
            public void onCompaction(
                    List<Message> messages, int beforeTokens, int afterTokens, int droppedMessages) {
                snapshot.clear();
                snapshot.addAll(messages);
            }
        };
        ScriptedModel model = new ScriptedModel().thenText("ok");
        AgentLoop loop = new AgentLoop(
                model,
                new ToolRegistry(),
                AgentConfig.defaults().withCompression(policy),
                AgentEnvironment.defaults(),
                journal);
        LoopState state = new LoopState(SystemPromptBuilder.staticPrompt("sys"), initial);

        loop.run("new question", state);

        assertFalse(snapshot.isEmpty());
        assertEquals(model.requests().getFirst().messages(), snapshot);
        assertInstanceOf(SystemMessage.class, snapshot.getFirst());
    }
}
