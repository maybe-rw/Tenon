package io.github.tenon.cli.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class FrameRendererTest {

    @Test
    void rendersOnlyChangedRowsAndRestoresScreenOnClose() {
        FakeTuiTerminal terminal = new FakeTuiTerminal(20, 4);
        FrameRenderer renderer = new FrameRenderer(terminal);

        renderer.enter();
        renderer.render(
                List.of(StyledText.of("header"), StyledText.of("line one"), StyledText.of("line two"), StyledText.of("footer")),
                20,
                4,
                2,
                3);
        String firstOutput = terminal.rawOutput();
        assertTrue(firstOutput.contains("\u001b[?1049h"));
        assertTrue(firstOutput.contains("line one"));
        assertTrue(firstOutput.contains("line two"));
        assertTrue(firstOutput.contains("\u001b[3;4H"));

        int beforeSecond = terminal.rawOutput().length();
        renderer.render(
                List.of(StyledText.of("header"), StyledText.of("line one"), StyledText.of("line two"), StyledText.of("footer")),
                20,
                4,
                2,
                3);
        String secondDelta = terminal.rawOutput().substring(beforeSecond);
        assertFalse(secondDelta.contains("line one"), secondDelta);
        assertFalse(secondDelta.contains("header"), secondDelta);
        assertTrue(secondDelta.contains("\u001b[3;4H"), secondDelta);

        int beforeThird = terminal.rawOutput().length();
        renderer.render(
                List.of(StyledText.of("header"), StyledText.of("line 1"), StyledText.of("line two"), StyledText.of("footer")),
                20,
                4,
                2,
                3);
        String thirdDelta = terminal.rawOutput().substring(beforeThird);
        assertTrue(thirdDelta.contains("line 1"), thirdDelta);
        assertFalse(thirdDelta.contains("line two"), thirdDelta);

        int beforeResize = terminal.rawOutput().length();
        renderer.render(
                List.of(StyledText.of("header"), StyledText.of("line 1"), StyledText.of("line two"), StyledText.of("footer")),
                10,
                4,
                1,
                1);
        String resizeDelta = terminal.rawOutput().substring(beforeResize);
        assertTrue(resizeDelta.contains("\u001b[2J"), resizeDelta);

        renderer.close();
        String closeDelta = terminal.rawOutput().substring(beforeResize);
        assertTrue(closeDelta.contains("\u001b[?1049l"));
        assertEquals(4, 4);
    }
}
