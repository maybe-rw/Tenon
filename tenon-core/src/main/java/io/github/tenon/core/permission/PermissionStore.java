package io.github.tenon.core.permission;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

public final class PermissionStore {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final Path workingDirectory;

    public PermissionStore(Path workingDirectory) {
        this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
    }

    public Path filePath() {
        return workingDirectory.resolve(".tenon").resolve("permissions.json");
    }

    public List<PermissionRule> load() {
        Path file = filePath();
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            JsonNode root = MAPPER.readTree(Files.readString(file, StandardCharsets.UTF_8));
            JsonNode rulesNode = root == null ? null : root.get("rules");
            if (rulesNode == null || !rulesNode.isArray()) {
                return List.of();
            }
            List<PermissionRule> rules = new ArrayList<>();
            for (JsonNode node : rulesNode) {
                if (!node.isObject()) {
                    continue;
                }
                JsonNode tool = node.get("toolName");
                JsonNode pattern = node.get("pattern");
                if (tool != null && tool.isString() && pattern != null && pattern.isString()) {
                    rules.add(new PermissionRule(tool.stringValue(), pattern.stringValue()));
                }
            }
            return List.copyOf(rules);
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    public void save(List<PermissionRule> rules) throws IOException {
        Path file = filePath();
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        List<Map<String, Object>> serialized = new ArrayList<>();
        for (PermissionRule rule : rules) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("toolName", rule.toolName());
            entry.put("pattern", rule.pattern());
            serialized.add(entry);
        }
        String json = MAPPER.writeValueAsString(Map.of("rules", serialized));
        Path temp = Files.createTempFile(parent, ".tenon-perm-", ".tmp");
        try {
            Files.writeString(temp, json, StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
