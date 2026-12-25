package io.github.tenon.core.config;

import java.nio.file.Path;

public final class TenonPaths {

    private TenonPaths() {}

    public static Path userHome() {
        String override = System.getenv("TENON_HOME");
        if (override != null && !override.isBlank()) {
            return Path.of(override).toAbsolutePath().normalize();
        }
        String home = System.getProperty("user.home", "");
        return Path.of(home, ".tenon").toAbsolutePath().normalize();
    }

    public static Path projectDir(Path workingDirectory) {
        return workingDirectory.toAbsolutePath().normalize().resolve(".tenon");
    }
}
