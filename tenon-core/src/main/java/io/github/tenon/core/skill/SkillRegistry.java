package io.github.tenon.core.skill;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import io.github.tenon.core.frontmatter.Frontmatter;

public final class SkillRegistry {

    public enum Origin {
        USER,
        PROJECT
    }

    public record Skill(
            String name, String description, String whenToUse, String body, Path source, Origin origin) {}

    private final Path workingDirectory;
    private final Path userHome;
    private final Map<String, Skill> skills = new TreeMap<>();

    public SkillRegistry(Path workingDirectory, Path userHome) {
        this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
        this.userHome = userHome == null ? null : userHome.toAbsolutePath().normalize();
        reload();
    }

    public synchronized void reload() {
        Map<String, Skill> loaded = new TreeMap<>();
        if (userHome != null) {
            scan(userHome.resolve("skills"), Origin.USER, loaded);
        }
        scan(workingDirectory.resolve(".tenon").resolve("skills"), Origin.PROJECT, loaded);
        skills.clear();
        skills.putAll(loaded);
    }

    public synchronized List<Skill> all() {
        return List.copyOf(skills.values());
    }

    public synchronized Optional<Skill> find(String name) {
        return Optional.ofNullable(skills.get(name));
    }

    public synchronized String promptSection() {
        if (skills.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        builder.append("## Skills\n\n");
        builder.append("Available skills (use the `skill` tool with the skill name to load its full instructions):\n");
        for (Skill skill : skills.values()) {
            builder.append("\n- ").append(skill.name());
            if (!skill.description().isBlank()) {
                builder.append(": ").append(singleLine(skill.description()));
            }
        }
        return builder.toString();
    }

    private static String singleLine(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    private static void scan(Path root, Origin origin, Map<String, Skill> target) {
        if (!Files.isDirectory(root)) {
            return;
        }
        List<Path> entries = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(root)) {
            for (Path entry : stream) {
                if (Files.isDirectory(entry)) {
                    entries.add(entry);
                }
            }
        } catch (IOException | RuntimeException e) {
            return;
        }
        Collections.sort(entries);
        for (Path dir : entries) {
            Path file = dir.resolve("SKILL.md");
            if (!Files.isRegularFile(file)) {
                continue;
            }
            String folderName = dir.getFileName().toString();
            Skill skill = readSkill(file, folderName, origin);
            if (skill != null && !skill.name().isBlank()) {
                target.put(skill.name(), skill);
            }
        }
    }

    private static Skill readSkill(Path file, String folderName, Origin origin) {
        String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            return null;
        }
        if (content.isBlank()) {
            return null;
        }
        Frontmatter.Document document = Frontmatter.parse(content);
        String declaredName = document.field("name");
        String name = declaredName == null ? folderName : declaredName.trim();
        String description = document.field("description");
        String whenToUse = document.field("when-to-use", "whentouse", "when_to_use");
        return new Skill(
                name,
                description == null ? "" : description,
                whenToUse == null ? "" : whenToUse,
                document.body(),
                file.toAbsolutePath().normalize(),
                origin);
    }
}
