package io.github.tenon.core.tool;

import java.util.ArrayList;
import java.util.List;

import io.github.tenon.core.model.ContentPart;
import io.github.tenon.core.model.TextPart;

public record ToolResult(List<ContentPart> content, boolean isError) {

    public ToolResult {
        content = List.copyOf(content);
    }

    public static ToolResult ofText(String text) {
        return new ToolResult(List.of(new TextPart(text)), false);
    }

    public static ToolResult error(String text) {
        return new ToolResult(List.of(new TextPart(text)), true);
    }

    public String text() {
        StringBuilder builder = new StringBuilder();
        for (ContentPart part : content) {
            if (part instanceof TextPart textPart) {
                builder.append(textPart.text());
            }
        }
        return builder.toString();
    }

    public ToolResult withContent(List<ContentPart> newContent) {
        return new ToolResult(new ArrayList<>(newContent), isError);
    }

    public ToolResult appendText(String extra) {
        if (extra == null || extra.isEmpty()) {
            return this;
        }
        List<ContentPart> combined = new ArrayList<>(content);
        combined.add(new TextPart(extra));
        return new ToolResult(combined, isError);
    }
}
