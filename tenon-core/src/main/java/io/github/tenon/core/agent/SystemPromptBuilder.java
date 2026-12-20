package io.github.tenon.core.agent;

import java.util.Objects;
import java.util.function.Supplier;

public final class SystemPromptBuilder {

    private final Supplier<String> renderer;
    private String cached;
    private int invalidationCount;

    public SystemPromptBuilder(Supplier<String> renderer) {
        this.renderer = Objects.requireNonNull(renderer, "renderer");
    }

    public static SystemPromptBuilder staticPrompt(String prompt) {
        Objects.requireNonNull(prompt, "prompt");
        return new SystemPromptBuilder(() -> prompt);
    }

    public synchronized String render() {
        String value = cached;
        if (value == null) {
            value = Objects.requireNonNull(renderer.get(), "system prompt renderer returned null");
            cached = value;
        }
        return value;
    }

    public synchronized void invalidate() {
        cached = null;
        invalidationCount++;
    }

    public synchronized int invalidationCount() {
        return invalidationCount;
    }
}
