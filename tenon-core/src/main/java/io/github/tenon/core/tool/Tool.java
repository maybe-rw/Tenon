package io.github.tenon.core.tool;

import java.util.Map;

import io.github.tenon.core.model.ToolCall;

public interface Tool {

    String name();

    String description();

    Map<String, Object> inputSchema();

    default boolean writeTool() {
        return false;
    }

    ToolResult execute(ToolCall call, ToolContext context) throws Exception;
}
