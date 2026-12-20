package io.github.tenon.core.permission;

public record PermissionGateResult(boolean approved, String message) {

    public static PermissionGateResult allow() {
        return new PermissionGateResult(true, null);
    }

    public static PermissionGateResult deny(String message) {
        return new PermissionGateResult(false, message);
    }
}
