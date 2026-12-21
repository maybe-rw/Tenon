package io.github.tenon.cli.tui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class SyntaxHighlighter {

    private static final Set<String> KEYWORDS = Set.of(
            "abstract", "assert", "async", "await", "boolean", "break", "byte", "case", "catch", "char", "class",
            "const", "continue", "def", "default", "do", "double", "elif", "else", "enum", "export", "extends",
            "false", "final", "finally", "float", "for", "from", "function", "if", "implements", "import", "in",
            "instanceof", "int", "interface", "is", "lambda", "let", "long", "new", "None", "nonlocal", "null",
            "package", "pass", "permits", "private", "protected", "public", "raise", "record", "return", "sealed",
            "short", "static", "super", "switch", "synchronized", "this", "throw", "throws", "trait", "transient",
            "true", "try", "type", "typeof", "var", "void", "volatile", "while", "with", "yield");

    private SyntaxHighlighter() {}

    public static List<StyledText> highlight(String code, String language) {
        String lang = normalize(language);
        List<StyledText> lines = new ArrayList<>();
        if (code == null) {
            return lines;
        }
        for (String line : code.split("\n", -1)) {
            lines.add(highlightLine(line, lang));
        }
        return lines;
    }

    public static StyledText highlightLine(String line, String language) {
        String lang = normalize(language);
        List<StyledText.Span> spans = new ArrayList<>();
        int index = 0;
        int length = line.length();
        while (index < length) {
            char c = line.charAt(index);
            if (isHashComment(lang) && c == '#') {
                append(spans, line.substring(index), Theme.CODE_COMMENT);
                break;
            }
            if (!isHashComment(lang) && !isJson(lang) && c == '/' && index + 1 < length && line.charAt(index + 1) == '/') {
                append(spans, line.substring(index), Theme.CODE_COMMENT);
                break;
            }
            if (!isHashComment(lang) && !isJson(lang) && c == '/' && index + 1 < length && line.charAt(index + 1) == '*') {
                int end = line.indexOf("*/", index + 2);
                int stop = end >= 0 ? end + 2 : length;
                append(spans, line.substring(index, stop), Theme.CODE_COMMENT);
                index = stop;
                continue;
            }
            if (c == '"' || c == '`' || (c == '\'' && !isJson(lang))) {
                int end = index + 1;
                while (end < length) {
                    char d = line.charAt(end);
                    if (d == '\\' && end + 1 < length) {
                        end += 2;
                        continue;
                    }
                    if (d == c) {
                        end++;
                        break;
                    }
                    end++;
                }
                append(spans, line.substring(index, end), Theme.CODE_STRING);
                index = end;
                continue;
            }
            if (Character.isDigit(c) && (index == 0 || !Character.isLetterOrDigit(line.charAt(index - 1)))) {
                int end = index + 1;
                while (end < length && (Character.isLetterOrDigit(line.charAt(end))
                        || line.charAt(end) == '.'
                        || line.charAt(end) == '_')) {
                    end++;
                }
                append(spans, line.substring(index, end), Theme.CODE_NUMBER);
                index = end;
                continue;
            }
            if (Character.isLetter(c) || c == '_' || c == '$') {
                int end = index + 1;
                while (end < length
                        && (Character.isLetterOrDigit(line.charAt(end))
                                || line.charAt(end) == '_'
                                || line.charAt(end) == '$')) {
                    end++;
                }
                String word = line.substring(index, end);
                append(spans, word, KEYWORDS.contains(word) ? Theme.CODE_KEYWORD : Theme.CODE_DEFAULT);
                index = end;
                continue;
            }
            append(spans, String.valueOf(c), Theme.CODE_DEFAULT);
            index++;
        }
        return new StyledText(spans);
    }

    public static StyledText diffLine(String line) {
        if (line.startsWith("+++") || line.startsWith("---")) {
            return StyledText.of(line, Theme.BOLD);
        }
        if (line.startsWith("@@")) {
            return StyledText.of(line, Theme.DIFF_HUNK);
        }
        if (line.startsWith("+")) {
            return StyledText.of(line, Theme.DIFF_ADD);
        }
        if (line.startsWith("-")) {
            return StyledText.of(line, Theme.DIFF_DEL);
        }
        return StyledText.of(line, Theme.CODE_DEFAULT);
    }

    private static void append(List<StyledText.Span> spans, String text, Style style) {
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

    private static String normalize(String language) {
        return language == null ? "" : language.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isHashComment(String lang) {
        return lang.equals("python") || lang.equals("py") || lang.equals("sh") || lang.equals("bash")
                || lang.equals("shell") || lang.equals("yaml") || lang.equals("yml") || lang.equals("toml");
    }

    private static boolean isJson(String lang) {
        return lang.equals("json");
    }
}
