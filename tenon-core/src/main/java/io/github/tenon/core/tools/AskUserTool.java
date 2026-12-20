package io.github.tenon.core.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.AskUserOption;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;
import tools.jackson.databind.JsonNode;

public final class AskUserTool implements Tool {

    @Override
    public String name() {
        return "askUser";
    }

    @Override
    public String description() {
        return "Ask one short multiple-choice question when a decision cannot be resolved from context.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "question", Map.of("type", "string", "description", "One clear, specific sentence ending with a question mark"),
                        "options", Map.of(
                                "type", "array",
                                "minItems", 2,
                                "maxItems", 4,
                                "description", "Two to four mutually exclusive choices",
                                "items", Map.of(
                                        "type", "object",
                                        "properties", Map.of(
                                                "label", Map.of("type", "string", "description", "Concise display label"),
                                                "description", Map.of("type", "string", "description", "Short explanation")),
                                        "required", List.of("label", "description")))),
                "required", List.of("question", "options"));
    }

    @Override
    public ToolResult execute(ToolCall call, ToolContext context) {
        try {
            ToolArgs args = ToolArgs.of(call);
            String question = args.requireString("question");
            JsonNode optionsNode = args.optionalArray("options");
            if (optionsNode == null) {
                throw new IllegalArgumentException("Missing required array argument: options");
            }
            List<AskUserOption> options = new ArrayList<>();
            for (JsonNode node : optionsNode) {
                if (!node.isObject()) {
                    throw new IllegalArgumentException("Each option must be an object");
                }
                JsonNode labelNode = node.get("label");
                if (labelNode == null || !labelNode.isString() || labelNode.stringValue().isBlank()) {
                    throw new IllegalArgumentException("Each option requires a non-blank label");
                }
                JsonNode descNode = node.get("description");
                String description = descNode != null && descNode.isString() ? descNode.stringValue() : "";
                options.add(new AskUserOption(labelNode.stringValue(), description));
            }
            if (options.size() < 2 || options.size() > 4) {
                throw new IllegalArgumentException("options must contain between 2 and 4 entries");
            }
            if (context.askUser() == null) {
                return ToolResult.error("askUser is not available in this environment");
            }
            String answer = context.askUser().ask(question, options);
            return ToolResult.ofText(answer == null ? "" : answer);
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        } catch (RuntimeException e) {
            return ToolResult.error("askUser failed: " + e.getMessage());
        }
    }
}
