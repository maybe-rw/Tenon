package io.github.tenon.core.skill;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;
import io.github.tenon.core.tools.SkillTool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillRegistryTest {

    @TempDir
    Path tempDir;

    private static Path writeSkill(Path root, String folder, String content) throws Exception {
        Path dir = root.resolve(folder);
        Files.createDirectories(dir);
        Path file = dir.resolve("SKILL.md");
        Files.writeString(file, content);
        return file;
    }

    @Test
    void discoversUserAndProjectSkillsWithProjectOverride() throws Exception {
        Path home = tempDir.resolve("home");
        Path cwd = tempDir.resolve("repo");
        Files.createDirectories(cwd);
        writeSkill(home.resolve("skills"), "alpha", "---\nname: alpha\ndescription: user alpha\n---\nuser body");
        writeSkill(home.resolve("skills"), "shared", "---\nname: shared\ndescription: user shared\n---\nuser shared body");
        writeSkill(
                cwd.resolve(".tenon/skills"),
                "shared",
                "---\nname: shared\ndescription: project shared\nwhen-to-use: now\n---\nproject body");
        writeSkill(cwd.resolve(".tenon/skills"), "beta", "no frontmatter beta body");

        SkillRegistry registry = new SkillRegistry(cwd, home);
        List<SkillRegistry.Skill> skills = registry.all();

        assertEquals(List.of("alpha", "beta", "shared"), skills.stream().map(SkillRegistry.Skill::name).toList());
        SkillRegistry.Skill shared = registry.find("shared").orElseThrow();
        assertEquals("project shared", shared.description());
        assertEquals("project body", shared.body());
        assertEquals("now", shared.whenToUse());
        assertEquals(SkillRegistry.Origin.PROJECT, shared.origin());
        SkillRegistry.Skill beta = registry.find("beta").orElseThrow();
        assertEquals("beta", beta.name());
        assertFalse(beta.description().contains("frontmatter"));
        assertEquals("no frontmatter beta body", beta.body());
        assertTrue(registry.find("alpha").orElseThrow().body().contains("user body"));
    }

    @Test
    void toleratesMissingAndInvalidSkillFiles() throws Exception {
        Path home = tempDir.resolve("home");
        Path cwd = tempDir.resolve("repo");
        Files.createDirectories(cwd.resolve(".tenon/skills/no-skill-file"));
        Files.createDirectories(cwd.resolve(".tenon/skills/empty"));
        Files.writeString(cwd.resolve(".tenon/skills/empty/SKILL.md"), "");
        Files.createDirectories(cwd.resolve(".tenon/skills/directory/SKILL.md"));
        Files.createDirectories(cwd.resolve(".tenon/skills/no-frontmatter"));
        Files.writeString(cwd.resolve(".tenon/skills/no-frontmatter/SKILL.md"), "plain instructions");

        SkillRegistry registry = new SkillRegistry(cwd, home);

        assertEquals(List.of("no-frontmatter"), registry.all().stream().map(SkillRegistry.Skill::name).toList());
    }

    @Test
    void promptSectionListsNamesAndDescriptionsSortedWithoutBodies() throws Exception {
        Path cwd = tempDir.resolve("repo");
        Files.createDirectories(cwd);
        writeSkill(cwd.resolve(".tenon/skills"), "zeta", "---\nname: zeta\ndescription: last\n---\nsecret body zeta");
        writeSkill(cwd.resolve(".tenon/skills"), "alpha", "---\nname: alpha\ndescription: first\n---\nsecret body alpha");

        SkillRegistry registry = new SkillRegistry(cwd, tempDir.resolve("home"));
        String section = registry.promptSection();

        assertTrue(section.startsWith("## Skills"), section);
        assertTrue(section.indexOf("- alpha: first") < section.indexOf("- zeta: last"), section);
        assertFalse(section.contains("secret body"), section);
        assertEquals("", new SkillRegistry(tempDir.resolve("empty-repo"), tempDir.resolve("home")).promptSection());
    }

    @Test
    void reloadPicksUpNewSkills() throws Exception {
        Path cwd = tempDir.resolve("repo");
        Files.createDirectories(cwd);
        SkillRegistry registry = new SkillRegistry(cwd, tempDir.resolve("home"));
        assertTrue(registry.all().isEmpty());

        writeSkill(cwd.resolve(".tenon/skills"), "new-skill", "---\ndescription: added\n---\nbody");
        registry.reload();

        assertEquals("new-skill", registry.find("new-skill").orElseThrow().name());
    }

    @Test
    void skillToolLoadsBodyAndReportsUnknown() throws Exception {
        Path cwd = tempDir.resolve("repo");
        Files.createDirectories(cwd);
        writeSkill(cwd.resolve(".tenon/skills"), "reviewer", "---\nname: reviewer\ndescription: Reviews\n---\nFollow these steps.");
        SkillRegistry registry = new SkillRegistry(cwd, tempDir.resolve("home"));
        SkillTool tool = new SkillTool(registry);

        ToolResult ok = tool.execute(
                new ToolCall("c1", "skill", "{\"name\":\"reviewer\"}"), ToolContext.none());
        assertFalse(ok.isError());
        assertTrue(ok.text().contains("Follow these steps."), ok.text());
        assertTrue(ok.text().contains("Reviews"), ok.text());

        ToolResult missing = tool.execute(
                new ToolCall("c2", "skill", "{\"name\":\"nope\"}"), ToolContext.none());
        assertTrue(missing.isError());
        assertTrue(missing.text().contains("Unknown skill: nope"), missing.text());
    }
}
