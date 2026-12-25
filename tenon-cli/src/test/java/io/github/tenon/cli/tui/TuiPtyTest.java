package io.github.tenon.cli.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import com.pty4j.PtyProcess;
import com.pty4j.PtyProcessBuilder;

@EnabledOnOs(value = OS.WINDOWS, disabledReason = "ConPTY path is Windows-specific; POSIX uses a different PTY stack")
class TuiPtyTest {

    @TempDir
    Path tempDir;

    @Test
    void drivesPermissionDialogInRealConsole() throws Exception {
        Path executable = Path.of("target", "tenon.exe").toAbsolutePath();
        Assumptions.assumeTrue(Files.isRegularFile(executable), "native executable not built: " + executable);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            boolean hasToolResult = request.contains("\"role\":\"tool\"");
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            OutputStream out = exchange.getResponseBody();
            String events;
            if (!hasToolResult) {
                events = "data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,"
                        + "\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"writeFile\","
                        + "\"arguments\":\"{\\\"filePath\\\":\\\"note.txt\\\",\\\"content\\\":\\\"hi-from-pty\\\"}\"}}]}}]}\n\n"
                        + "data: {\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\n";
            } else {
                events = "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"pty-done\"},\"finish_reason\":\"stop\"}]}\n\n";
            }
            out.write((events + "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.close();
            exchange.close();
        });
        server.start();
        PtyProcess process = null;
        try {
            int port = server.getAddress().getPort();
            Map<String, String> environment = new LinkedHashMap<>(System.getenv());
            environment.put("OPENAI_COMPATIBLE_API_KEY", "test");
            environment.put("OPENAI_COMPATIBLE_BASE_URL", "http://127.0.0.1:" + port + "/v1");
            process = new PtyProcessBuilder()
                    .setCommand(new String[] {executable.toString(), "--model", "custom:test-model"})
                    .setEnvironment(environment)
                    .setDirectory(tempDir.toString())
                    .setInitialColumns(110)
                    .setInitialRows(32)
                    .setConsole(false)
                    .start();

            StringBuilder output = new StringBuilder();
            PtyProcess runningProcess = process;
            Thread reader = Thread.ofVirtual().start(() -> readOutput(runningProcess, output));
            OutputStream input = process.getOutputStream();

            assertTrue(awaitPlain(output, "Tenon", 15_000), "TUI did not start: " + stripAnsi(output.toString()));
            input.write("write note\r".getBytes(StandardCharsets.UTF_8));
            input.flush();
            assertTrue(awaitPlain(output, "Permission required", 15_000),
                    "permission dialog missing: " + stripAnsi(output.toString()));
            input.write("y".getBytes(StandardCharsets.UTF_8));
            input.flush();
            assertTrue(awaitPlain(output, "pty-done", 15_000), "turn did not finish: " + stripAnsi(output.toString()));
            assertEquals("hi-from-pty", Files.readString(tempDir.resolve("note.txt")));
            input.write("/exit\r".getBytes(StandardCharsets.UTF_8));
            input.flush();
            assertTrue(process.waitFor(8, TimeUnit.SECONDS), "process did not exit");
            assertEquals(0, process.exitValue());
            reader.join(1000);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
            server.stop(0);
        }
    }

    private static void readOutput(PtyProcess process, StringBuilder output) {
        try (InputStream in = process.getInputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                synchronized (output) {
                    output.append(new String(buffer, 0, read, StandardCharsets.UTF_8));
                }
            }
        } catch (IOException ignored) {
            // process ended
        }
    }

    private static boolean awaitPlain(StringBuilder output, String needle, long timeoutMillis) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            String plain;
            synchronized (output) {
                plain = stripAnsi(output.toString());
            }
            if (plain.contains(needle)) {
                return true;
            }
            try {
                Thread.sleep(30);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    private static String stripAnsi(String text) {
        return text.replaceAll("\u001B\\[[0-9;?]*[ -/]*[@-~]", "").replace("\u001B", "");
    }
}
