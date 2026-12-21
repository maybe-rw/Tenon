package io.github.tenon.cli.tui;

final class InputEditor {

    private String text = "";
    private int cursor = 0;

    String text() {
        return text;
    }

    int cursor() {
        return cursor;
    }

    boolean isEmpty() {
        return text.isEmpty();
    }

    void setText(String value) {
        text = value == null ? "" : value;
        cursor = text.length();
    }

    void clear() {
        text = "";
        cursor = 0;
    }

    void insert(String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        text = text.substring(0, cursor) + value + text.substring(cursor);
        cursor += value.length();
    }

    void backspace() {
        if (cursor <= 0) {
            return;
        }
        int previous = text.offsetByCodePoints(cursor, -1);
        text = text.substring(0, previous) + text.substring(cursor);
        cursor = previous;
    }

    void delete() {
        if (cursor >= text.length()) {
            return;
        }
        int next = text.offsetByCodePoints(cursor, 1);
        text = text.substring(0, cursor) + text.substring(next);
    }

    void deleteLastChar() {
        if (!text.isEmpty()) {
            text = text.substring(0, text.length() - 1);
            cursor = Math.min(cursor, text.length());
        }
    }

    void left() {
        if (cursor > 0) {
            cursor = text.offsetByCodePoints(cursor, -1);
        }
    }

    void right() {
        if (cursor < text.length()) {
            cursor = text.offsetByCodePoints(cursor, 1);
        }
    }

    void home() {
        cursor = 0;
    }

    void end() {
        cursor = text.length();
    }

    void deleteToEnd() {
        text = text.substring(0, cursor);
    }

    void deleteWordBack() {
        int position = cursor;
        while (position > 0 && Character.isWhitespace(text.charAt(position - 1))) {
            position--;
        }
        while (position > 0 && !Character.isWhitespace(text.charAt(position - 1))) {
            position--;
        }
        text = text.substring(0, position) + text.substring(cursor);
        cursor = position;
    }
}
