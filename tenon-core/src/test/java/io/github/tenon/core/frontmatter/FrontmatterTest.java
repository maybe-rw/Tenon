package io.github.tenon.core.frontmatter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FrontmatterTest {

    @Test
    void parsesFieldsAndBody() {
        Frontmatter.Document document = Frontmatter.parse("""
                ---
                name: "reviewer"
                description: 'Reviews code'
                argument-hint: <path>
                # a comment
                when-to-use: before merging
                ---
                Body line 1
                Body line 2
                """);

        assertEquals("reviewer", document.field("name"));
        assertEquals("Reviews code", document.field("description"));
        assertEquals("<path>", document.field("argument-hint"));
        assertEquals("before merging", document.field("when-to-use"));
        assertNull(document.field("missing"));
        assertEquals("Body line 1\nBody line 2", document.body());
    }

    @Test
    void handlesMissingUnclosedAndCrlfFrontmatter() {
        Frontmatter.Document plain = Frontmatter.parse("Just content\nsecond");
        assertTrue(plain.fields().isEmpty());
        assertEquals("Just content\nsecond", plain.body());

        Frontmatter.Document unclosed = Frontmatter.parse("---\nname: x\nbody");
        assertTrue(unclosed.fields().isEmpty());
        assertTrue(unclosed.body().contains("name: x"));

        Frontmatter.Document crlf = Frontmatter.parse("\uFEFF---\r\nname: crlf\r\n---\r\nline\r\n");
        assertEquals("crlf", crlf.field("name"));
        assertEquals("line", crlf.body());
    }
}
