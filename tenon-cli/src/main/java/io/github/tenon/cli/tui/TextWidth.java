package io.github.tenon.cli.tui;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class TextWidth {

    private TextWidth() {}

    public static List<String> graphemes(String text) {
        List<String> graphemes = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return graphemes;
        }
        BreakIterator iterator = BreakIterator.getCharacterInstance(Locale.ROOT);
        iterator.setText(text);
        int start = iterator.first();
        for (int end = iterator.next(); end != BreakIterator.DONE; start = end, end = iterator.next()) {
            graphemes.add(text.substring(start, end));
        }
        return graphemes;
    }

    public static int width(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int width = 0;
        for (String grapheme : graphemes(text)) {
            width += graphemeWidth(grapheme);
        }
        return width;
    }

    public static int graphemeWidth(String grapheme) {
        if (grapheme == null || grapheme.isEmpty()) {
            return 0;
        }
        if (grapheme.indexOf('\u200D') >= 0 || grapheme.indexOf('\uFE0F') >= 0) {
            return 2;
        }
        int width = 0;
        for (int i = 0; i < grapheme.length(); ) {
            int codePoint = grapheme.codePointAt(i);
            i += Character.charCount(codePoint);
            width += codePointWidth(codePoint);
        }
        return width;
    }

    public static int codePointWidth(int codePoint) {
        if (codePoint == 0) {
            return 0;
        }
        if (codePoint < 0x20 || (codePoint >= 0x7F && codePoint < 0xA0)) {
            return 0;
        }
        if (isZeroWidth(codePoint)) {
            return 0;
        }
        if (isWide(codePoint)) {
            return 2;
        }
        return 1;
    }

    public static String truncate(String text, int maxWidth, String ellipsis) {
        if (text == null || maxWidth <= 0) {
            return "";
        }
        if (width(text) <= maxWidth) {
            return text;
        }
        String suffix = ellipsis == null ? "" : ellipsis;
        int suffixWidth = width(suffix);
        if (suffixWidth > maxWidth) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        int used = 0;
        for (String grapheme : graphemes(text)) {
            int graphemeWidth = graphemeWidth(grapheme);
            if (used + graphemeWidth + suffixWidth > maxWidth) {
                break;
            }
            out.append(grapheme);
            used += graphemeWidth;
        }
        return out.append(suffix).toString();
    }

    public static String padRight(String text, int targetWidth) {
        int current = width(text);
        if (current >= targetWidth) {
            return text;
        }
        return text + " ".repeat(targetWidth - current);
    }

    private static boolean isZeroWidth(int cp) {
        return (cp >= 0x0300 && cp <= 0x036F)
                || (cp >= 0x1AB0 && cp <= 0x1AFF)
                || (cp >= 0x1DC0 && cp <= 0x1DFF)
                || (cp >= 0x200B && cp <= 0x200F)
                || cp == 0x200D
                || (cp >= 0x20D0 && cp <= 0x20FF)
                || (cp >= 0xFE00 && cp <= 0xFE0F)
                || (cp >= 0xFE20 && cp <= 0xFE2F)
                || cp == 0xFEFF;
    }

    private static boolean isWide(int cp) {
        return (cp >= 0x1100 && cp <= 0x115F)
                || cp == 0x2329
                || cp == 0x232A
                || (cp >= 0x2E80 && cp <= 0xA4CF && cp != 0x303F)
                || (cp >= 0xAC00 && cp <= 0xD7A3)
                || (cp >= 0xF900 && cp <= 0xFAFF)
                || (cp >= 0xFE30 && cp <= 0xFE6F)
                || (cp >= 0xFF00 && cp <= 0xFF60)
                || (cp >= 0xFFE0 && cp <= 0xFFE6)
                || (cp >= 0x1F300 && cp <= 0x1FAFF)
                || (cp >= 0x20000 && cp <= 0x3FFFD);
    }
}
