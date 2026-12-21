package io.github.tenon.cli.tui;

import java.util.ArrayList;
import java.util.List;

public final class FrameRenderer implements AutoCloseable {

    private final TuiTerminal terminal;
    private List<CellBuffer> previous = List.of();
    private int previousRows = -1;
    private int previousColumns = -1;
    private boolean active;

    public FrameRenderer(TuiTerminal terminal) {
        this.terminal = terminal;
    }

    public void enter() {
        if (active) {
            return;
        }
        terminal.write("\u001b[?1049h\u001b[?25l\u001b[2J\u001b[H");
        terminal.flush();
        active = true;
        previous = List.of();
        previousRows = -1;
        previousColumns = -1;
    }

    public void invalidate() {
        previous = List.of();
        previousRows = -1;
        previousColumns = -1;
    }

    public void render(List<StyledText> frame, int columns, int rows, Integer cursorRow, Integer cursorColumn) {
        if (!active) {
            enter();
        }
        List<CellBuffer> next = new ArrayList<>(rows);
        for (int row = 0; row < rows; row++) {
            StyledText line = row < frame.size() ? frame.get(row) : StyledText.empty();
            next.add(CellBuffer.of(line, columns, Style.NONE));
        }
        boolean full = previousRows != rows || previousColumns != columns || previous.isEmpty();
        StringBuilder out = new StringBuilder();
        if (full) {
            out.append("\u001b[2J");
        }
        out.append("\u001b[?2026h");
        for (int row = 0; row < rows; row++) {
            if (full || !next.get(row).equalsContent(previous.get(row))) {
                out.append("\u001b[").append(row + 1).append(";1H\u001b[2K");
                out.append(next.get(row).render());
            }
        }
        if (cursorRow != null && cursorColumn != null) {
            out.append("\u001b[")
                    .append(Math.max(1, Math.min(rows, cursorRow + 1)))
                    .append(';')
                    .append(Math.max(1, Math.min(columns, cursorColumn + 1)))
                    .append("H\u001b[?25h");
        } else {
            out.append("\u001b[?25l");
        }
        out.append("\u001b[?2026l");
        terminal.write(out.toString());
        terminal.flush();
        previous = next;
        previousRows = rows;
        previousColumns = columns;
    }

    @Override
    public void close() {
        if (active) {
            terminal.write("\u001b[0m\u001b[?25h\u001b[?1049l");
            terminal.flush();
            active = false;
        }
    }
}
