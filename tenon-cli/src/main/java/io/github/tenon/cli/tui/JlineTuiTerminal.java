package io.github.tenon.cli.tui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.jline.terminal.Attributes;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;

public final class JlineTuiTerminal implements TuiTerminal {

    private final Terminal terminal;
    private final Attributes savedAttributes;

    private JlineTuiTerminal(Terminal terminal, Attributes savedAttributes) {
        this.terminal = terminal;
        this.savedAttributes = savedAttributes;
    }

    public static JlineTuiTerminal openIfInteractive() throws IOException {
        Terminal terminal = TerminalBuilder.builder()
                .system(true)
                .encoding(StandardCharsets.UTF_8)
                .dumb(false)
                .build();
        if (terminal == null || "dumb".equals(terminal.getType())) {
            if (terminal != null) {
                terminal.close();
            }
            return null;
        }
        Attributes saved = terminal.enterRawMode();
        return new JlineTuiTerminal(terminal, saved);
    }

    @Override
    public Size size() {
        org.jline.terminal.Size size = terminal.getSize();
        return new Size(Math.max(20, size.getColumns()), Math.max(8, size.getRows()));
    }

    @Override
    public int read(long timeoutMillis) throws IOException {
        return terminal.reader().read(timeoutMillis);
    }

    @Override
    public void write(String text) {
        terminal.writer().print(text);
    }

    @Override
    public void flush() {
        terminal.flush();
    }

    @Override
    public void close() {
        try {
            terminal.writer().print("\u001b[0m\u001b[?25h\u001b[?1049l");
            terminal.flush();
        } finally {
            try {
                terminal.setAttributes(savedAttributes);
            } catch (RuntimeException ignored) {
                // terminal may already be closed
            }
            try {
                terminal.close();
            } catch (IOException ignored) {
                // best effort
            }
        }
    }
}
