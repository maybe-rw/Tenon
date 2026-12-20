package io.github.tenon.core.agent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

import io.github.tenon.core.model.FinishReason;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.provider.AbortSignal;
import io.github.tenon.core.provider.ChatRequest;
import io.github.tenon.core.provider.LanguageModel;
import io.github.tenon.core.provider.ModelEvent;
import io.github.tenon.core.provider.ModelException;

final class ScriptedModel implements LanguageModel {

    interface Behavior {
        void run(ChatRequest request, Consumer<ModelEvent> listener, AbortSignal abort);
    }

    static final Usage DEFAULT_USAGE = new Usage(10, 5, 0, 0);

    private final Deque<Behavior> script = new ArrayDeque<>();
    private final List<ChatRequest> requests = new ArrayList<>();

    ScriptedModel then(Behavior behavior) {
        script.add(behavior);
        return this;
    }

    ScriptedModel thenText(String... chunks) {
        return thenText(Arrays.asList(chunks), DEFAULT_USAGE, FinishReason.STOP);
    }

    ScriptedModel thenText(List<String> chunks, Usage usage, FinishReason finishReason) {
        return then((request, listener, abort) -> {
            for (String chunk : chunks) {
                listener.accept(new ModelEvent.TextDelta(chunk));
            }
            listener.accept(new ModelEvent.Completed(finishReason, List.of(), usage));
        });
    }

    ScriptedModel thenToolCalls(Usage usage, ToolCall... calls) {
        return then((request, listener, abort) ->
                listener.accept(new ModelEvent.Completed(FinishReason.TOOL_CALLS, List.of(calls), usage)));
    }

    ScriptedModel thenThrow(ModelException error) {
        return then((request, listener, abort) -> {
            throw error;
        });
    }

    List<ChatRequest> requests() {
        return requests;
    }

    @Override
    public String providerId() {
        return "scripted";
    }

    @Override
    public String modelId() {
        return "scripted-model";
    }

    @Override
    public void stream(ChatRequest request, Consumer<ModelEvent> listener, AbortSignal abort) {
        requests.add(request);
        Behavior behavior = script.poll();
        if (behavior == null) {
            throw new AssertionError("Unexpected model call #" + requests.size());
        }
        behavior.run(request, listener, abort);
    }
}
