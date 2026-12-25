package io.github.tenon.core.session;

import java.time.Instant;
import java.util.Objects;

public record SessionMeta(
        String id,
        String title,
        Instant createdAt,
        Instant updatedAt,
        String model,
        String workingDirectory,
        int messageCount) {

    public SessionMeta {
        Objects.requireNonNull(id, "id");
        title = title == null ? "" : title;
        createdAt = createdAt == null ? Instant.EPOCH : createdAt;
        updatedAt = updatedAt == null ? createdAt : updatedAt;
        model = model == null ? "" : model;
        workingDirectory = workingDirectory == null ? "" : workingDirectory;
        if (messageCount < 0) {
            messageCount = 0;
        }
    }
}
