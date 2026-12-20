package io.github.tenon.core.tools;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class GlobMatcher {

    private final Pattern pattern;
    private final boolean basenameOnly;

    GlobMatcher(String glob) {
        if (glob == null || glob.isBlank()) {
            throw new IllegalArgumentException("glob pattern must not be blank");
        }
        String normalized = glob.replace('\\', '/');
        if (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }
        this.basenameOnly = !normalized.contains("/");
        this.pattern = Pattern.compile(globToRegex(normalized));
    }

    boolean matches(Path relativePath) {
        Path fileName = relativePath.getFileName();
        if (fileName == null) {
            return false;
        }
        String target = basenameOnly ? fileName.toString() : relativePath.toString().replace('\\', '/');
        return pattern.matcher(target).matches();
    }

    private static String globToRegex(String glob) {
        StringBuilder regex = new StringBuilder("^");
        int i = 0;
        while (i < glob.length()) {
            char c = glob.charAt(i);
            switch (c) {
                case '*' -> {
                    if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                        i += 2;
                        if (i < glob.length() && glob.charAt(i) == '/') {
                            regex.append("(?:.*/)?");
                            i++;
                        } else {
                            regex.append(".*");
                        }
                    } else {
                        regex.append("[^/]*");
                        i++;
                    }
                }
                case '?' -> {
                    regex.append("[^/]");
                    i++;
                }
                case '{' -> {
                    int close = glob.indexOf('}', i);
                    if (close > i) {
                        regex.append("(?:");
                        String[] parts = glob.substring(i + 1, close).split(",", -1);
                        List<String> converted = new ArrayList<>();
                        for (String part : parts) {
                            converted.add(globToRegexBody(part));
                        }
                        regex.append(String.join("|", converted));
                        regex.append(')');
                        i = close + 1;
                    } else {
                        regex.append("\\{");
                        i++;
                    }
                }
                case '[' -> {
                    int close = glob.indexOf(']', i + 1);
                    if (close > i) {
                        String cls = glob.substring(i + 1, close);
                        if (cls.startsWith("!")) {
                            cls = "^" + cls.substring(1);
                        }
                        regex.append('[').append(cls.replace("\\", "\\\\")).append(']');
                        i = close + 1;
                    } else {
                        regex.append("\\[");
                        i++;
                    }
                }
                default -> {
                    appendEscaped(regex, c);
                    i++;
                }
            }
        }
        regex.append('$');
        return regex.toString();
    }

    private static String globToRegexBody(String glob) {
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') {
                if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                    regex.append(".*");
                    i++;
                } else {
                    regex.append("[^/]*");
                }
            } else {
                appendEscaped(regex, c);
            }
        }
        return regex.toString();
    }

    private static void appendEscaped(StringBuilder regex, char c) {
        if ("\\.^$|?*+()[]{}".indexOf(c) >= 0) {
            regex.append('\\');
        }
        regex.append(c);
    }
}
