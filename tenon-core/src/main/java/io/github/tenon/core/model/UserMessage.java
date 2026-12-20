package io.github.tenon.core.model;

import java.util.List;

public record UserMessage(List<ContentPart> content) implements Message {

    public UserMessage {
        content = List.copyOf(content);
        if (content.isEmpty()) {
            throw new IllegalArgumentException("user message must contain at least one content part");
        }
    }

    public static UserMessage ofText(String text) {
        return new UserMessage(List.of(new TextPart(text)));
    }
}
