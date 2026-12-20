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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class SearchToolsTest {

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

    @BeforeEach
    void setUp() throws IOException {
        Files.writeString(tempDir.resolve("a.java"), "class A {\n  String msg = \"hello\";\n}\n", StandardCharsets.UTF_8);
        Path sub = Files.createDirectories(tempDir.resolve("sub"));
        Files.writeString(sub.resolve("b.java"), "class B {\n  String MSG = \"HELLO\";\n}\n", StandardCharsets.UTF_8);
        Files.writeString(sub.resolve("notes.txt"), "hello world\nsecond hello line\n", StandardCharsets.UTF_8);
        Path hidden = Files.createDirectories(tempDir.resolve(".hidden"));
        Files.writeString(hidden.resolve("secret.java"), "hello secret\n", StandardCharsets.UTF_8);
        Files.createDirectories(tempDir.resolve(".git"));
        Files.writeString(tempDir.resolve(".git/config.java"), "hello git\n", StandardCharsets.UTF_8);
    }

    @Test
    void globMatchesRecursivelyAndByBasename() {
        GlobTool tool = new GlobTool();

        ToolResult recursive = tool.execute(call(tool, args("pattern", "**/*.java")), context());
        assertFalse(recursive.isError(), recursive.text());
        String out = recursive.text();
        assertTrue(out.contains("a.java"), out);
        assertTrue(out.contains("b.java"), out);
        assertTrue(out.contains("secret.java"), out);
        assertFalse(out.contains("notes.txt"), out);
        assertFalse(out.contains("config.java"), out);

        ToolResult basename = tool.execute(call(tool, args("pattern", "*.txt")), context());
        assertFalse(basename.isError(), basename.text());
        assertTrue(basename.text().contains("notes.txt"), basename.text());

        ToolResult none = tool.execute(call(tool, args("pattern", "**/*.rs")), context());
        assertFalse(none.isError());
        assertEquals("(no matches)", none.text());
    }

    @Test
    void listDirSortsEntriesAndMarksDirectories() throws IOException {
        ListDirTool tool = new ListDirTool();

        ToolResult result = tool.execute(call(tool, args("dirPath", ".")), context());

        assertFalse(result.isError(), result.text());
        assertEquals(".git/\n.hidden/\na.java\nsub/", result.text().replace("\r\n", "\n"));

        Path empty = Files.createDirectories(tempDir.resolve("empty"));
        ToolResult emptyResult = tool.execute(call(tool, args("dirPath", empty.toString())), context());
        assertFalse(emptyResult.isError());
        assertEquals("(empty directory)", emptyResult.text());
    }

    @Test
    void grepSupportsContentFilesAndCountModes() {
        GrepTool tool = new GrepTool();

        ToolResult content = tool.execute(call(tool, args("pattern", "hello", "glob", "*.txt")), context());
        assertFalse(content.isError(), content.text());
        assertTrue(content.text().contains("notes.txt:1:hello world"), content.text());
        assertTrue(content.text().contains("notes.txt:2:second hello line"), content.text());

        ToolResult files = tool.execute(
                call(tool, args("pattern", "hello", "outputMode", "files_with_matches")), context());
        assertFalse(files.isError(), files.text());
        assertTrue(files.text().contains("a.java"), files.text());
        assertTrue(files.text().contains("notes.txt"), files.text());
        assertFalse(files.text().contains(".hidden"), files.text());

        ToolResult count = tool.execute(
                call(tool, args("pattern", "hello", "glob", "*.txt", "outputMode", "count")), context());
        assertFalse(count.isError(), count.text());
        assertTrue(count.text().endsWith("notes.txt:2"), count.text());

        ToolResult caseSensitive = tool.execute(
                call(tool, args("pattern", "HELLO", "glob", "*.txt")), context());
        assertEquals("(no matches)", caseSensitive.text());

        ToolResult caseInsensitive = tool.execute(
                call(tool, args("pattern", "HELLO", "glob", "*.txt", "caseInsensitive", true)), context());
        assertTrue(caseInsensitive.text().contains("hello world"), caseInsensitive.text());
    }

    @Test
    void grepReportsInvalidRegexAndRespectsHeadLimit() {
        GrepTool tool = new GrepTool();

        ToolResult invalid = tool.execute(call(tool, args("pattern", "(")), context());
        assertTrue(invalid.isError());
        assertTrue(invalid.text().contains("Invalid regex"));

        ToolResult limited = tool.execute(call(tool, args("pattern", "hello", "headLimit", 1)), context());
        assertFalse(limited.isError(), limited.text());
        assertTrue(limited.text().contains("truncated at 1 output lines"), limited.text());
    }

    @Test
    void globMatcherHandlesBracesAndDoubleStar() {
        GlobMatcher matcher = new GlobMatcher("src/**/*.{ts,tsx}");
        assertTrue(matcher.matches(Path.of("src/app.ts")));
        assertTrue(matcher.matches(Path.of("src/deep/nested/app.tsx")));
        assertFalse(matcher.matches(Path.of("src/app.js")));
        assertFalse(matcher.matches(Path.of("other/app.ts")));
    }
}
