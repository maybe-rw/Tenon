package io.github.tenon.cli;

import io.github.tenon.core.TenonVersion;

public record BuildInfo(String name, String version) {

    public static BuildInfo current() {
        return new BuildInfo("tenon", TenonVersion.VERSION);
    }
}
