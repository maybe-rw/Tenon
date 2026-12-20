package io.github.tenon.core.provider;

import io.github.tenon.core.model.ToolCall;

final class ToolCallBuilder {

    String id = "";
    final StringBuilder name = new StringBuilder();
    final StringBuilder arguments = new StringBuilder();

    ToolCall build(int fallbackIndex) {
        String callId = id.isBlank() ? "call_" + fallbackIndex : id;
        return new ToolCall(callId, name.toString(), arguments.toString());
    }
}
