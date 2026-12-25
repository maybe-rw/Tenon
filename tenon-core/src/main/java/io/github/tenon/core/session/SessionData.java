package io.github.tenon.core.session;

import java.util.List;
import java.util.Objects;

import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.Usage;

public record SessionData(SessionMeta meta, List<Message> messages, Usage usage) {

    public SessionData {
        Objects.requireNonNull(meta, "meta");
        messages = messages == null ? List.of() : List.copyOf(messages);
        usage = usage == null ? Usage.ZERO : usage;
    }
}
