package io.github.tenon.core.model;

import java.util.List;

public record AssistantMessage(List<ContentPart> content, List<ToolCall> toolCalls) implements Message {

    public AssistantMessage {
        content = content == null ? List.of() : List.copyOf(content);
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public static AssistantMessage text(String text) {
        return new AssistantMessage(List.of(new TextPart(text)), List.of());
    }

    public static AssistantMessage toolCalls(List<ToolCall> toolCalls) {
        return new AssistantMessage(List.of(), toolCalls);
    }
}
