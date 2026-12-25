package io.github.tenon.core.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommandRegistryTest {

    @TempDir
    Path tempDir;

    private static void writeCommand(Path root, String relative, String content) throws Exception {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    @Test
    void loadsCommandsWithFrontmatterAndNamespaces() throws Exception {
        Path home = tempDir.resolve("home");
        Path cwd = tempDir.resolve("repo");
        Files.createDirectories(cwd);
        writeCommand(
                home.resolve("commands"),
                "review.md",
                "---\ndescription: user review\n---\nUser review $ARGUMENTS");
        writeCommand(
                cwd.resolve(".tenon/commands"),
                "review.md",
                "---\ndescription: project review\nargument-hint: <path>\n---\nReview $ARGUMENTS carefully.");
        writeCommand(
                cwd.resolve(".tenon/commands"),
                "release/publish.md",
                "---\ndescription: publish\n---\nPublish the project");

        CommandRegistry registry = new CommandRegistry(cwd, home);

        assertEquals(List.of("release/publish", "review"), registry.all().stream().map(CommandRegistry.CustomCommand::name).toList());
        CommandRegistry.CustomCommand review = registry.find("review").orElseThrow();
        assertEquals("project review", review.description());
        assertEquals("<path>", review.argumentHint());
        assertEquals(CommandRegistry.Origin.PROJECT, review.origin());
        assertEquals("Review src/main carefully.", review.expand("src/main"));
        assertEquals("Review  carefully.", review.expand(""));

        CommandRegistry.CustomCommand publish = registry.find("release/publish").orElseThrow();
        assertEquals("Publish the project", publish.expand(""));
        assertEquals("Publish the project\n\nextra", publish.expand("extra"));
        assertEquals("src/main", registry.expand("review", "src/main").orElseThrow().replace("Review ", "").replace(" carefully.", ""));
        assertTrue(registry.expand("missing", "x").isEmpty());
    }

    @Test
    void toleratesBlankAndInvalidCommandFiles() throws Exception {
        Path cwd = tempDir.resolve("repo");
        Files.createDirectories(cwd.resolve(".tenon/commands/subdir"));
        Files.writeString(cwd.resolve(".tenon/commands/empty.md"), "   ");
        Files.writeString(cwd.resolve(".tenon/commands/plain.md"), "Plain prompt");
        Files.writeString(cwd.resolve(".tenon/commands/notes.txt"), "not a command");

        CommandRegistry registry = new CommandRegistry(cwd, tempDir.resolve("home"));

        assertEquals(List.of("plain"), registry.all().stream().map(CommandRegistry.CustomCommand::name).toList());
    }

    @Test
    void reloadPicksUpChangesAndBuiltinsAreDetected() throws Exception {
        Path cwd = tempDir.resolve("repo");
        Files.createDirectories(cwd);
        CommandRegistry registry = new CommandRegistry(cwd, tempDir.resolve("home"));
        assertTrue(registry.all().isEmpty());

        writeCommand(cwd.resolve(".tenon/commands"), "deploy.md", "Deploy it");
        registry.reload();

        assertTrue(registry.find("deploy").isPresent());
        assertTrue(CommandRegistry.isBuiltin("help"));
        assertTrue(CommandRegistry.isBuiltin("skill"));
        assertFalse(CommandRegistry.isBuiltin("deploy"));
    }
}
