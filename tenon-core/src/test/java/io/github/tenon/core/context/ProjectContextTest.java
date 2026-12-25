package io.github.tenon.core.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import io.github.tenon.core.agent.SystemPromptBuilder;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.ToolResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectContextTest {

    @TempDir
    Path tempDir;

    @Test
    void assemblesKnowledgeAndSkillsAndStaysStableUntilReload() throws Exception {
        Path cwd = tempDir.resolve("repo");
        Path home = tempDir.resolve("home");
        Files.createDirectories(cwd.resolve(".tenon/skills/reviewer"));
        Files.createDirectories(home);
        Files.writeString(cwd.resolve("AGENTS.md"), "Project rule one.");
        Files.writeString(home.resolve("AGENTS.md"), "User rule one.");
        Files.writeString(
                cwd.resolve(".tenon/skills/reviewer/SKILL.md"),
                "---\nname: reviewer\ndescription: Reviews changes\n---\nCheck diffs carefully.");

        ProjectContext context = new ProjectContext(cwd, home);
        SystemPromptBuilder builder = new SystemPromptBuilder(context::systemPrompt);

        String first = builder.render();
        assertEquals(first, builder.render());
        assertTrue(first.contains("Working directory: " + cwd.toAbsolutePath().normalize()), first);
        assertTrue(first.contains("User rule one."), first);
        assertTrue(first.contains("Project rule one."), first);
        assertTrue(first.contains("- reviewer: Reviews changes"), first);
        assertTrue(first.indexOf("User rule one.") < first.indexOf("Project rule one."), first);
        assertFalse(first.contains("Check diffs carefully."), first);

        Files.createDirectories(cwd.resolve(".tenon/skills/planner"));
        Files.writeString(
                cwd.resolve(".tenon/skills/planner/SKILL.md"),
                "---\nname: planner\ndescription: Plans work\n---\nPlan first.");
        context.reload();
        assertEquals(first, builder.render());
        builder.invalidate();
        String second = builder.render();
        assertNotEquals(first, second);
        assertTrue(second.contains("- planner: Plans work"), second);
        assertTrue(second.contains("- reviewer: Reviews changes"), second);
    }

    @Test
    void includesSkillToolInRegistry() throws Exception {
        Path cwd = tempDir.resolve("repo");
        Path home = tempDir.resolve("home");
        Files.createDirectories(cwd.resolve(".tenon/skills/demo"));
        Files.writeString(
                cwd.resolve(".tenon/skills/demo/SKILL.md"),
                "---\nname: demo\ndescription: Demo skill\n---\nDemo body.");

        ProjectContext context = new ProjectContext(cwd, home);
        assertTrue(context.toolRegistry().find("skill").isPresent());
        assertTrue(context.toolRegistry().find("readFile").isPresent());

        ToolResult result = context.toolRegistry()
                .find("skill")
                .orElseThrow()
                .execute(new ToolCall("c1", "skill", "{\"name\":\"demo\"}"), io.github.tenon.core.tool.ToolContext.none());
        assertFalse(result.isError());
        assertTrue(result.text().contains("Demo body."), result.text());
    }
}
