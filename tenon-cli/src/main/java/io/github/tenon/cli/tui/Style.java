package io.github.tenon.cli.tui;

import java.util.Objects;

public final class Style {

    public static final Style NONE = new Style(null, null, false, false, false, false, false);

    private final Integer foreground;
    private final Integer background;
    private final boolean bold;
    private final boolean dim;
    private final boolean italic;
    private final boolean underline;
    private final boolean inverse;

    private Style(
            Integer foreground,
            Integer background,
            boolean bold,
            boolean dim,
            boolean italic,
            boolean underline,
            boolean inverse) {
        this.foreground = foreground;
        this.background = background;
        this.bold = bold;
        this.dim = dim;
        this.italic = italic;
        this.underline = underline;
        this.inverse = inverse;
    }

    public static Style fg(int color) {
        return new Style(color, null, false, false, false, false, false);
    }

    public static Style bg(int color) {
        return new Style(null, color, false, false, false, false, false);
    }

    public Integer foreground() {
        return foreground;
    }

    public Integer background() {
        return background;
    }

    public boolean isBold() {
        return bold;
    }

    public boolean isDim() {
        return dim;
    }

    public boolean isItalic() {
        return italic;
    }

    public boolean isUnderline() {
        return underline;
    }

    public boolean isInverse() {
        return inverse;
    }

    public boolean isPlain() {
        return foreground == null
                && background == null
                && !bold
                && !dim
                && !italic
                && !underline
                && !inverse;
    }

    public Style bold() {
        return new Style(foreground, background, true, dim, italic, underline, inverse);
    }

    public Style dim() {
        return new Style(foreground, background, bold, true, italic, underline, inverse);
    }

    public Style italic() {
        return new Style(foreground, background, bold, dim, true, underline, inverse);
    }

    public Style underline() {
        return new Style(foreground, background, bold, dim, italic, true, inverse);
    }

    public Style inverse() {
        return new Style(foreground, background, bold, dim, italic, underline, true);
    }

    public Style withForeground(int color) {
        return new Style(color, background, bold, dim, italic, underline, inverse);
    }

    public Style withBackground(int color) {
        return new Style(foreground, color, bold, dim, italic, underline, inverse);
    }

    public String sgr() {
        StringBuilder out = new StringBuilder("\u001b[0");
        if (bold) {
            out.append(";1");
        }
        if (dim) {
            out.append(";2");
        }
        if (italic) {
            out.append(";3");
        }
        if (underline) {
            out.append(";4");
        }
        if (inverse) {
            out.append(";7");
        }
        if (foreground != null) {
            out.append(";38;5;").append(foreground);
        }
        if (background != null) {
            out.append(";48;5;").append(background);
        }
        return out.append('m').toString();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Style style)) {
            return false;
        }
        return bold == style.bold
                && dim == style.dim
                && italic == style.italic
                && underline == style.underline
                && inverse == style.inverse
                && Objects.equals(foreground, style.foreground)
                && Objects.equals(background, style.background);
    }

    @Override
    public int hashCode() {
        return Objects.hash(foreground, background, bold, dim, italic, underline, inverse);
    }

    @Override
    public String toString() {
        return "Style[fg=" + foreground + ", bg=" + background + ", bold=" + bold + ", dim=" + dim
                + ", italic=" + italic + ", underline=" + underline + ", inverse=" + inverse + "]";
    }
}
