package io.github.tenon.core.provider;

import java.util.List;

import io.github.tenon.core.model.FinishReason;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.Usage;

public sealed interface ModelEvent permits ModelEvent.TextDelta, ModelEvent.ReasoningDelta, ModelEvent.Completed {

    record TextDelta(String text) implements ModelEvent {}

    record ReasoningDelta(String text) implements ModelEvent {}

    record Completed(FinishReason finishReason, List<ToolCall> toolCalls, Usage usage) implements ModelEvent {

        public Completed {
            toolCalls = List.copyOf(toolCalls);
        }
    }
}
