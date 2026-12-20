package io.github.tenon.core.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.ContentPart;
import io.github.tenon.core.model.FinishReason;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolDefinition;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.model.UserMessage;
import io.github.tenon.core.permission.PermissionGateResult;
import io.github.tenon.core.provider.AbortSignal;
import io.github.tenon.core.provider.ChatRequest;
import io.github.tenon.core.provider.LanguageModel;
import io.github.tenon.core.provider.ModelEvent;
import io.github.tenon.core.provider.ModelException;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolRegistry;
import io.github.tenon.core.tool.ToolResult;

public final class AgentLoop {

    private final LanguageModel model;
    private final ToolRegistry tools;
    private final AgentConfig config;
    private final AgentEnvironment environment;

    public AgentLoop(LanguageModel model, ToolRegistry tools, AgentConfig config) {
        this(model, tools, config, AgentEnvironment.defaults());
    }

    public AgentLoop(LanguageModel model, ToolRegistry tools, AgentConfig config, AgentEnvironment environment) {
        this.model = Objects.requireNonNull(model, "model");
        this.tools = Objects.requireNonNull(tools, "tools");
        this.config = Objects.requireNonNull(config, "config");
        this.environment = Objects.requireNonNull(environment, "environment");
    }

    public AgentResult run(String userInput, LoopState state) {
        return run(userInput, state, event -> {}, AbortSignal.NONE);
    }

    public AgentResult run(String userInput, LoopState state, Consumer<AgentEvent> listener) {
        return run(userInput, state, listener, AbortSignal.NONE);
    }

    public AgentResult run(String userInput, LoopState state, Consumer<AgentEvent> listener, AbortSignal abort) {
        Objects.requireNonNull(userInput, "userInput");
        return run(new UserMessage(List.of(new TextPart(userInput))), state, listener, abort);
    }

    public AgentResult run(Message userMessage, LoopState state, Consumer<AgentEvent> listener, AbortSignal abort) {
        Objects.requireNonNull(userMessage, "userMessage");
        Objects.requireNonNull(state, "state");
        Consumer<AgentEvent> events = listener == null ? event -> {} : listener;
        AbortSignal abortSignal = abort == null ? AbortSignal.NONE : abort;

        if (abortSignal.isAborted()) {
            return finish(new AgentResult("", FinishReason.ABORTED, Usage.ZERO, 0), events);
        }

        state.append(userMessage);
        StringBuilder allText = new StringBuilder();
        Usage totalUsage = Usage.ZERO;
        int rounds = 0;
        FinishReason lastFinish = FinishReason.STOP;

        while (true) {
            if (rounds >= config.maxTurns()) {
                lastFinish = FinishReason.OTHER;
                break;
            }
            rounds++;

            ConversationRepair.repair(state.mutableMessages());
            String systemPrompt = state.systemPrompt().render();
            List<ToolDefinition> activeDefinitions = tools.definitions(
                    tool -> !state.toolState().planMode() || !tool.writeTool());
            int estimated = TokenEstimator.estimateRequest(systemPrompt, state.messages(), activeDefinitions);
            if (estimated > config.compression().thresholdTokens()) {
                ContextCompressor.Result compressed = ContextCompressor.compress(
                        state.messages(), systemPrompt, activeDefinitions, config.compression());
                if (compressed.compacted()) {
                    state.replaceMessages(compressed.messages());
                    events.accept(new AgentEvent.Compacted(
                            compressed.originalTokens(), compressed.newTokens(), compressed.droppedMessages()));
                }
            }

            RoundOutcome outcome = streamRound(state, systemPrompt, activeDefinitions, events, abortSignal, allText);
            if (outcome.aborted()) {
                return finish(new AgentResult(allText.toString(), FinishReason.ABORTED, totalUsage, rounds), events);
            }
            totalUsage = totalUsage.plus(outcome.usage());
            lastFinish = outcome.finishReason();

            List<ContentPart> content = outcome.text().isEmpty() ? List.of() : List.of(new TextPart(outcome.text()));
            List<ToolCall> normalizedCalls = new ArrayList<>();
            for (SanitizedCall call : outcome.toolCalls()) {
                normalizedCalls.add(call.call());
            }
            state.append(new AssistantMessage(content, normalizedCalls));

            if (normalizedCalls.isEmpty()) {
                break;
            }

            boolean abortedDuringTools = executeToolCalls(outcome.toolCalls(), state, events, abortSignal);
            if (abortedDuringTools || abortSignal.isAborted()) {
                return finish(new AgentResult(allText.toString(), FinishReason.ABORTED, totalUsage, rounds), events);
            }
        }

        return finish(new AgentResult(allText.toString(), lastFinish, totalUsage, rounds), events);
    }

