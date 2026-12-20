package io.github.tenon.core.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class ProviderCatalogTest {

    @Test
    void containsAllExpectedProviders() {
        List<String> names = ProviderCatalog.providers().stream().map(ProviderInfo::name).toList();

        assertEquals(
                List.of("anthropic", "openai", "deepseek", "alibaba", "google", "xai", "zhipu", "moonshotai", "custom"),
                names);
    }

    @Test
    void defaultModelBelongsToProvider() {
        for (ProviderInfo provider : ProviderCatalog.providers()) {
            if (provider.defaultModel() == null) {
                continue;
            }
            assertTrue(
                    provider.defaultModel().startsWith(provider.name() + ":"),
                    provider.name() + " default model has wrong prefix: " + provider.defaultModel());
            assertTrue(
                    provider.findModel(provider.defaultModel()).isPresent(),
                    provider.name() + " default model missing from models list");
            assertNotNull(provider.baseUrl(), provider.name() + " baseUrl");
        }
    }

    @Test
    void resolvesModelsAndRawIds() {
        Optional<ProviderInfo> openai = ProviderCatalog.find("openai");

        assertTrue(openai.isPresent());
        ProviderModel model = openai.get().findModel("openai:gpt-5.6-sol").orElseThrow();
        assertEquals("gpt-5.6-sol", model.rawId());
        assertTrue(model.vision());
    }

    @Test
    void customProviderUsesEscapeHatchEnvKey() {
        ProviderInfo custom = ProviderCatalog.find("custom").orElseThrow();

        assertEquals("OPENAI_COMPATIBLE_API_KEY", custom.envKey());
        assertNull(custom.baseUrl());
        assertNull(custom.defaultModel());
        assertEquals(ProviderProtocol.OPENAI_COMPATIBLE, custom.protocol());
    }
}
