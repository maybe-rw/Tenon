package io.github.tenon.core.frontmatter;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class Frontmatter {

    public record Document(Map<String, String> fields, String body) {
        public Document {
            fields = Map.copyOf(new LinkedHashMap<>(fields));
        }

        public String field(String... names) {
            for (String name : names) {
                String value = fields.get(name);
                if (value != null && !value.isBlank()) {
                    return value;
                }
            }
            return null;
        }
    }

    private Frontmatter() {}

    public static Document parse(String content) {
        if (content == null || content.isEmpty()) {
            return new Document(Map.of(), "");
        }
        String text = content.charAt(0) == '\uFEFF' ? content.substring(1) : content;
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        if (lines.length == 0 || !lines[0].trim().equals("---")) {
            return new Document(Map.of(), normalized.strip());
        }
        int closing = -1;
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].trim().equals("---")) {
                closing = i;
                break;
            }
        }
        if (closing < 0) {
            return new Document(Map.of(), normalized.strip());
        }
        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 1; i < closing; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            if (value.length() >= 2) {
                char first = value.charAt(0);
                char last = value.charAt(value.length() - 1);
                if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                    value = value.substring(1, value.length() - 1);
                }
            }
            fields.put(key, value);
        }
        String body = String.join("\n", java.util.Arrays.copyOfRange(lines, closing + 1, lines.length));
        return new Document(fields, body.strip());
    }
}
