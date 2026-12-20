package io.github.tenon.core.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;

public final class EditTool implements Tool {

    @Override
    public String name() {
        return "edit";
    }

    @Override
    public String description() {
        return "Replace an exact string in a text file. Fails if oldString is missing or occurs multiple times unless replaceAll is true.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "filePath", Map.of("type", "string", "description", "Absolute or project-relative path to the file"),
                        "oldString", Map.of("type", "string", "description", "Exact text to find"),
                        "newString", Map.of("type", "string", "description", "Replacement text"),
                        "replaceAll", Map.of("type", "boolean", "description", "Replace all occurrences (default false)")),
                "required", List.of("filePath", "oldString", "newString"));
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
            String oldString = args.requireString("oldString");
            String newString = args.requireString("newString");
            boolean replaceAll = Boolean.TRUE.equals(args.optionalBoolean("replaceAll"));
            if (oldString.isEmpty()) {
                return ToolResult.error("oldString must not be empty");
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
            String content = Files.readString(path, StandardCharsets.UTF_8);
            int occurrences = countOccurrences(content, oldString);
            if (occurrences == 0) {
                return ToolResult.error("oldString not found in " + path);
            }
            if (!replaceAll && occurrences > 1) {
                return ToolResult.error("oldString occurs " + occurrences + " times in " + path
                        + "; provide more context or set replaceAll=true");
            }
            String updated;
            if (replaceAll) {
                updated = content.replace(oldString, newString);
            } else {
                int index = content.indexOf(oldString);
                updated = content.substring(0, index) + newString + content.substring(index + oldString.length());
            }
            ToolFiles.writeStringAtomically(path, updated);
            return ToolResult.ofText("Replaced " + (replaceAll ? occurrences : 1) + " occurrence(s) in " + path);
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        } catch (IOException e) {
            return ToolResult.error("Failed to edit file: " + e.getMessage());
        }
    }

    private static int countOccurrences(String content, String needle) {
        int count = 0;
        int index = 0;
        while ((index = content.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }
}
