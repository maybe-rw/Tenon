package io.github.tenon.cli.tui;

import java.io.IOException;

public interface TuiTerminal extends AutoCloseable {

    int TIMEOUT = -2;
    int EOF = -1;

    record Size(int columns, int rows) {}

    Size size();

    int read(long timeoutMillis) throws IOException;

    void write(String text);

    void flush();

    @Override
    void close();
}
