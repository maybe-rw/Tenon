package io.github.tenon.core.tools;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;

public final class GlobTool implements Tool {

    private static final int MAX_RESULTS = 200;
    private static final int MAX_SCANNED = 20_000;

    private record Match(Path path, long lastModified) {}

    @Override
    public String name() {
        return "glob";
    }

    @Override
    public String description() {
        return "Find files matching a glob pattern such as '**/*.java' or 'src/**/*.tsx'. Results are sorted by modification time.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "pattern", Map.of("type", "string", "description", "Glob pattern, e.g. '**/*.ts' or 'src/**/*.tsx'"),
                        "cwd", Map.of("type", "string", "description", "Directory to search in (defaults to working directory)")),
                "required", List.of("pattern"));
    }

    @Override
    public ToolResult execute(ToolCall call, ToolContext context) {
        try {
            ToolArgs args = ToolArgs.of(call);
            String pattern = args.requireString("pattern");
            String cwdArg = args.optionalString("cwd");
            Path searchDir = cwdArg == null
                    ? context.workingDirectory()
                    : ToolFiles.resolve(context.workingDirectory(), cwdArg);
            if (!Files.exists(searchDir)) {
                return ToolResult.error("Directory not found: " + searchDir);
            }
            if (!Files.isDirectory(searchDir)) {
                return ToolResult.error("Not a directory: " + searchDir);
            }
            GlobMatcher matcher = new GlobMatcher(pattern);
            List<Match> matches = new ArrayList<>();
            boolean[] capped = {false};
            Files.walkFileTree(searchDir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (context.abortSignal().isAborted()) {
                        return FileVisitResult.TERMINATE;
                    }
                    Path name = dir.getFileName();
                    if (!dir.equals(searchDir) && name != null && name.toString().equals(".git")) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (context.abortSignal().isAborted()) {
                        return FileVisitResult.TERMINATE;
                    }
                    if (attrs.isRegularFile() && matcher.matches(searchDir.relativize(file))) {
                        matches.add(new Match(file.toAbsolutePath().normalize(), attrs.lastModifiedTime().toMillis()));
                        if (matches.size() >= MAX_SCANNED) {
                            capped[0] = true;
                            return FileVisitResult.TERMINATE;
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
            if (context.abortSignal().isAborted()) {
                return ToolResult.error("Aborted");
            }
            if (matches.isEmpty()) {
                return ToolResult.ofText("(no matches)");
            }
            matches.sort(Comparator.comparingLong(Match::lastModified).reversed());
            List<String> lines = new ArrayList<>();
            int limit = Math.min(matches.size(), MAX_RESULTS);
            for (int i = 0; i < limit; i++) {
                lines.add(matches.get(i).path().toString());
            }
            StringBuilder output = new StringBuilder(String.join("\n", lines));
            if (matches.size() > MAX_RESULTS || capped[0]) {
                output.append("\n... [results capped at ").append(MAX_RESULTS).append(" files]");
            }
            return ToolResult.ofText(output.toString());
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        } catch (IOException e) {
            return ToolResult.error("Failed to search files: " + e.getMessage());
        }
    }
}
