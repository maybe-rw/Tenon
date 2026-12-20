package io.github.tenon.core.permission;

public record PermissionReply(PermissionChoice choice, String feedback) {

    public PermissionReply {
        choice = choice == null ? PermissionChoice.DENY : choice;
    }

    public static PermissionReply allow() {
        return new PermissionReply(PermissionChoice.ALLOW, null);
    }

    public static PermissionReply alwaysAllow() {
        return new PermissionReply(PermissionChoice.ALWAYS_ALLOW, null);
    }

    public static PermissionReply deny() {
        return new PermissionReply(PermissionChoice.DENY, null);
    }

    public static PermissionReply deny(String feedback) {
        return new PermissionReply(PermissionChoice.DENY, feedback);
    }
}
