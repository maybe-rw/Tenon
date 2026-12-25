package io.github.tenon.cli.tui;

import java.io.IOException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

final class FakeTuiTerminal implements TuiTerminal {

    private final BlockingQueue<Integer> input = new LinkedBlockingQueue<>();
    private final StringBuffer output = new StringBuffer();
    private volatile Size size;
    private volatile boolean closed;
    private volatile long lastReadAt;

    FakeTuiTerminal(int columns, int rows) {
        this.size = new Size(columns, rows);
    }

    @Override
    public Size size() {
        return size;
    }

    void resize(int columns, int rows) {
        size = new Size(columns, rows);
    }

    void send(String text) {
        for (int i = 0; i < text.length(); i++) {
            input.add((int) text.charAt(i));
        }
    }

    void sendBytes(int... codes) {
        for (int code : codes) {
            input.add(code);
        }
    }

    @Override
    public int read(long timeoutMillis) throws IOException {
        lastReadAt = System.currentTimeMillis();
        try {
            Integer code = input.poll(timeoutMillis, TimeUnit.MILLISECONDS);
            return code == null ? TIMEOUT : code;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return EOF;
        }
    }

    @Override
    public void write(String text) {
        output.append(text);
    }

    @Override
    public void flush() {
        // no-op
    }

    @Override
    public void close() {
        closed = true;
    }

    boolean closed() {
        return closed;
    }

    String rawOutput() {
        return output.toString();
    }

    String plainOutput() {
        return stripAnsi(output.toString());
    }

    boolean awaitPlain(String needle, long timeoutMillis) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            if (plainOutput().contains(needle)) {
                return true;
            }
            try {
                Thread.sleep(15);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return plainOutput().contains(needle);
    }

    static String stripAnsi(String text) {
        return text.replaceAll("\u001B\\[[0-9;?]*[ -/]*[@-~]", "").replace("\u001B", "");
    }
}
