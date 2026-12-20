package io.github.tenon.core.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class SystemPromptBuilderTest {

    @Test
    void cachesRenderedPromptUntilInvalidated() {
        AtomicInteger renders = new AtomicInteger();
        SystemPromptBuilder builder = new SystemPromptBuilder(() -> {
            renders.incrementAndGet();
            return "stable prompt";
        });

        String first = builder.render();
        String second = builder.render();
        assertEquals("stable prompt", first);
        assertSame(first, second);
        assertEquals(1, renders.get());
        assertEquals(0, builder.invalidationCount());

        builder.invalidate();
        assertEquals("stable prompt", builder.render());
        assertEquals(first.length(), builder.render().length());
        assertEquals(2, renders.get());
        assertEquals(1, builder.invalidationCount());
    }

    @Test
    void staticPromptAlwaysReturnsSameValue() {
        SystemPromptBuilder builder = SystemPromptBuilder.staticPrompt("static");

        assertEquals("static", builder.render());
        builder.invalidate();
        assertEquals("static", builder.render());
        assertTrue(builder.render().equals("static"));
    }
}
