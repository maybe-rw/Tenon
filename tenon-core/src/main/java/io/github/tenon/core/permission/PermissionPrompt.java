package io.github.tenon.core.permission;

@FunctionalInterface
public interface PermissionPrompt {

    PermissionReply ask(PermissionRequest request);
}
