package io.github.tenon.core.model;

import java.util.Objects;

public record SystemMessage(String content) implements Message {

    public SystemMessage {
        Objects.requireNonNull(content, "content");
    }
}
