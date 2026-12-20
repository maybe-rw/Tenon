package io.github.tenon.core.tools;

import java.util.ArrayList;
import java.util.List;

import io.github.tenon.core.model.ToolCall;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

final class ToolArgs {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final JsonNode root;

    private ToolArgs(JsonNode root) {
        this.root = root;
    }

    static ToolArgs of(ToolCall call) {
        String raw = call.argumentsJson();
        if (raw == null || raw.isBlank()) {
            return new ToolArgs(MAPPER.createObjectNode());
        }
        try {
            JsonNode node = MAPPER.readTree(raw);
            if (node == null || !node.isObject()) {
                throw new IllegalArgumentException("Tool arguments must be a JSON object");
            }
            return new ToolArgs(node);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid JSON arguments: " + e.getMessage(), e);
        }
    }

    String requireString(String name) {
        JsonNode node = root.get(name);
        if (node == null || !node.isString()) {
            throw new IllegalArgumentException("Missing required string argument: " + name);
        }
        return node.stringValue();
    }

    String optionalString(String name) {
        JsonNode node = root.get(name);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isString()) {
            throw new IllegalArgumentException("Argument must be a string: " + name);
        }
        return node.stringValue();
    }

    Integer optionalInt(String name) {
        JsonNode node = root.get(name);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isNumber()) {
            throw new IllegalArgumentException("Argument must be an integer: " + name);
        }
        return node.intValue();
    }

    Boolean optionalBoolean(String name) {
        JsonNode node = root.get(name);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isBoolean()) {
            throw new IllegalArgumentException("Argument must be a boolean: " + name);
        }
        return node.booleanValue();
    }

    JsonNode optionalArray(String name) {
        JsonNode node = root.get(name);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isArray()) {
            throw new IllegalArgumentException("Argument must be an array: " + name);
        }
        return node;
    }

    List<String> optionalStringList(String name) {
        JsonNode node = optionalArray(name);
        if (node == null) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isString()) {
                throw new IllegalArgumentException("Argument must be an array of strings: " + name);
            }
            values.add(item.stringValue());
        }
        return values;
    }
}
