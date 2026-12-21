package io.github.tenon.cli;

import java.util.ArrayDeque;
import java.util.ArrayList;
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

public final class FakeModel implements LanguageModel {

    public interface Round {
        void run(ChatRequest request, Consumer<ModelEvent> listener, AbortSignal abort);
    }

    private final Deque<Round> rounds = new ArrayDeque<>();
    private final List<ChatRequest> requests = new ArrayList<>();

    public FakeModel then(Round round) {
        rounds.add(round);
        return this;
    }

    public FakeModel thenText(String... chunks) {
        return then((request, listener, abort) -> {
            for (String chunk : chunks) {
                listener.accept(new ModelEvent.TextDelta(chunk));
            }
            listener.accept(new ModelEvent.Completed(FinishReason.STOP, List.of(), new Usage(10, 5, 0, 0)));
        });
    }

    public FakeModel thenToolCalls(ToolCall... calls) {
        return then((request, listener, abort) ->
                listener.accept(new ModelEvent.Completed(FinishReason.TOOL_CALLS, List.of(calls), Usage.ZERO)));
    }

    public List<ChatRequest> requests() {
        return requests;
    }

    @Override
    public String providerId() {
        return "fake";
    }

    @Override
    public String modelId() {
        return "fake-model";
    }

    @Override
    public void stream(ChatRequest request, Consumer<ModelEvent> listener, AbortSignal abort) {
        requests.add(request);
        Round round = rounds.poll();
        if (round == null) {
            throw new AssertionError("Unexpected model call #" + requests.size());
        }
        round.run(request, listener, abort);
    }
}
