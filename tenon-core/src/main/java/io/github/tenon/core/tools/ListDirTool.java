package io.github.tenon.core.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;

public final class ListDirTool implements Tool {

    private static final int MAX_ENTRIES = 500;

    @Override
    public String name() {
        return "listDir";
    }

    @Override
    public String description() {
        return "List entries in a directory. Directories are marked with a trailing slash.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "dirPath", Map.of("type", "string", "description", "Absolute or project-relative path to the directory")),
                "required", List.of("dirPath"));
    }

    @Override
    public ToolResult execute(ToolCall call, ToolContext context) {
        try {
            ToolArgs args = ToolArgs.of(call);
            Path dir = ToolFiles.resolve(context.workingDirectory(), args.requireString("dirPath"));
            if (!Files.exists(dir)) {
                return ToolResult.error("Directory not found: " + dir);
            }
            if (!Files.isDirectory(dir)) {
                return ToolResult.error("Not a directory: " + dir);
            }
            if (context.abortSignal().isAborted()) {
                return ToolResult.error("Aborted");
            }
            List<String> entries = new ArrayList<>();
            try (Stream<Path> stream = Files.list(dir)) {
                stream.sorted(Comparator.comparing(path -> path.getFileName().toString()))
                        .forEach(path -> {
                            String name = path.getFileName().toString();
                            String label = Files.isDirectory(path) ? name + "/" : name;
                            entries.add(label);
                        });
            }
            if (entries.isEmpty()) {
                return ToolResult.ofText("(empty directory)");
            }
            boolean truncated = entries.size() > MAX_ENTRIES;
            List<String> output = truncated ? entries.subList(0, MAX_ENTRIES) : entries;
            StringBuilder text = new StringBuilder(String.join("\n", output));
            if (truncated) {
                text.append("\n... [directory listing capped at ").append(MAX_ENTRIES).append(" entries]");
            }
            return ToolResult.ofText(text.toString());
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        } catch (IOException e) {
            return ToolResult.error("Failed to list directory: " + e.getMessage());
        }
    }
}
