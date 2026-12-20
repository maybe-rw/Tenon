package io.github.tenon.core.provider;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

final class SseReader implements AutoCloseable {

    record Event(String event, String data) {}

    private static final Object END = new Object();

    private final InputStream body;
    private final BlockingQueue<Object> queue = new LinkedBlockingQueue<>();
    private final Thread pump;
    private volatile boolean closed;

    SseReader(InputStream body) {
        this.body = body;
        this.pump = Thread.ofVirtual().name("tenon-sse-reader").start(this::pump);
    }

    private void pump() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                queue.offer(line);
            }
            queue.offer(END);
        } catch (IOException e) {
            if (!closed) {
                queue.offer(e);
            }
        }
    }

    private String nextLine(Duration idleTimeout, AbortSignal abort) {
        long deadline = System.nanoTime() + idleTimeout.toNanos();
        while (true) {
            if (abort.isAborted()) {
                throw ModelException.aborted();
            }
            long remainingNanos = deadline - System.nanoTime();
            if (remainingNanos <= 0) {
                throw ModelException.timeout("Stream idle timeout after " + idleTimeout.toMillis() + "ms", null);
            }
            long waitMillis = Math.max(1, Math.min(remainingNanos / 1_000_000, 50));
            Object item;
            try {
                item = queue.poll(waitMillis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw ModelException.aborted();
            }
            if (item == null) {
                continue;
            }
            if (item == END) {
                return null;
            }
            if (item instanceof IOException io) {
                throw ModelException.network("Stream read failed: " + io.getMessage(), io);
            }
            return (String) item;
        }
    }

    Event nextEvent(Duration idleTimeout, AbortSignal abort) {
        String eventName = null;
        StringBuilder data = new StringBuilder();
        boolean hasData = false;
        while (true) {
            String line = nextLine(idleTimeout, abort);
            if (line == null) {
                return hasData ? new Event(eventName, data.toString()) : null;
            }
            if (line.isEmpty()) {
                if (hasData) {
                    return new Event(eventName, data.toString());
                }
                eventName = null;
                continue;
            }
            if (line.startsWith(":")) {
                continue;
            }
            int colon = line.indexOf(':');
            String field;
            String value;
            if (colon < 0) {
                field = line;
                value = "";
            } else {
                field = line.substring(0, colon);
                value = line.substring(colon + 1);
                if (value.startsWith(" ")) {
                    value = value.substring(1);
                }
            }
            switch (field) {
                case "event" -> eventName = value;
                case "data" -> {
                    if (hasData) {
                        data.append('\n');
                    }
                    data.append(value);
                    hasData = true;
                }
                default -> {
                    // ignore id/retry and unknown fields
                }
            }
        }
    }

    @Override
    public void close() {
        closed = true;
        try {
            body.close();
        } catch (IOException ignored) {
            // best effort
        }
        pump.interrupt();
    }
}
