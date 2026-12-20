package io.github.tenon.core.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.provider.AbortSignal;
import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolContext;
import io.github.tenon.core.tool.ToolResult;
import io.github.tenon.core.tool.ToolSessionState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class FileToolsTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    @TempDir
    Path tempDir;

    private ToolContext context() {
        return new ToolContext(AbortSignal.NONE, tempDir, new ToolSessionState(), null);
    }

    private static ToolCall call(Tool tool, Map<String, Object> args) {
        return new ToolCall("call_1", tool.name(), MAPPER.writeValueAsString(args));
    }

    private static Map<String, Object> args(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    @Test
    void readFileReturnsNumberedLinesWithOffsetAndLimit() throws IOException {
        Files.writeString(tempDir.resolve("sample.txt"), "alpha\nbeta\ngamma\ndelta\n", StandardCharsets.UTF_8);
        ReadFileTool tool = new ReadFileTool();

        ToolResult all = tool.execute(call(tool, args("filePath", "sample.txt")), context());
        assertFalse(all.isError(), all.text());
        assertTrue(all.text().contains("     1\talpha"), all.text());
        assertTrue(all.text().contains("     4\tdelta"), all.text());

        ToolResult range = tool.execute(call(tool, args("filePath", "sample.txt", "offset", 2, "limit", 2)), context());
        assertFalse(range.isError());
        assertTrue(range.text().contains("     2\tbeta"), range.text());
        assertTrue(range.text().contains("     3\tgamma"), range.text());
        assertFalse(range.text().contains("alpha"));
        assertFalse(range.text().contains("delta"));
        assertTrue(range.text().contains("more lines available"), range.text());
    }

    @Test
    void readFileReportsMissingBinaryAndEmptyFiles() throws IOException {
        ReadFileTool tool = new ReadFileTool();

        ToolResult missing = tool.execute(call(tool, args("filePath", "nope.txt")), context());
        assertTrue(missing.isError());
        assertTrue(missing.text().contains("File not found"));

        Files.write(tempDir.resolve("binary.bin"), new byte[] {1, 2, 0, 3});
        ToolResult binary = tool.execute(call(tool, args("filePath", "binary.bin")), context());
        assertTrue(binary.isError());
        assertTrue(binary.text().contains("binary"));

        Files.writeString(tempDir.resolve("empty.txt"), "", StandardCharsets.UTF_8);
        ToolResult empty = tool.execute(call(tool, args("filePath", "empty.txt")), context());
        assertFalse(empty.isError());
        assertEquals("(no content in range)", empty.text());
    }

    @Test
    void writeFileCreatesDirectoriesAndOverwrites() throws IOException {
        WriteFileTool tool = new WriteFileTool();

        ToolResult created = tool.execute(
                call(tool, args("filePath", "nested/dir/out.txt", "content", "hello\nworld")), context());
        assertFalse(created.isError(), created.text());
        assertTrue(created.text().startsWith("Created"), created.text());
        assertEquals("hello\nworld", Files.readString(tempDir.resolve("nested/dir/out.txt")));

        ToolResult updated = tool.execute(call(tool, args("filePath", "nested/dir/out.txt", "content", "changed")), context());
        assertFalse(updated.isError(), updated.text());
        assertTrue(updated.text().startsWith("Updated"), updated.text());
        assertEquals("changed", Files.readString(tempDir.resolve("nested/dir/out.txt")));
    }

    @Test
    void editReplacesUniqueStringsAndSupportsReplaceAll() throws IOException {
        Path file = tempDir.resolve("target.txt");
        Files.writeString(file, "one two one three", StandardCharsets.UTF_8);
        EditTool tool = new EditTool();

        ToolResult ambiguous = tool.execute(
                call(tool, args("filePath", "target.txt", "oldString", "one", "newString", "X")), context());
        assertTrue(ambiguous.isError());
        assertTrue(ambiguous.text().contains("occurs 2 times"), ambiguous.text());

        ToolResult replacedAll = tool.execute(
                call(tool, args("filePath", "target.txt", "oldString", "one", "newString", "$X", "replaceAll", true)),
                context());
        assertFalse(replacedAll.isError(), replacedAll.text());
        assertEquals("$X two $X three", Files.readString(file));

        ToolResult missing = tool.execute(
                call(tool, args("filePath", "target.txt", "oldString", "absent", "newString", "y")), context());
        assertTrue(missing.isError());
        assertTrue(missing.text().contains("not found"));

        ToolResult single = tool.execute(
                call(tool, args("filePath", "target.txt", "oldString", "two", "newString", "2")), context());
        assertFalse(single.isError(), single.text());
        assertEquals("$X 2 $X three", Files.readString(file));
    }

    @Test
    void resolvesRelativePathsAgainstWorkingDirectory() throws IOException {
        Path sub = Files.createDirectories(tempDir.resolve("sub"));
        WriteFileTool tool = new WriteFileTool();

        ToolResult result = tool.execute(call(tool, args("filePath", "sub/child.txt", "content", "x")), context());

        assertFalse(result.isError(), result.text());
        assertTrue(Files.exists(sub.resolve("child.txt")));
    }

    @Test
    @EnabledOnOs(value = OS.WINDOWS, disabledReason = "POSIX allows renaming over an open file; this checks Windows file-lock behavior")
    void writeFileReportsErrorWhenTargetIsLockedOnWindows() throws IOException {
        Path target = tempDir.resolve("locked.txt");
        Files.writeString(target, "original", StandardCharsets.UTF_8);
        WriteFileTool tool = new WriteFileTool();
        try (java.nio.channels.FileChannel ignored =
                java.nio.channels.FileChannel.open(target, java.nio.file.StandardOpenOption.WRITE)) {
            ToolResult result = tool.execute(call(tool, args("filePath", "locked.txt", "content", "new")), context());
            assertTrue(result.isError(), "expected lock failure, got: " + result.text());
        }
        assertEquals("original", Files.readString(target));
    }
}
