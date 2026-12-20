package io.github.tenon.core.provider;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

final class TestHttpServer implements AutoCloseable {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    record RecordedRequest(String method, String path, Map<String, List<String>> headers, String body) {

        String header(String name) {
            return headers.entrySet().stream()
                    .filter(entry -> entry.getKey().equalsIgnoreCase(name))
                    .map(entry -> entry.getValue().getFirst())
                    .findFirst()
                    .orElse(null);
        }

        JsonNode json() {
            return MAPPER.readTree(body);
        }
    }

    interface Handler {
        void handle(HttpExchange exchange, RecordedRequest request) throws Exception;
    }

    private final HttpServer server;
    private final ExecutorService executor;
    private final AtomicReference<RecordedRequest> lastRequest = new AtomicReference<>();

    TestHttpServer(Handler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            try {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, List<String>> headers = new LinkedHashMap<>();
                exchange.getRequestHeaders().forEach((key, value) -> headers.put(key, List.copyOf(value)));
                RecordedRequest request = new RecordedRequest(
                        exchange.getRequestMethod(), exchange.getRequestURI().getPath(), headers, body);
                lastRequest.set(request);
                handler.handle(exchange, request);
            } catch (Exception ignored) {
                // client disconnects (abort/timeout tests) are expected
            } finally {
                exchange.close();
            }
        });
        server.start();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    RecordedRequest lastRequest() {
        return lastRequest.get();
    }

    static void sse(HttpExchange exchange, String... events) throws IOException {
        OutputStream out = sseOpen(exchange, events);
        out.close();
    }

    static OutputStream sseOpen(HttpExchange exchange, String... events) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        OutputStream out = exchange.getResponseBody();
        for (String event : events) {
            out.write(event.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        return out;
    }

    static void jsonError(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
