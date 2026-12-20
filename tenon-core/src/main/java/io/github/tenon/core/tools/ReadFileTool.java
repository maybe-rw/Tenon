package io.github.tenon.core.tools;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;

public final class ReadFileTool implements Tool {

    private static final int DEFAULT_LIMIT = 2000;

    @Override
    public String name() {
        return "readFile";
    }

    @Override
    public String description() {
        return "Read a text file with line numbers. Supports offset (1-based start line) and limit (max lines).";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "filePath", Map.of("type", "string", "description", "Absolute or project-relative path to the file"),
                        "offset", Map.of("type", "integer", "minimum", 1, "description", "Start line (1-based)"),
                        "limit", Map.of("type", "integer", "minimum", 1, "description", "Max lines to read")),
                "required", List.of("filePath"));
    }

    @Override
    public ToolResult execute(ToolCall call, ToolContext context) {
        try {
            ToolArgs args = ToolArgs.of(call);
            Path path = ToolFiles.resolve(context.workingDirectory(), args.requireString("filePath"));
            Integer offsetArg = args.optionalInt("offset");
            Integer limitArg = args.optionalInt("limit");
            int offset = offsetArg == null ? 1 : offsetArg;
            int limit = limitArg == null ? DEFAULT_LIMIT : limitArg;
            if (offset < 1) {
                throw new IllegalArgumentException("offset must be >= 1");
            }
            if (limit < 1) {
                throw new IllegalArgumentException("limit must be >= 1");
            }
            if (!Files.exists(path)) {
                return ToolResult.error("File not found: " + path);
            }
            if (!Files.isRegularFile(path)) {
                return ToolResult.error("Not a regular file: " + path);
            }
            if (context.abortSignal().isAborted()) {
                return ToolResult.error("Aborted");
            }

            List<String> lines = new ArrayList<>();
            boolean hasMore = false;
            int lineNumber = 0;
            try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (context.abortSignal().isAborted()) {
                        return ToolResult.error("Aborted");
                    }
                    if (line.indexOf('\0') >= 0) {
                        return ToolResult.error("File appears to be binary: " + path);
                    }
                    lineNumber++;
                    if (lineNumber < offset) {
                        continue;
                    }
                    if (lines.size() >= limit) {
                        hasMore = true;
                        break;
                    }
                    lines.add(String.format("%6d\t%s", lineNumber, line));
                }
            } catch (CharacterCodingException e) {
                return ToolResult.error("File is not valid UTF-8 text: " + path);
            }

            if (lines.isEmpty()) {
                return ToolResult.ofText("(no content in range)");
            }
            StringBuilder output = new StringBuilder(String.join("\n", lines));
            if (hasMore) {
                output.append("\n... [more lines available; use offset/limit]");
            }
            return ToolResult.ofText(output.toString());
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        } catch (IOException e) {
            return ToolResult.error("Failed to read file: " + e.getMessage());
        }
    }
}
