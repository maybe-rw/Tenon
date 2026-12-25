package io.github.tenon.cli.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class CellBufferTest {

    @Test
    void composesStyledCellsWithWideCharactersAndPadding() {
        StyledText line = StyledText.concat(StyledText.of("你", Theme.USER), StyledText.of("ab", Theme.SYSTEM));

        CellBuffer buffer = CellBuffer.of(line, 6, Style.NONE);

        assertEquals(6, buffer.columns());
        String ansi = buffer.render();
        assertTrue(ansi.contains("你"), ansi);
        assertTrue(ansi.contains(Theme.USER.sgr()), ansi);
        assertTrue(ansi.contains("\u001b[0m"), ansi);
        assertEquals("你ab  ", FakeTuiTerminal.stripAnsi(ansi));
        int width = buffer.cells().stream().mapToInt(CellBuffer.Cell::width).sum();
        assertEquals(6, width);
    }

    @Test
    void clipsOverflowingLineWithoutSplittingWideCharacters() {
        CellBuffer buffer = CellBuffer.of(StyledText.of("ab你好"), 4, Style.NONE);

        assertEquals("ab你", FakeTuiTerminal.stripAnsi(buffer.render()));
        assertEquals(4, buffer.columns());
    }

    @Test
    void comparesContentForFrameDiffing() {
        CellBuffer first = CellBuffer.of(StyledText.of("hello"), 8, Style.NONE);
        CellBuffer same = CellBuffer.of(StyledText.of("hello"), 8, Style.NONE);
        CellBuffer different = CellBuffer.of(StyledText.of("hellp"), 8, Style.NONE);

        assertTrue(first.equalsContent(same));
        assertFalse(first.equalsContent(different));
        assertFalse(first.equalsContent(CellBuffer.of(StyledText.of("hello"), 9, Style.NONE)));
    }
}
