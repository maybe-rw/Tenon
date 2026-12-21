package io.github.tenon.cli.tui;

import java.util.ArrayList;
import java.util.List;

public final class TextLayout {

    private TextLayout() {}

    public static List<StyledText> wrap(StyledText text, int maxWidth) {
        List<StyledText> lines = new ArrayList<>();
        if (maxWidth <= 0) {
            lines.add(StyledText.empty());
            return lines;
        }
        List<StyledText.Span> current = new ArrayList<>();
        int currentWidth = 0;
        for (StyledText.Span span : text.spans()) {
            for (String grapheme : TextWidth.graphemes(span.text())) {
                if (grapheme.equals("\n")) {
                    lines.add(new StyledText(current));
                    current.clear();
                    currentWidth = 0;
                    continue;
                }
                if (grapheme.equals("\r")) {
                    continue;
                }
                String symbol = grapheme.equals("\t") ? "    " : sanitize(grapheme);
                int graphemeWidth = TextWidth.graphemeWidth(symbol);
                if (graphemeWidth > maxWidth) {
                    graphemeWidth = maxWidth;
                }
                if (currentWidth + graphemeWidth > maxWidth && currentWidth > 0) {
                    lines.add(new StyledText(current));
                    current.clear();
                    currentWidth = 0;
                }
                appendSpan(current, symbol, span.style());
                currentWidth += graphemeWidth;
            }
        }
        if (!current.isEmpty() || lines.isEmpty()) {
            lines.add(new StyledText(current));
        }
        return lines;
    }

    public static StyledText truncate(StyledText text, int maxWidth, Style padStyle) {
        if (maxWidth <= 0) {
            return StyledText.empty();
        }
        List<StyledText.Span> spans = new ArrayList<>();
        int used = 0;
        outer:
        for (StyledText.Span span : text.spans()) {
            StringBuilder currentText = new StringBuilder();
            for (String grapheme : TextWidth.graphemes(span.text())) {
                if (grapheme.equals("\n") || grapheme.equals("\r")) {
                    grapheme = " ";
                }
                String symbol = grapheme.equals("\t") ? "    " : sanitize(grapheme);
                int graphemeWidth = TextWidth.graphemeWidth(symbol);
                if (used + graphemeWidth > maxWidth) {
                    if (!currentText.isEmpty()) {
                        spans.add(new StyledText.Span(currentText.toString(), span.style()));
                    }
                    break outer;
                }
                currentText.append(symbol);
                used += graphemeWidth;
            }
            if (!currentText.isEmpty()) {
                spans.add(new StyledText.Span(currentText.toString(), span.style()));
            }
        }
        if (used < maxWidth) {
            spans.add(new StyledText.Span(" ".repeat(maxWidth - used), padStyle == null ? Style.NONE : padStyle));
        }
        return new StyledText(spans);
    }

    static String sanitize(String grapheme) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < grapheme.length(); ) {
            int cp = grapheme.codePointAt(i);
            i += Character.charCount(cp);
            if (cp < 0x20 || cp == 0x7F) {
                out.append(' ');
            } else {
                out.appendCodePoint(cp);
            }
        }
        return out.toString();
    }

    private static void appendSpan(List<StyledText.Span> spans, String text, Style style) {
        if (text.isEmpty()) {
            return;
        }
        if (!spans.isEmpty() && spans.getLast().style().equals(style)) {
            StyledText.Span last = spans.removeLast();
            spans.add(new StyledText.Span(last.text() + text, style));
        } else {
            spans.add(new StyledText.Span(text, style));
        }
    }
}
