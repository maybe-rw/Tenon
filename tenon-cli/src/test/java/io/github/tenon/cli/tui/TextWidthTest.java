package io.github.tenon.cli.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class TextWidthTest {

    @Test
    void measuresAsciiCjkCombiningAndEmoji() {
        assertEquals(5, TextWidth.width("hello"));
        assertEquals(4, TextWidth.width("你好"));
        assertEquals(2, TextWidth.width("你"));
        assertEquals(1, TextWidth.width("e\u0301"));
        assertEquals(2, TextWidth.width("😀"));
        assertEquals(0, TextWidth.width(""));
        assertEquals(4, TextWidth.width("a你b"));
    }

    @Test
    void splitsGraphemes() {
        assertEquals(List.of("a", "你", "b"), TextWidth.graphemes("a你b"));
        assertEquals(List.of("e\u0301"), TextWidth.graphemes("e\u0301"));
    }

    @Test
    void truncatesAndPadsByDisplayWidth() {
        assertEquals("你好世...", TextWidth.truncate("你好世界测试", 9, "..."));
        assertEquals("abc", TextWidth.truncate("abcdef", 3, ""));
        assertEquals(10, TextWidth.width(TextWidth.padRight("你好", 10)));
        assertEquals("你好      ", TextWidth.padRight("你好", 10));
    }

    @Test
    void wrapsStyledTextAtDisplayWidthIncludingNewlines() {
        StyledText text = StyledText.concat(
                StyledText.of("你好世界", Theme.USER),
                StyledText.of("abc\n", Theme.SYSTEM),
                StyledText.of("end", Theme.ASSISTANT));

        List<StyledText> lines = TextLayout.wrap(text, 4);

        assertEquals(4, lines.size());
        assertEquals("你好", lines.get(0).plainText());
        assertEquals("世界", lines.get(1).plainText());
        assertEquals("abc", lines.get(2).plainText());
        assertEquals("end", lines.get(3).plainText());
        assertTrue(lines.get(0).spans().getFirst().style().equals(Theme.USER));
        assertEquals(Theme.SYSTEM, lines.get(2).spans().getFirst().style());
        assertEquals("end", TextLayout.wrap(StyledText.of("end"), 4).getFirst().plainText());
    }
}
