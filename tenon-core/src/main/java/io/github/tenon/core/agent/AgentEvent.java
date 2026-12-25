package io.github.tenon.core.agent;

import io.github.tenon.core.hook.HookEvent;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.ToolResult;

public sealed interface AgentEvent
        permits AgentEvent.TextDelta,
                AgentEvent.ReasoningDelta,
                AgentEvent.ToolStart,
                AgentEvent.ToolEnd,
                AgentEvent.Retry,
                AgentEvent.Compacted,
                AgentEvent.HookBlocked,
                AgentEvent.TurnCompleted {

    record TextDelta(String text) implements AgentEvent {}

    record ReasoningDelta(String text) implements AgentEvent {}

    record ToolStart(String callId, String toolName, String argumentsJson) implements AgentEvent {}

    record ToolEnd(String callId, String toolName, ToolResult result) implements AgentEvent {}

    record Retry(int attempt, long delayMillis, String reason) implements AgentEvent {}

    record Compacted(int beforeTokens, int afterTokens, int droppedMessages) implements AgentEvent {}

    record HookBlocked(HookEvent hook, String message) implements AgentEvent {}

    record TurnCompleted(AgentResult result) implements AgentEvent {}
}
