package io.github.tenon.core.model;

import java.util.List;
import java.util.Objects;

public record ToolResultMessage(
        String toolCallId, String toolName, List<ContentPart> content, boolean isError) implements Message {

    public ToolResultMessage {
        Objects.requireNonNull(toolCallId, "toolCallId");
        Objects.requireNonNull(toolName, "toolName");
        content = List.copyOf(content);
    }

    public static ToolResultMessage ofText(String toolCallId, String toolName, String text) {
        return new ToolResultMessage(toolCallId, toolName, List.of(new TextPart(text)), false);
    }

    public static ToolResultMessage ofError(String toolCallId, String toolName, String text) {
        return new ToolResultMessage(toolCallId, toolName, List.of(new TextPart(text)), true);
    }
}
