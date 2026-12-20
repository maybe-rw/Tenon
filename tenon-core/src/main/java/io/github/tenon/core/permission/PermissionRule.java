package io.github.tenon.core.permission;

import java.util.Objects;

public record PermissionRule(String toolName, String pattern) {

    public PermissionRule {
        Objects.requireNonNull(toolName, "toolName");
        Objects.requireNonNull(pattern, "pattern");
    }
}