    private RoundOutcome streamRound(
            LoopState state,
            String systemPrompt,
            List<ToolDefinition> activeDefinitions,
            Consumer<AgentEvent> events,
            AbortSignal abort,
            StringBuilder allText) {
        RetryPolicy retry = config.retry();
        for (int attempt = 0; ; attempt++) {
            if (abort.isAborted()) {
                return RoundOutcome.abortedOutcome();
            }
            ChatRequest request = new ChatRequest(
                    systemPrompt,
                    List.copyOf(state.messages()),
                    activeDefinitions,
                    config.maxOutputTokens(),
                    config.temperature());
            StringBuilder attemptText = new StringBuilder();
            boolean[] emitted = {false};
            ModelEvent.Completed[] completed = {null};
            try {
                model.stream(
                        request,
                        event -> {
                            switch (event) {
                                case ModelEvent.TextDelta delta -> {
                                    attemptText.append(delta.text());
                                    allText.append(delta.text());
                                    emitted[0] = true;
                                    events.accept(new AgentEvent.TextDelta(delta.text()));
                                }
                                case ModelEvent.ReasoningDelta delta -> {
                                    emitted[0] = true;
                                    events.accept(new AgentEvent.ReasoningDelta(delta.text()));
                                }
                                case ModelEvent.Completed done -> completed[0] = done;
                            }
                        },
                        abort);
            } catch (ModelException e) {
                if ("aborted".equals(e.code()) || abort.isAborted()) {
                    return RoundOutcome.abortedOutcome();
                }
                if (e.retryable() && !emitted[0] && attempt < retry.maxRetries()) {
                    long delay = retry.delayForAttempt(attempt);
                    events.accept(new AgentEvent.Retry(attempt + 1, delay, e.code() + ": " + e.getMessage()));
                    if (!sleepAbortable(delay, abort)) {
                        return RoundOutcome.abortedOutcome();
                    }
                    continue;
                }
                throw e;
            }

            ModelEvent.Completed done = completed[0];
            if (done == null) {
                throw new ModelException(
                        "invalid_response", "Provider completed without a Completed event", false, null, null);
            }
            List<SanitizedCall> calls = new ArrayList<>();
            for (ToolCall call : done.toolCalls()) {
                ToolArguments.Sanitized sanitized = ToolArguments.sanitize(call.argumentsJson());
                calls.add(new SanitizedCall(
                        new ToolCall(call.id(), call.name(), sanitized.json()),
                        sanitized.valid(),
                        call.argumentsJson()));
            }
            return new RoundOutcome(attemptText.toString(), done.finishReason(), done.usage(), calls, false);
        }
    }

    private boolean executeToolCalls(
            List<SanitizedCall> calls, LoopState state, Consumer<AgentEvent> events, AbortSignal abort) {
        for (int i = 0; i < calls.size(); i++) {
            if (abort.isAborted()) {
                appendAbortedResults(calls, i, state);
                return true;
            }
            SanitizedCall sanitizedCall = calls.get(i);
            ToolCall call = sanitizedCall.call();
            events.accept(new AgentEvent.ToolStart(call.id(), call.name(), call.argumentsJson()));

            ToolResult result;
            if (!sanitizedCall.valid()) {
                result = ToolResult.error("Invalid JSON arguments for tool " + call.name() + ": "
                        + snippet(sanitizedCall.rawArguments()));
            } else {
                Optional<Tool> toolOptional = tools.find(call.name());
                if (toolOptional.isEmpty()) {
                    result = ToolResult.error("Unknown tool: " + call.name());
                } else {
                    Tool tool = toolOptional.get();
                    boolean allowed = true;
                    String denial = null;
                    if (state.toolState().planMode() && tool.writeTool()) {
                        allowed = false;
                        denial = "Tool " + call.name() + " is not available in plan mode";
                    } else if (environment.permissions() != null) {
                        PermissionGateResult gate = environment.permissions().check(call);
                        if (!gate.approved()) {
                            allowed = false;
                            denial = gate.message() == null ? "Permission denied for tool " + call.name() : gate.message();
                        }
                    }
                    if (!allowed) {
                        result = ToolResult.error(denial);
                    } else {
                        try {
                            result = tool.execute(
                                    call,
                                    new ToolContext(
                                            abort,
                                            environment.workingDirectory(),
                                            state.toolState(),
                                            environment.askUser()));
                            if (result == null) {
                                result = ToolResult.error("Tool " + call.name() + " returned no result");
                            }
                        } catch (Exception e) {
                            result = ToolResult.error("Tool " + call.name() + " failed: " + e.getMessage());
                        }
                    }
                }
            }
            result = ToolResultSanitizer.truncate(result, config.maxToolResultChars());

            events.accept(new AgentEvent.ToolEnd(call.id(), call.name(), result));
            state.append(new ToolResultMessage(call.id(), call.name(), result.content(), result.isError()));

            if (abort.isAborted() && i + 1 < calls.size()) {
                appendAbortedResults(calls, i + 1, state);
                return true;
            }
        }
        return abort.isAborted();
    }

    private void appendAbortedResults(List<SanitizedCall> calls, int fromIndex, LoopState state) {
        for (int i = fromIndex; i < calls.size(); i++) {
            ToolCall call = calls.get(i).call();
            state.append(ToolResultMessage.ofError(call.id(), call.name(), "Tool call aborted before execution"));
        }
    }

    private AgentResult finish(AgentResult result, Consumer<AgentEvent> events) {
        events.accept(new AgentEvent.TurnCompleted(result));
        return result;
    }

    private static boolean sleepAbortable(long millis, AbortSignal abort) {
        long deadline = System.nanoTime() + millis * 1_000_000L;
        while (true) {
            if (abort.isAborted()) {
                return false;
            }
            long remainingNanos = deadline - System.nanoTime();
            if (remainingNanos <= 0) {
                return true;
            }
            long slice = Math.min(Math.max(1, remainingNanos / 1_000_000L), 25);
            try {
                Thread.sleep(slice);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    private static String snippet(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.strip();
        return trimmed.length() > 200 ? trimmed.substring(0, 200) + "..." : trimmed;
    }

    private record SanitizedCall(ToolCall call, boolean valid, String rawArguments) {}

    private record RoundOutcome(
            String text, FinishReason finishReason, Usage usage, List<SanitizedCall> toolCalls, boolean aborted) {

        static RoundOutcome abortedOutcome() {
            return new RoundOutcome("", FinishReason.ABORTED, Usage.ZERO, List.of(), true);
        }
    }
}
