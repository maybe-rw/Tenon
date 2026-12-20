package io.github.tenon.core.tools;

import java.util.List;
import java.util.Map;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;

public final class EnterPlanModeTool implements Tool {

    @Override
    public String name() {
        return "enterPlanMode";
    }

    @Override
    public String description() {
        return "Enter plan mode: inspect the code with read-only tools and present a plan before making changes.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "topic", Map.of("type", "string", "description", "Optional 3-5 word lowercase slug for the plan")));
    }

    @Override
    public ToolResult execute(ToolCall call, ToolContext context) {
        try {
            ToolArgs args = ToolArgs.of(call);
            String topic = args.optionalString("topic");
            context.session().setPlanMode(true);
            String message = "Plan mode enabled. Write tools are disabled until you call exitPlanMode.";
            if (topic != null && !topic.isBlank()) {
                message += " Topic: " + topic;
            }
            return ToolResult.ofText(message);
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        }
    }
}
