package io.github.tenon.core.agent;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

public final class ToolArguments {

    public record Sanitized(String json, boolean valid) {}

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private ToolArguments() {}

    public static Sanitized sanitize(String raw) {
        if (raw == null) {
            return new Sanitized("{}", true);
        }
        String candidate = raw.trim();
        if (candidate.startsWith("```")) {
            int firstNewline = candidate.indexOf('\n');
            if (firstNewline >= 0) {
                candidate = candidate.substring(firstNewline + 1).trim();
                if (candidate.endsWith("```")) {
                    candidate = candidate.substring(0, candidate.length() - 3).trim();
                }
            }
        }
        if (candidate.isEmpty()) {
            return new Sanitized("{}", true);
        }
        try {
            JsonNode node = MAPPER.readTree(candidate);
            if (node != null && node.isObject()) {
                return new Sanitized(MAPPER.writeValueAsString(node), true);
            }
            return new Sanitized("{}", false);
        } catch (RuntimeException e) {
            return new Sanitized("{}", false);
        }
    }
}
