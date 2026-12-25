package io.github.tenon.cli;

import java.util.List;

import io.github.tenon.core.command.CommandRegistry;
import io.github.tenon.core.skill.SkillRegistry;

public final class ContextFormat {

    private ContextFormat() {}

    public static String skills(List<SkillRegistry.Skill> skills) {
        if (skills.isEmpty()) {
            return "No skills available.";
        }
        StringBuilder builder = new StringBuilder("Skills:\n");
        for (SkillRegistry.Skill skill : skills) {
            builder.append("  ")
                    .append(skill.name())
                    .append(skill.description().isBlank() ? "" : " - " + skill.description())
                    .append(" [")
                    .append(skill.origin() == SkillRegistry.Origin.PROJECT ? "project" : "user")
                    .append("]\n");
        }
        return builder.toString().stripTrailing();
    }

    public static String commands(List<CommandRegistry.CustomCommand> commands) {
        if (commands.isEmpty()) {
            return "No custom commands.";
        }
        StringBuilder builder = new StringBuilder("Custom commands:\n");
        for (CommandRegistry.CustomCommand command : commands) {
            builder.append("  /").append(command.name());
            if (!command.argumentHint().isBlank()) {
                builder.append(' ').append(command.argumentHint());
            }
            if (!command.description().isBlank()) {
                builder.append(" - ").append(command.description());
            }
            builder.append(" [")
                    .append(command.origin() == CommandRegistry.Origin.PROJECT ? "project" : "user")
                    .append("]\n");
        }
        return builder.toString().stripTrailing();
    }

    public static String skillPrompt(SkillRegistry.Skill skill) {
        StringBuilder builder = new StringBuilder();
        builder.append("Use the skill \"").append(skill.name()).append("\" to complete the task");
        if (!skill.description().isBlank()) {
            builder.append(" (").append(skill.description()).append(")");
        }
        builder.append(".");
        if (!skill.body().isBlank()) {
            builder.append("\n\n").append(skill.body());
        }
        return builder.toString();
    }
}
