package io.github.tenon.cli.tui;

import java.io.IOException;

final class KeyReader {

    private final TuiTerminal terminal;

    KeyReader(TuiTerminal terminal) {
        this.terminal = terminal;
    }

    Key read(long timeoutMillis) throws IOException {
        int code = terminal.read(timeoutMillis);
        if (code == TuiTerminal.TIMEOUT) {
            return null;
        }
        if (code == TuiTerminal.EOF) {
            return Key.Special.EOF;
        }
        switch (code) {
            case 1:
                return Key.Special.CTRL_A;
            case 3:
                return Key.Special.CTRL_C;
            case 4:
                return Key.Special.CTRL_D;
            case 5:
                return Key.Special.CTRL_E;
            case 8, 127:
                return Key.Special.BACKSPACE;
            case 9:
                return Key.Special.TAB;
            case 10:
                return Key.Special.NEWLINE;
            case 11:
                return Key.Special.CTRL_K;
            case 12:
                return Key.Special.CTRL_L;
            case 13:
                return Key.Special.ENTER;
            case 21:
                return Key.Special.CTRL_U;
            case 23:
                return Key.Special.CTRL_W;
            case 27:
                return readEscape();
            default:
                break;
        }
        if (Character.isHighSurrogate((char) code)) {
            int low = terminal.read(25);
            if (low != TuiTerminal.TIMEOUT && low != TuiTerminal.EOF && Character.isLowSurrogate((char) low)) {
                return new Key.Char(new String(new char[] {(char) code, (char) low}));
            }
            return new Key.Char(String.valueOf((char) code));
        }
        if (code >= 32) {
            return new Key.Char(new String(Character.toChars(code)));
        }
        return Key.Special.UNKNOWN;
    }

    private Key readEscape() throws IOException {
        int next = terminal.read(15);
        if (next == TuiTerminal.TIMEOUT || next == TuiTerminal.EOF) {
            return Key.Special.ESC;
        }
        if (next == '[') {
            StringBuilder params = new StringBuilder();
            while (params.length() < 32) {
                int ch = terminal.read(25);
                if (ch == TuiTerminal.TIMEOUT || ch == TuiTerminal.EOF) {
                    return Key.Special.ESC;
                }
                char c = (char) ch;
                if (c >= '@' && c <= '~') {
                    params.append(c);
                    break;
                }
                params.append(c);
            }
            String sequence = params.toString();
            if (sequence.equals("200~")) {
                return readBracketedPaste();
            }
            return dispatchCsi(sequence);
        }
        if (next == 'O') {
            int ch = terminal.read(25);
            if (ch == TuiTerminal.TIMEOUT || ch == TuiTerminal.EOF) {
                return Key.Special.ESC;
            }
            return switch ((char) ch) {
                case 'A' -> Key.Special.UP;
                case 'B' -> Key.Special.DOWN;
                case 'C' -> Key.Special.RIGHT;
                case 'D' -> Key.Special.LEFT;
                case 'H' -> Key.Special.HOME;
                case 'F' -> Key.Special.END;
                default -> Key.Special.UNKNOWN;
            };
        }
        return Key.Special.ESC;
    }

    private Key readBracketedPaste() throws IOException {
        StringBuilder paste = new StringBuilder();
        while (paste.length() < 100_000) {
            int ch = terminal.read(100);
            if (ch == TuiTerminal.TIMEOUT || ch == TuiTerminal.EOF) {
                break;
            }
            paste.append((char) ch);
            if (paste.length() >= 6 && paste.substring(paste.length() - 6).equals("\u001b[201~")) {
                paste.setLength(paste.length() - 6);
                break;
            }
        }
        return new Key.Paste(paste.toString().replace("\r\n", "\n").replace('\r', '\n'));
    }

    private static Key dispatchCsi(String sequence) {
        return switch (sequence) {
            case "A" -> Key.Special.UP;
            case "B" -> Key.Special.DOWN;
            case "C" -> Key.Special.RIGHT;
            case "D" -> Key.Special.LEFT;
            case "H", "1~", "7~" -> Key.Special.HOME;
            case "F", "4~", "8~" -> Key.Special.END;
            case "3~" -> Key.Special.DELETE;
            case "5~" -> Key.Special.PAGE_UP;
            case "6~" -> Key.Special.PAGE_DOWN;
            default -> Key.Special.UNKNOWN;
        };
    }
}
