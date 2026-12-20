package io.github.tenon.core.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;

public final class GrepTool implements Tool {

    private static final int DEFAULT_HEAD_LIMIT = 200;
    private static final int MAX_HEAD_LIMIT = 1000;
    private static final long MAX_FILE_BYTES = 10_000_000L;
    private static final Set<String> OUTPUT_MODES = Set.of("content", "files_with_matches", "count");

    @Override
    public String name() {
        return "grep";
    }

    @Override
    public String description() {
        return "Search file contents with a regular expression. Supports glob filtering and content/files_with_matches/count output modes.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "pattern", Map.of("type", "string", "description", "Regular expression to search for"),
                        "path", Map.of("type", "string", "description", "File or directory to search in (defaults to working directory)"),
                        "glob", Map.of("type", "string", "description", "Glob pattern to filter files, e.g. '*.java' or 'src/**/*.ts'"),
                        "outputMode", Map.of(
                                "type", "string",
                                "enum", List.of("content", "files_with_matches", "count"),
                                "description", "Output format (default: content)"),
                        "caseInsensitive", Map.of("type", "boolean", "description", "Case-insensitive search"),
                        "headLimit", Map.of(
                                "type", "integer",
                                "minimum", 1,
                                "maximum", MAX_HEAD_LIMIT,
                                "description", "Max output lines (default: " + DEFAULT_HEAD_LIMIT + ")")),
                "required", List.of("pattern"));
    }

    @Override
    public ToolResult execute(ToolCall call, ToolContext context) {
        try {
            ToolArgs args = ToolArgs.of(call);
            String patternText = args.requireString("pattern");
            String pathArg = args.optionalString("path");
            String glob = args.optionalString("glob");
            String outputMode = args.optionalString("outputMode");
            if (outputMode == null) {
                outputMode = "content";
            }
            if (!OUTPUT_MODES.contains(outputMode)) {
                return ToolResult.error("outputMode must be one of content, files_with_matches, count");
            }
            boolean caseInsensitive = Boolean.TRUE.equals(args.optionalBoolean("caseInsensitive"));
            Integer headArg = args.optionalInt("headLimit");
            int headLimit = headArg == null ? DEFAULT_HEAD_LIMIT : headArg;
            if (headLimit < 1 || headLimit > MAX_HEAD_LIMIT) {
                return ToolResult.error("headLimit must be between 1 and " + MAX_HEAD_LIMIT);
            }

            Pattern pattern;
            try {
                int flags = caseInsensitive ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
                pattern = Pattern.compile(patternText, flags);
            } catch (PatternSyntaxException e) {
                return ToolResult.error("Invalid regex: " + e.getDescription());
            }
            GlobMatcher globMatcher = glob == null || glob.isBlank() ? null : new GlobMatcher(glob);

            Path target = pathArg == null
                    ? context.workingDirectory()
                    : ToolFiles.resolve(context.workingDirectory(), pathArg);
            if (!Files.exists(target)) {
                return ToolResult.error("Path not found: " + target);
            }
            List<Path> files = new ArrayList<>();
            if (Files.isRegularFile(target)) {
                files.add(target);
            } else if (Files.isDirectory(target)) {
                collectFiles(target, context, files);
            } else {
                return ToolResult.error("Unsupported path: " + target);
            }
            if (context.abortSignal().isAborted()) {
                return ToolResult.error("Aborted");
            }

            List<String> output = new ArrayList<>();
            boolean truncated = false;
            outer:
            for (Path file : files) {
                if (context.abortSignal().isAborted()) {
                    return ToolResult.error("Aborted");
                }
                if (globMatcher != null) {
                    Path relative = file.startsWith(target) ? target.relativize(file) : file.getFileName();
                    if (relative.toString().isEmpty() || !globMatcher.matches(relative)) {
                        continue;
                    }
                }
                List<String> lines = readTextLines(file);
                if (lines == null) {
                    continue;
                }
                int matches = 0;
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    if (!pattern.matcher(line).find()) {
                        continue;
                    }
                    matches++;
                    if ("content".equals(outputMode)) {
                        if (output.size() >= headLimit) {
                            truncated = true;
                            break outer;
                        }
                        output.add(file + ":" + (i + 1) + ":" + line);
                    }
                }
                if (matches > 0 && !"content".equals(outputMode)) {
                    if (output.size() >= headLimit) {
                        truncated = true;
                        break;
                    }
                    if ("count".equals(outputMode)) {
                        output.add(file + ":" + matches);
                    } else {
                        output.add(file.toString());
                    }
                }
            }

            if (output.isEmpty()) {
                return ToolResult.ofText("(no matches)");
            }
            StringBuilder text = new StringBuilder(String.join("\n", output));
            if (truncated) {
                text.append("\n... [truncated at ").append(headLimit).append(" output lines]");
            }
            return ToolResult.ofText(text.toString());
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        } catch (IOException e) {
            return ToolResult.error("Search failed: " + e.getMessage());
        }
    }

    private static void collectFiles(Path root, ToolContext context, List<Path> files) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (context.abortSignal().isAborted()) {
                    return FileVisitResult.TERMINATE;
                }
                if (!dir.equals(root)) {
                    Path name = dir.getFileName();
                    if (name != null && name.toString().startsWith(".")) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                Path name = file.getFileName();
                if (attrs.isRegularFile() && name != null && !name.toString().startsWith(".")) {
                    files.add(file.toAbsolutePath().normalize());
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                return FileVisitResult.CONTINUE;
            }
        });
        files.sort(Comparator.comparing(Path::toString));
    }

    private static List<String> readTextLines(Path file) {
        try {
            if (Files.size(file) > MAX_FILE_BYTES) {
                return null;
            }
            byte[] bytes = Files.readAllBytes(file);
            int inspect = Math.min(bytes.length, 8000);
            for (int i = 0; i < inspect; i++) {
                if (bytes[i] == 0) {
                    return null;
                }
            }
            String content = new String(bytes, StandardCharsets.UTF_8);
            return content.lines().toList();
        } catch (IOException e) {
            return null;
        }
    }
}
