package io.github.tenon.core.tool;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import io.github.tenon.core.model.ToolDefinition;

public final class ToolRegistry {

    private final Map<String, Tool> tools = new LinkedHashMap<>();

    public ToolRegistry() {}

    public ToolRegistry(Collection<? extends Tool> tools) {
        for (Tool tool : tools) {
            register(tool);
        }
    }

    public void register(Tool tool) {
        Objects.requireNonNull(tool, "tool");
        Objects.requireNonNull(tool.name(), "tool.name");
        if (tools.putIfAbsent(tool.name(), tool) != null) {
            throw new IllegalArgumentException("Duplicate tool: " + tool.name());
        }
    }

    public Optional<Tool> find(String name) {
        return Optional.ofNullable(tools.get(name));
    }

    public List<ToolDefinition> definitions() {
        return definitions(tool -> true);
    }

    public List<ToolDefinition> definitions(Predicate<Tool> filter) {
        return tools.values().stream()
                .filter(filter)
                .map(tool -> new ToolDefinition(tool.name(), tool.description(), tool.inputSchema()))
                .toList();
    }

    public Set<String> names() {
        return Set.copyOf(tools.keySet());
    }

    public int size() {
        return tools.size();
    }
}
