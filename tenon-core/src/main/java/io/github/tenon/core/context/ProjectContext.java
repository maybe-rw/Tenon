package io.github.tenon.core.context;

import java.nio.file.Path;
import java.util.Objects;

import io.github.tenon.core.agent.BaseSystemPrompt;
import io.github.tenon.core.command.CommandRegistry;
import io.github.tenon.core.config.TenonPaths;
import io.github.tenon.core.hook.HookEngine;
import io.github.tenon.core.knowledge.KnowledgeLoader;
import io.github.tenon.core.skill.SkillRegistry;
import io.github.tenon.core.tool.ToolRegistry;
import io.github.tenon.core.tools.BuiltinTools;
import io.github.tenon.core.tools.SkillTool;

public final class ProjectContext {

    private final Path workingDirectory;
    private final Path userHome;
    private final KnowledgeLoader knowledge;
    private final SkillRegistry skills;
    private final CommandRegistry commands;
    private final HookEngine hooks;
    private final ToolRegistry tools;

    public ProjectContext(Path workingDirectory, Path userHome) {
        Objects.requireNonNull(workingDirectory, "workingDirectory");
        this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
        this.userHome = (userHome == null ? TenonPaths.userHome() : userHome).toAbsolutePath().normalize();
        this.knowledge = new KnowledgeLoader(this.workingDirectory, this.userHome);
        this.skills = new SkillRegistry(this.workingDirectory, this.userHome);
        this.commands = new CommandRegistry(this.workingDirectory, this.userHome);
        this.hooks = new HookEngine(this.workingDirectory, this.userHome);
        ToolRegistry registry = BuiltinTools.registry();
        registry.register(new SkillTool(this.skills));
        this.tools = registry;
    }

    public static ProjectContext load(Path workingDirectory) {
        return new ProjectContext(workingDirectory, TenonPaths.userHome());
    }

    public Path workingDirectory() {
        return workingDirectory;
    }

    public Path userHome() {
        return userHome;
    }

    public KnowledgeLoader knowledge() {
        return knowledge;
    }

    public SkillRegistry skills() {
        return skills;
    }

    public CommandRegistry commands() {
        return commands;
    }

    public HookEngine hooks() {
        return hooks;
    }

    public ToolRegistry toolRegistry() {
        return tools;
    }

    public void setSessionId(String sessionId) {
        hooks.setSessionId(sessionId);
    }

    public void reload() {
        skills.reload();
        commands.reload();
        hooks.reload();
    }

    public String systemPrompt() {
        StringBuilder prompt = new StringBuilder(BaseSystemPrompt.render(workingDirectory));
        String knowledgeText = knowledge.load();
        if (!knowledgeText.isBlank()) {
            prompt.append("\n\n# Project Knowledge\n\n").append(knowledgeText);
        }
        String skillSection = skills.promptSection();
        if (!skillSection.isBlank()) {
            prompt.append("\n\n").append(skillSection);
        }
        return prompt.toString();
    }
}
