package io.github.tenon.core.tools;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.skill.SkillRegistry;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;

public final class SkillTool implements Tool {

    private final SkillRegistry skills;

    public SkillTool(SkillRegistry skills) {
        this.skills = Objects.requireNonNull(skills, "skills");
    }

    @Override
    public String name() {
        return "skill";
    }

    @Override
    public String description() {
        return "Load the full instructions of an available skill by name.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of("name", Map.of("type", "string", "description", "Skill name")),
                "required", List.of("name"));
    }

    @Override
    public ToolResult execute(ToolCall call, ToolContext context) {
        try {
            ToolArgs args = ToolArgs.of(call);
            String name = args.requireString("name").trim();
            SkillRegistry.Skill skill = skills.find(name).orElse(null);
            if (skill == null) {
                String available = skills.all().stream()
                        .map(SkillRegistry.Skill::name)
                        .collect(Collectors.joining(", "));
                return ToolResult.error("Unknown skill: " + name
                        + (available.isEmpty() ? " (no skills available)" : " (available: " + available + ")"));
            }
            String header = "# Skill: " + skill.name();
            if (!skill.description().isBlank()) {
                header += "\n\n" + skill.description();
            }
            return ToolResult.ofText(skill.body().isBlank() ? header : header + "\n\n" + skill.body());
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        } catch (RuntimeException e) {
            return ToolResult.error("skill failed: " + e.getMessage());
        }
    }
}
