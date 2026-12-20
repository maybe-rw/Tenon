package io.github.tenon.core.agent;

import java.util.ArrayList;
import java.util.List;

import io.github.tenon.core.model.ContentPart;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.tool.ToolResult;

public final class ToolResultSanitizer {

    private ToolResultSanitizer() {}

    public static ToolResult truncate(ToolResult result, int maxChars) {
        if (result == null) {
            return ToolResult.error("Tool returned no result");
        }
        if (maxChars <= 0) {
            return result;
        }
        int totalText = 0;
        for (ContentPart part : result.content()) {
            if (part instanceof TextPart textPart) {
                totalText += textPart.text().length();
            }
        }
        if (totalText <= maxChars) {
            return result;
        }
        String marker = "\n... [truncated " + (totalText - maxChars) + " chars]";
        List<ContentPart> truncated = new ArrayList<>();
        int remaining = maxChars;
        for (ContentPart part : result.content()) {
            if (part instanceof TextPart textPart) {
                if (remaining <= 0) {
                    continue;
                }
                String text = textPart.text();
                if (text.length() <= remaining) {
                    truncated.add(textPart);
                    remaining -= text.length();
                } else {
                    truncated.add(new TextPart(text.substring(0, remaining) + marker));
                    remaining = 0;
                }
            } else {
                truncated.add(part);
            }
        }
        return new ToolResult(truncated, result.isError());
    }
}
