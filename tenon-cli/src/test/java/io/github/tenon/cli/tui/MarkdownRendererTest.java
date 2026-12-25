package io.github.tenon.cli.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class MarkdownRendererTest {

    private final MarkdownRenderer renderer = new MarkdownRenderer();

    private static boolean hasStyle(List<StyledText> lines, String text, Style style) {
        for (StyledText line : lines) {
            for (StyledText.Span span : line.spans()) {
                if (span.text().contains(text) && span.style().equals(style)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void rendersHeadingsEmphasisCodeAndLinks() {
        List<StyledText> lines = renderer.render("""
                # Title

                This is **bold** and *italic* with `code` and [link](https://example.com).

                - first item
                - second item
                """);

        assertTrue(hasStyle(lines, "Title", Theme.HEADING), lines.toString());
        assertTrue(hasStyle(lines, "bold", Style.NONE.bold()), lines.toString());
        assertTrue(hasStyle(lines, "italic", Style.NONE.italic()), lines.toString());
        assertTrue(hasStyle(lines, "code", Style.NONE.withForeground(45)), lines.toString());
        assertTrue(hasStyle(lines, "https://example.com", Style.NONE.withForeground(45).underline()), lines.toString());
        assertTrue(lines.stream().anyMatch(line -> line.plainText().startsWith("• first item")), lines.toString());
        assertTrue(lines.stream().anyMatch(line -> line.plainText().startsWith("• second item")), lines.toString());
    }

    @Test
    void highlightsFencedCodeBlocks() {
        List<StyledText> lines = renderer.render("""
                Before

                ```java
                // comment
                public String msg = "hi";
                ```

                After
                """);

        assertTrue(hasStyle(lines, "public", Theme.CODE_KEYWORD), lines.toString());
        assertTrue(hasStyle(lines, "\"hi\"", Theme.CODE_STRING), lines.toString());
        assertTrue(lines.stream().anyMatch(line -> line.plainText().contains("// comment")), lines.toString());
        assertTrue(lines.stream().anyMatch(line -> line.plainText().contains("After")), lines.toString());
    }

    @Test
    void rendersQuotesAndThematicBreaks() {
        List<StyledText> lines = renderer.render("> quoted text\n\n---\n");

        assertTrue(lines.stream().anyMatch(line -> line.plainText().startsWith("│ quoted text")), lines.toString());
        assertTrue(lines.stream().anyMatch(line -> line.plainText().contains("────")), lines.toString());
    }

    @Test
    void rendersOrderedListsWithNumbers() {
        List<StyledText> lines = renderer.render("1. one\n2. two\n");

        assertTrue(lines.stream().anyMatch(line -> line.plainText().startsWith("1. one")), lines.toString());
        assertTrue(lines.stream().anyMatch(line -> line.plainText().startsWith("2. two")), lines.toString());
        assertEquals("", renderer.render("").getFirst().plainText());
    }
}
