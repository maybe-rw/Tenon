package io.github.tenon.cli.tui;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public record StyledText(List<Span> spans) {

    public record Span(String text, Style style) {

        public Span {
            Objects.requireNonNull(text, "text");
            style = style == null ? Style.NONE : style;
        }
    }

    public static final StyledText EMPTY = new StyledText(List.of());

    public StyledText {
        spans = List.copyOf(spans);
    }

    public static StyledText empty() {
        return EMPTY;
    }

    public static StyledText of(String text) {
        return of(text, Style.NONE);
    }

    public static StyledText of(String text, Style style) {
        if (text == null || text.isEmpty()) {
            return EMPTY;
        }
        return new StyledText(List.of(new Span(text, style == null ? Style.NONE : style)));
    }

    public static StyledText concat(StyledText... parts) {
        List<Span> merged = new ArrayList<>();
        for (StyledText part : parts) {
            if (part == null) {
                continue;
            }
            for (Span span : part.spans()) {
                if (span.text().isEmpty()) {
                    continue;
                }
                if (!merged.isEmpty() && merged.getLast().style().equals(span.style())) {
                    Span last = merged.removeLast();
                    merged.add(new Span(last.text() + span.text(), last.style()));
                } else {
                    merged.add(span);
                }
            }
        }
        return new StyledText(merged);
    }

    public static StyledText space(int count) {
        return count <= 0 ? EMPTY : of(" ".repeat(count));
    }

    public boolean isEmpty() {
        return spans.isEmpty();
    }

    public String plainText() {
        StringBuilder out = new StringBuilder();
        for (Span span : spans) {
            out.append(span.text());
        }
        return out.toString();
    }

    public int width() {
        int width = 0;
        for (Span span : spans) {
            width += TextWidth.width(span.text());
        }
        return width;
    }
}
