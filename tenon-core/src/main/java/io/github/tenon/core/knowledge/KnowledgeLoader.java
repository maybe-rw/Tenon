package io.github.tenon.core.knowledge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class KnowledgeLoader {

    public static final int DEFAULT_MAX_CHARS = 20_000;

    private final Path workingDirectory;
    private final Path userHome;
    private final int maxChars;

    public KnowledgeLoader(Path workingDirectory, Path userHome) {
        this(workingDirectory, userHome, DEFAULT_MAX_CHARS);
    }

    public KnowledgeLoader(Path workingDirectory, Path userHome, int maxChars) {
        this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
        this.userHome = userHome == null ? null : userHome.toAbsolutePath().normalize();
        this.maxChars = Math.max(1, maxChars);
    }

    public String load() {
        List<Path> files = new ArrayList<>();
        if (userHome != null) {
            addIfRegular(files, userHome.resolve("AGENTS.md"));
        }
        for (Path dir : projectDirectories()) {
            addIfRegular(files, dir.resolve("AGENTS.md"));
        }
        addIfRegular(files, workingDirectory.resolve("AGENTS.local.md"));

        StringBuilder result = new StringBuilder();
        for (Path file : files) {
            if (result.length() >= maxChars) {
                break;
            }
            String content = read(file);
            if (content == null || content.isBlank()) {
                continue;
            }
            String block = "## " + file + "\n\n" + content.strip();
            if (result.length() > 0) {
                block = "\n\n" + block;
            }
            int remaining = maxChars - result.length();
            if (block.length() > remaining) {
                result.append(block, 0, Math.max(0, remaining));
                result.append("\n... [project knowledge truncated]");
                break;
            }
            result.append(block);
        }
        return result.toString();
    }

    private List<Path> projectDirectories() {
        List<Path> dirs = new ArrayList<>();
        Path current = workingDirectory;
        while (current != null) {
            dirs.add(current);
            if (Files.isDirectory(current.resolve(".git"))) {
                break;
            }
            current = current.getParent();
        }
        Collections.reverse(dirs);
        return dirs;
    }

    private static void addIfRegular(List<Path> files, Path candidate) {
        if (Files.isRegularFile(candidate)) {
            files.add(candidate.toAbsolutePath().normalize());
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
