package io.github.tenon.cli.tui;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class CellBuffer {

    public record Cell(String symbol, Style style, int width) {

        public Cell {
            Objects.requireNonNull(symbol, "symbol");
            style = style == null ? Style.NONE : style;
        }
    }

    private final List<Cell> cells;
    private final int columns;

    private CellBuffer(List<Cell> cells, int columns) {
        this.cells = List.copyOf(cells);
        this.columns = columns;
    }

    public static CellBuffer of(StyledText text, int width, Style padStyle) {
        List<Cell> cells = new ArrayList<>();
        int used = 0;
        Style padding = padStyle == null ? Style.NONE : padStyle;
        outer:
        for (StyledText.Span span : text.spans()) {
            for (String raw : TextWidth.graphemes(span.text())) {
                String symbol = raw.equals("\t") ? "    " : TextLayout.sanitize(raw);
                if (symbol.equals("\n") || symbol.equals("\r")) {
                    symbol = " ";
                }
                int graphemeWidth = TextWidth.graphemeWidth(symbol);
                if (graphemeWidth <= 0) {
                    continue;
                }
                if (used + graphemeWidth > width) {
                    break outer;
                }
                cells.add(new Cell(symbol, span.style(), graphemeWidth));
                used += graphemeWidth;
            }
        }
        while (used < width) {
            cells.add(new Cell(" ", padding, 1));
            used++;
        }
        return new CellBuffer(cells, width);
    }

    public int columns() {
        return columns;
    }

    public List<Cell> cells() {
        return cells;
    }

    public String render() {
        StringBuilder out = new StringBuilder();
        Style active = Style.NONE;
        boolean styled = false;
        for (Cell cell : cells) {
            if (!cell.style().equals(active)) {
                out.append(cell.style().sgr());
                active = cell.style();
                styled = !active.isPlain();
            }
            out.append(cell.symbol());
        }
        if (styled) {
            out.append("\u001b[0m");
        }
        return out.toString();
    }

    public boolean equalsContent(CellBuffer other) {
        return other != null && columns == other.columns && cells.equals(other.cells);
    }
}
