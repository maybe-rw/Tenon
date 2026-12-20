package io.github.tenon.core.tool;

import java.nio.file.Path;
import java.util.Objects;

import io.github.tenon.core.provider.AbortSignal;

public record ToolContext(
        AbortSignal abortSignal,
        Path workingDirectory,
        ToolSessionState session,
        AskUserHandler askUser) {

    public ToolContext {
        abortSignal = abortSignal == null ? AbortSignal.NONE : abortSignal;
        workingDirectory = workingDirectory == null
                ? Path.of("").toAbsolutePath().normalize()
                : workingDirectory.toAbsolutePath().normalize();
        session = Objects.requireNonNullElseGet(session, ToolSessionState::new);
    }

    public ToolContext(AbortSignal abortSignal) {
        this(abortSignal, null, null, null);
    }

    public static ToolContext none() {
        return new ToolContext(AbortSignal.NONE);
    }
}
