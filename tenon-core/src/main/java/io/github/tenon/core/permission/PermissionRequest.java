package io.github.tenon.core.permission;

public record PermissionRequest(String toolCallId, String toolName, String argumentsJson, PermissionLevel level) {}
