package io.github.tenon.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
        assertFalse(args.sessions());
        assertFalse(args.print());
        assertFalse(args.plan());
        assertFalse(args.continueSession());
        assertFalse(args.trust());
        assertFalse(args.plain());
        assertNull(args.resume());
        assertNull(args.name());
        assertNull(args.model());
        assertNull(args.maxTurns());
        assertEquals(List.of(), args.positional());
    }

    @Test
    void parsesShortAndLongFlags() {
        CliArgs args = CliArgs.parse(new String[] {
            "-h", "--version", "--smoke", "--sessions", "-p", "--plan", "-c", "--trust", "--plain"
        });

        assertTrue(args.help());
        assertTrue(args.version());
        assertTrue(args.smoke());
        assertTrue(args.sessions());
        assertTrue(args.print());
        assertTrue(args.plan());
        assertTrue(args.continueSession());
        assertTrue(args.trust());
        assertTrue(args.plain());
    }

    @Test
    void parsesValueOptionsInBothForms() {
        CliArgs args = CliArgs.parse(new String[] {
            "--model", "deepseek:deepseek-chat",
            "--resume", "session-1",
            "--name=worker",
            "--max-turns=7",
            "-m", "openai:gpt-5.6-sol",
            "prompt words"
        });

        assertEquals("openai:gpt-5.6-sol", args.model());
        assertEquals("session-1", args.resume());
        assertEquals("worker", args.name());
        assertEquals(7, args.maxTurns());
        assertEquals(List.of("prompt words"), args.positional());
    }

    @Test
    void parsesEqualsFormForModel() {
        CliArgs args = CliArgs.parse(new String[] {"--model=anthropic:claude-sonnet-5", "-p", "hi"});

        assertEquals("anthropic:claude-sonnet-5", args.model());
        assertTrue(args.print());
        assertEquals(List.of("hi"), args.positional());
    }

    @Test
    void collectsPositionalUntilDoubleDash() {
        CliArgs args = CliArgs.parse(new String[] {"hello", "-v", "--", "--not-an-option"});

        assertTrue(args.version());
        assertEquals(List.of("hello", "--not-an-option"), args.positional());
    }

    @Test
    void rejectsInvalidOptionsValues() {
        IllegalArgumentException unknown =
                assertThrows(IllegalArgumentException.class, () -> CliArgs.parse(new String[] {"--nope"}));
        assertTrue(unknown.getMessage().contains("--nope"));

        IllegalArgumentException missing = assertThrows(
                IllegalArgumentException.class, () -> CliArgs.parse(new String[] {"--model"}));
        assertTrue(missing.getMessage().contains("Missing value for --model"));

        IllegalArgumentException badTurns = assertThrows(
                IllegalArgumentException.class, () -> CliArgs.parse(new String[] {"--max-turns", "0"}));
        assertTrue(badTurns.getMessage().contains("positive integer"));

        IllegalArgumentException notNumber = assertThrows(
                IllegalArgumentException.class, () -> CliArgs.parse(new String[] {"--max-turns", "abc"}));
        assertTrue(notNumber.getMessage().contains("positive integer"));
    }
}
