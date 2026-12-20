package io.github.tenon.core.tools;

import java.util.List;
import java.util.Map;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;

public final class ExitPlanModeTool implements Tool {

    @Override
    public String name() {
        return "exitPlanMode";
    }

    @Override
    public String description() {
        return "Exit plan mode when the plan is ready, re-enabling write tools.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "plan", Map.of("type", "string", "description", "Optional plan text to present")));
    }

    @Override
    public ToolResult execute(ToolCall call, ToolContext context) {
        try {
            ToolArgs args = ToolArgs.of(call);
            String plan = args.optionalString("plan");
            context.session().setPlanMode(false);
            if (plan != null && !plan.isBlank()) {
                return ToolResult.ofText("Plan mode disabled. Plan:\n" + plan);
            }
            return ToolResult.ofText("Plan mode disabled.");
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        }
    }
}
