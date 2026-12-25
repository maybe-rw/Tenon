package io.github.tenon.core.command;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;

import io.github.tenon.core.frontmatter.Frontmatter;

public final class CommandRegistry {

    public enum Origin {
        USER,
        PROJECT
    }

    public record CustomCommand(
            String name, String description, String argumentHint, String template, Path source, Origin origin) {

        public String expand(String args) {
            String value = args == null ? "" : args.trim();
            String body = template.strip();
            if (body.contains("$ARGUMENTS")) {
                return body.replace("$ARGUMENTS", value).strip();
            }
            return value.isEmpty() ? body : body + "\n\n" + value;
        }
    }

    private final Path workingDirectory;
    private final Path userHome;
    private final Map<String, CustomCommand> commands = new TreeMap<>();

    public CommandRegistry(Path workingDirectory, Path userHome) {
        this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
        this.userHome = userHome == null ? null : userHome.toAbsolutePath().normalize();
        reload();
    }

    public synchronized void reload() {
        Map<String, CustomCommand> loaded = new TreeMap<>();
        if (userHome != null) {
            scan(userHome.resolve("commands"), Origin.USER, loaded);
        }
        scan(workingDirectory.resolve(".tenon").resolve("commands"), Origin.PROJECT, loaded);
        commands.clear();
        commands.putAll(loaded);
    }

    public synchronized List<CustomCommand> all() {
        return List.copyOf(commands.values());
    }

    public synchronized Optional<CustomCommand> find(String name) {
        return Optional.ofNullable(commands.get(name));
    }

    public synchronized Optional<String> expand(String name, String args) {
        return find(name).map(command -> command.expand(args));
    }

    public static boolean isBuiltin(String name) {
        return switch (name) {
            case "help", "clear", "compact", "usage", "sessions", "model", "exit", "quit", "skills", "skill",
                    "commands", "refresh", "hooks" -> true;
            default -> false;
        };
    }

    private static void scan(Path root, Origin origin, Map<String, CustomCommand> target) {
        if (!Files.isDirectory(root)) {
            return;
        }
        List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(root)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase().endsWith(".md"))
                    .forEach(files::add);
        } catch (IOException | RuntimeException e) {
            return;
        }
        Collections.sort(files);
        for (Path file : files) {
            String relative = root.relativize(file).toString().replace('\\', '/');
            String name = relative.substring(0, relative.length() - 3).trim();
            if (name.isEmpty() || name.contains("..")) {
                continue;
            }
            String content;
            try {
                content = Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException e) {
                continue;
            }
            if (content.isBlank()) {
                continue;
            }
            Frontmatter.Document document = Frontmatter.parse(content);
            String description = document.field("description");
            String argumentHint = document.field("argument-hint", "argumenthint", "argument_hint");
            target.put(
                    name,
                    new CustomCommand(
                            name,
                            description == null ? "" : description,
                            argumentHint == null ? "" : argumentHint,
                            document.body(),
                            file.toAbsolutePath().normalize(),
                            origin));
        }
    }
}
