package io.github.tenon.core.agent;

import java.nio.file.Path;

import io.github.tenon.core.hook.HookEngine;
import io.github.tenon.core.permission.PermissionManager;
import io.github.tenon.core.tool.AskUserHandler;

public record AgentEnvironment(
        Path workingDirectory, PermissionManager permissions, AskUserHandler askUser, HookEngine hooks) {

    public AgentEnvironment {
        workingDirectory = workingDirectory == null
                ? Path.of("").toAbsolutePath().normalize()
                : workingDirectory.toAbsolutePath().normalize();
        hooks = hooks == null ? HookEngine.disabled() : hooks;
    }

    public AgentEnvironment(Path workingDirectory, PermissionManager permissions, AskUserHandler askUser) {
        this(workingDirectory, permissions, askUser, HookEngine.disabled());
    }

    public static AgentEnvironment defaults() {
        return new AgentEnvironment(Path.of("").toAbsolutePath().normalize(), null, null, HookEngine.disabled());
    }
}
