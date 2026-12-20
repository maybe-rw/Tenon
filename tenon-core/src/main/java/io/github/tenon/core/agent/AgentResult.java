package io.github.tenon.core.agent;

import io.github.tenon.core.model.FinishReason;
import io.github.tenon.core.model.Usage;

public record AgentResult(String text, FinishReason finishReason, Usage usage, int rounds) {

    public boolean completed() {
        return finishReason == FinishReason.STOP
                || finishReason == FinishReason.LENGTH
                || finishReason == FinishReason.TOOL_CALLS
                || finishReason == FinishReason.CONTENT_FILTER
                || finishReason == FinishReason.OTHER;
    }
}
