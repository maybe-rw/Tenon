package io.github.tenon.core.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;

public final class WriteFileTool implements Tool {

    @Override
    public String name() {
        return "writeFile";
    }

    @Override
    public String description() {
        return "Write full content to a file, creating parent directories if needed. Overwrites existing content.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "filePath", Map.of("type", "string", "description", "Absolute or project-relative path to the file"),
                        "content", Map.of("type", "string", "description", "Full content to write")),
                "required", List.of("filePath", "content"));
    }

    @Override
    public boolean writeTool() {
        return true;
    }

    @Override
    public ToolResult execute(ToolCall call, ToolContext context) {
        try {
            ToolArgs args = ToolArgs.of(call);
            Path path = ToolFiles.resolve(context.workingDirectory(), args.requireString("filePath"));
            String content = args.requireString("content");
            if (context.abortSignal().isAborted()) {
                return ToolResult.error("Aborted");
            }
            boolean existed = Files.exists(path);
            if (Files.isDirectory(path)) {
                return ToolResult.error("Path is a directory: " + path);
            }
            ToolFiles.writeStringAtomically(path, content);
            long lines = content.isEmpty() ? 0 : content.lines().count();
            return ToolResult.ofText((existed ? "Updated " : "Created ") + path + " ("
                    + content.length() + " chars, " + lines + " lines)");
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        } catch (IOException e) {
            return ToolResult.error("Failed to write file: " + e.getMessage());
        }
    }
}
