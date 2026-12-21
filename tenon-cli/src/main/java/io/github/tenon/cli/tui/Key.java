package io.github.tenon.cli.tui;

public sealed interface Key permits Key.Char, Key.Paste, Key.Special {

    record Char(String text) implements Key {}

    record Paste(String text) implements Key {}

    enum Special implements Key {
        ENTER,
        NEWLINE,
        BACKSPACE,
        DELETE,
        LEFT,
        RIGHT,
        UP,
        DOWN,
        HOME,
        END,
        PAGE_UP,
        PAGE_DOWN,
        ESC,
        CTRL_C,
        CTRL_D,
        CTRL_L,
        CTRL_U,
        CTRL_K,
        CTRL_W,
        CTRL_A,
        CTRL_E,
        TAB,
        EOF,
        UNKNOWN
    }
}
