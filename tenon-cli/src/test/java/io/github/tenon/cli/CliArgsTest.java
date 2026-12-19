package io.github.tenon.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class CliArgsTest {

    @Test
    void emptyArgsYieldDefaults() {
        CliArgs args = CliArgs.parse(new String[0]);

        assertFalse(args.help());
        assertFalse(args.version());
        assertFalse(args.smoke());
        assertEquals(List.of(), args.positional());
    }

    @Test
    void parsesShortAndLongFlags() {
        CliArgs args = CliArgs.parse(new String[] {"-h", "--version", "--smoke"});

        assertTrue(args.help());
        assertTrue(args.version());
        assertTrue(args.smoke());
    }

    @Test
    void collectsPositionalUntilDoubleDash() {
        CliArgs args = CliArgs.parse(new String[] {"hello", "-v", "--", "--not-an-option"});

        assertTrue(args.version());
        assertEquals(List.of("hello", "--not-an-option"), args.positional());
    }

    @Test
    void rejectsUnknownOption() {
        IllegalArgumentException error =
                assertThrows(IllegalArgumentException.class, () -> CliArgs.parse(new String[] {"--nope"}));

        assertTrue(error.getMessage().contains("--nope"));
    }
}
