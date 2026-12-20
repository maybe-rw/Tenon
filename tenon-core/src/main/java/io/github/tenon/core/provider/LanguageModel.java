package io.github.tenon.core.provider;

import java.util.function.Consumer;

public interface LanguageModel {

    String providerId();

    String modelId();

    void stream(ChatRequest request, Consumer<ModelEvent> listener, AbortSignal abort);

    default void stream(ChatRequest request, Consumer<ModelEvent> listener) {
        stream(request, listener, AbortSignal.NONE);
    }
}
