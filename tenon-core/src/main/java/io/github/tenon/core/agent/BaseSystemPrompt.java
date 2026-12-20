package io.github.tenon.core.agent;

import java.nio.file.Path;

public final class BaseSystemPrompt {

    private BaseSystemPrompt() {}

    public static String render(Path workingDirectory) {
        String cwd = workingDirectory.toAbsolutePath().normalize().toString();
        return """
                You are Tenon, an AI coding agent working inside the user's project directory.
                Use the available tools to inspect files, search the codebase, run commands, and make changes.
                Read before editing, keep changes minimal, and report concisely what you did.
                Working directory: %s"""
                .formatted(cwd);
    }
}
