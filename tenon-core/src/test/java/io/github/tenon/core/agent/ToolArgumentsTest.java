package io.github.tenon.core.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ToolArgumentsTest {

    @Test
    void normalizesValidObjectArguments() {
        assertEquals(new ToolArguments.Sanitized("{}", true), ToolArguments.sanitize(null));
        assertEquals(new ToolArguments.Sanitized("{}", true), ToolArguments.sanitize("   "));
        assertEquals(new ToolArguments.Sanitized("{\"a\":1}", true), ToolArguments.sanitize("{\"a\": 1}"));
    }

    @Test
    void stripsMarkdownCodeFences() {
        ToolArguments.Sanitized sanitized = ToolArguments.sanitize("```json\n{\"text\":\"hi\"}\n```");

        assertEquals(new ToolArguments.Sanitized("{\"text\":\"hi\"}", true), sanitized);
    }

    @Test
    void marksInvalidOrNonObjectArgumentsWithEmptyObject() {
        ToolArguments.Sanitized invalid = ToolArguments.sanitize("{not json");
        assertEquals("{}", invalid.json());
        assertFalse(invalid.valid());

        ToolArguments.Sanitized array = ToolArguments.sanitize("[1,2]");
        assertEquals("{}", array.json());
        assertFalse(array.valid());

        ToolArguments.Sanitized fencedEmpty = ToolArguments.sanitize("```json\n\n```");
        assertEquals("{}", fencedEmpty.json());
        assertTrue(fencedEmpty.valid());
    }
}
