package io.github.tenon.core.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public record ToolDefinition(String name, String description, Map<String, Object> parametersSchema) {

    public ToolDefinition {
        Objects.requireNonNull(name, "name");
        description = description == null ? "" : description;
        parametersSchema = parametersSchema == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(parametersSchema));
    }
}
