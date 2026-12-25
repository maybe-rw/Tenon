package io.github.tenon.cli.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SyntaxHighlighterTest {

    private static boolean hasStyle(StyledText text, String fragment, Style style) {
        for (StyledText.Span span : text.spans()) {
            if (span.text().contains(fragment) && span.style().equals(style)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void highlightsJavaKeywordsStringsNumbersAndComments() {
        StyledText line = SyntaxHighlighter.highlightLine("public int x = 42; // note \"str\"", "java");

        assertTrue(hasStyle(line, "public", Theme.CODE_KEYWORD));
        assertTrue(hasStyle(line, "int", Theme.CODE_KEYWORD));
        assertTrue(hasStyle(line, "42", Theme.CODE_NUMBER));
        assertTrue(hasStyle(line, "// note", Theme.CODE_COMMENT));

        StyledText withString = SyntaxHighlighter.highlightLine("String s = \"hi\";", "java");
        assertTrue(hasStyle(withString, "\"hi\"", Theme.CODE_STRING));
    }

    @Test
    void highlightsPythonCommentsAndKeywords() {
        StyledText line = SyntaxHighlighter.highlightLine("def f(): # comment", "python");

        assertTrue(hasStyle(line, "def", Theme.CODE_KEYWORD));
        assertTrue(hasStyle(line, "# comment", Theme.CODE_COMMENT));
    }

    @Test
    void stylesDiffLines() {
        assertEquals(Theme.DIFF_ADD, SyntaxHighlighter.diffLine("+added").spans().getFirst().style());
        assertEquals(Theme.DIFF_DEL, SyntaxHighlighter.diffLine("-removed").spans().getFirst().style());
        assertEquals(Theme.DIFF_HUNK, SyntaxHighlighter.diffLine("@@ -1 +1 @@").spans().getFirst().style());
        assertEquals(Theme.BOLD, SyntaxHighlighter.diffLine("+++ b/file").spans().getFirst().style());
    }
}
