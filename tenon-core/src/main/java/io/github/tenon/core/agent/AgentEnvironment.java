package io.github.tenon.core.agent;

import java.nio.file.Path;

import io.github.tenon.core.permission.PermissionManager;
import io.github.tenon.core.tool.AskUserHandler;

public record AgentEnvironment(Path workingDirectory, PermissionManager permissions, AskUserHandler askUser) {

    public AgentEnvironment {
        workingDirectory = workingDirectory == null
                ? Path.of("").toAbsolutePath().normalize()
                : workingDirectory.toAbsolutePath().normalize();
    }

    public static AgentEnvironment defaults() {
        return new AgentEnvironment(Path.of("").toAbsolutePath().normalize(), null, null);
    }
}
