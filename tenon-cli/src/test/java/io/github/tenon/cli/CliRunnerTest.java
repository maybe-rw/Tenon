package io.github.tenon.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import io.github.tenon.core.TenonVersion;

import org.junit.jupiter.api.Test;

class CliRunnerTest {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();
    private final CliRunner runner = new CliRunner(stream(out), stream(err));

    private static PrintStream stream(ByteArrayOutputStream buffer) {
        return new PrintStream(buffer, true, StandardCharsets.UTF_8);
    }

    private String outText() {
        return out.toString(StandardCharsets.UTF_8);
    }

    private String errText() {
        return err.toString(StandardCharsets.UTF_8);
    }

    @Test
    void versionPrintsVersionAndExitsZero() {
        int exitCode = runner.run(new String[] {"--version"});

        assertEquals(0, exitCode);
        assertEquals("tenon " + TenonVersion.VERSION, outText().trim());
        assertEquals("", errText());
    }

    @Test
    void helpPrintsUsageAndExitsZero() {
        int exitCode = runner.run(new String[] {"--help"});

        assertEquals(0, exitCode);
        assertTrue(outText().contains("Usage: tenon"));
        assertEquals("", errText());
    }

    @Test
    void unknownOptionExitsTwo() {
        int exitCode = runner.run(new String[] {"--nope"});

        assertEquals(2, exitCode);
        assertTrue(errText().contains("Unknown option: --nope"));
        assertTrue(errText().contains("Usage: tenon"));
    }

    @Test
    void noArgsReportsInteractiveModeNotReady() {
        int exitCode = runner.run(new String[0]);

        assertEquals(2, exitCode);
        assertTrue(errText().contains("interactive mode is not available yet"));
    }
}
