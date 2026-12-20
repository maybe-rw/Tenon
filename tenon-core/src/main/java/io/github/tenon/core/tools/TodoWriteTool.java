package io.github.tenon.core.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.TodoItem;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;
import tools.jackson.databind.JsonNode;

public final class TodoWriteTool implements Tool {

    private static final Set<String> STATUSES = Set.of("pending", "in_progress", "completed");

    @Override
    public String name() {
        return "todoWrite";
    }

    @Override
    public String description() {
        return "Replace the complete live checklist for the current work. Pass the full updated array every call.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "explanation", Map.of("type", "string", "description", "Optional reason for the update"),
                        "todos", Map.of(
                                "type", "array",
                                "description", "Complete replacement list of todos",
                                "items", Map.of(
                                        "type", "object",
                                        "properties", Map.of(
                                                "content", Map.of("type", "string", "description", "Task label"),
                                                "activeForm", Map.of("type", "string", "description", "Active UI label"),
                                                "status", Map.of(
                                                        "type", "string",
                                                        "enum", List.of("pending", "in_progress", "completed")))))),
                "required", List.of("todos"));
    }

    @Override
    public ToolResult execute(ToolCall call, ToolContext context) {
        try {
            ToolArgs args = ToolArgs.of(call);
            args.optionalString("explanation");
            JsonNode todosNode = args.optionalArray("todos");
            if (todosNode == null) {
                throw new IllegalArgumentException("Missing required array argument: todos");
            }
            List<TodoItem> items = new ArrayList<>();
            for (JsonNode node : todosNode) {
                if (!node.isObject()) {
                    throw new IllegalArgumentException("Each todo must be an object");
                }
                JsonNode contentNode = node.get("content");
                if (contentNode == null || !contentNode.isString() || contentNode.stringValue().isBlank()) {
                    throw new IllegalArgumentException("Each todo requires a non-blank content string");
                }
                String content = contentNode.stringValue();
                JsonNode activeNode = node.get("activeForm");
                String activeForm = activeNode != null && activeNode.isString() ? activeNode.stringValue() : "";
                JsonNode statusNode = node.get("status");
                String status = statusNode != null && statusNode.isString() ? statusNode.stringValue() : "pending";
                if (!STATUSES.contains(status)) {
                    throw new IllegalArgumentException("Invalid todo status: " + status);
                }
                items.add(new TodoItem(content, activeForm, status));
            }
            if (items.isEmpty() || items.stream().allMatch(item -> "completed".equals(item.status()))) {
                context.session().setTodos(List.of());
                return ToolResult.ofText(items.isEmpty()
                        ? "Todo list cleared"
                        : "Todo list cleared (all " + items.size() + " items completed)");
            }
            context.session().setTodos(items);
            StringBuilder summary = new StringBuilder("Todo list updated (" + items.size() + " items):");
            for (TodoItem item : items) {
                summary.append("\n- [").append(item.status()).append("] ").append(item.content());
                if (!item.activeForm().isEmpty()) {
                    summary.append(" (").append(item.activeForm()).append(")");
                }
            }
            return ToolResult.ofText(summary.toString());
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        }
    }
}
