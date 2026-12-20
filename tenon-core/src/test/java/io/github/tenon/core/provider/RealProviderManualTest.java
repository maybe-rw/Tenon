package io.github.tenon.core.provider;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import io.github.tenon.core.model.UserMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Manual integration check against a real provider endpoint. Disabled unless
 * {@code -Dtenon.realProvider=<name>} is passed, and reads the API key only
 * from the provider's environment variable.
 */
@EnabledIfSystemProperty(named = "tenon.realProvider", matches = ".+")
class RealProviderManualTest {

    @Test
    void streamsFromRealProvider() {
        String providerName = System.getProperty("tenon.realProvider");
        ProviderInfo info = ProviderCatalog.find(providerName)
                .orElseThrow(() -> new IllegalArgumentException("Unknown provider: " + providerName));

        String rawModel = System.getProperty("tenon.realModel");
        if (rawModel == null || rawModel.isBlank()) {
            String defaultModel = info.defaultModel();
            if (defaultModel == null) {
                throw new IllegalArgumentException("Pass -Dtenon.realModel=<model> for provider " + providerName);
            }
            rawModel = info.findModel(defaultModel).orElseThrow().rawId();
        }

        String apiKey = System.getenv(info.envKey());
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("Environment variable " + info.envKey() + " is not set");
        }

        String baseUrl = info.baseUrl();
        if ("custom".equals(providerName)) {
            baseUrl = System.getenv("OPENAI_COMPATIBLE_BASE_URL");
            if (baseUrl == null || baseUrl.isBlank()) {
                throw new IllegalStateException("Environment variable OPENAI_COMPATIBLE_BASE_URL is not set");
            }
        }

        LanguageModel model = switch (info.protocol()) {
            case ANTHROPIC -> new AnthropicProvider(rawModel, baseUrl, apiKey);
            case OPENAI_COMPATIBLE -> new OpenAiCompatibleProvider(providerName, rawModel, baseUrl, apiKey);
            case GOOGLE -> throw new UnsupportedOperationException("Google adapter is not implemented yet");
        };

        String prompt = System.getProperty("tenon.realPrompt", "Reply with exactly: pong");
        List<ModelEvent> events = new ArrayList<>();
        model.stream(ChatRequest.of(null, UserMessage.ofText(prompt)), event -> {
            events.add(event);
            if (event instanceof ModelEvent.TextDelta delta) {
                System.out.print(delta.text());
            } else if (event instanceof ModelEvent.ReasoningDelta delta) {
                System.err.print(delta.text());
            } else if (event instanceof ModelEvent.Completed completed) {
                System.out.println();
                System.out.println("finish=" + completed.finishReason()
                        + " usage=" + completed.usage()
                        + " toolCalls=" + completed.toolCalls().size());
            }
        });

        ModelEvent.Completed completed = events.stream()
                .filter(ModelEvent.Completed.class::isInstance)
                .map(ModelEvent.Completed.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No Completed event received"));
        String text = events.stream()
                .filter(ModelEvent.TextDelta.class::isInstance)
                .map(event -> ((ModelEvent.TextDelta) event).text())
                .reduce("", String::concat);
        assertTrue(completed != null);
        assertFalse(text.isBlank(), "stream produced no text");
    }
}
