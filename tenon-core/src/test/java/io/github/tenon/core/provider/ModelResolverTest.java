package io.github.tenon.core.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

class ModelResolverTest {

    private static Function<String, String> env(Map<String, String> values) {
        return values::get;
    }

    @Test
    void autoDetectsFirstProviderWithKeyInOrder() {
        ModelResolver.ResolvedModel qianwen = ModelResolver.resolve(null, env(Map.of("TOKEN_PLAN_API_KEY", "sk-sp-test")));
        assertEquals("qianwen", qianwen.provider().name());
        assertEquals("qwen3.8-max", qianwen.rawModelId());
        OpenAiCompatibleProvider qianwenProvider = assertInstanceOf(OpenAiCompatibleProvider.class, qianwen.model());
        assertEquals("qianwen", qianwenProvider.providerId());
        assertEquals("qwen3.8-max", qianwenProvider.modelId());

        ModelResolver.ResolvedModel qianwenWins = ModelResolver.resolve(
                null, env(Map.of("TOKEN_PLAN_API_KEY", "sk-sp-test", "DEEPSEEK_API_KEY", "d")));
        assertEquals("qianwen", qianwenWins.provider().name());

        ModelResolver.ResolvedModel deepseek = ModelResolver.resolve(null, env(Map.of("DEEPSEEK_API_KEY", "k")));
        assertEquals("deepseek", deepseek.provider().name());
        assertEquals("deepseek-flash", deepseek.rawModelId());
        OpenAiCompatibleProvider provider = assertInstanceOf(OpenAiCompatibleProvider.class, deepseek.model());
        assertEquals("deepseek", provider.providerId());
        assertEquals("deepseek-flash", provider.modelId());

        ModelResolver.ResolvedModel anthropic = ModelResolver.resolve(
                null, env(Map.of("ANTHROPIC_API_KEY", "a", "OPENAI_API_KEY", "o")));
        assertEquals("anthropic", anthropic.provider().name());
        assertEquals("claude-sonnet-5", anthropic.rawModelId());
        assertInstanceOf(AnthropicProvider.class, anthropic.model());
    }

    @Test
    void resolvesQianwenTokenPlanModelsExplicitly() {
        ModelResolver.ResolvedModel resolved = ModelResolver.resolve(
                "qianwen:qwen3.8-flash", env(Map.of("TOKEN_PLAN_API_KEY", "sk-sp-test")));

        assertEquals("qianwen", resolved.provider().name());
        assertEquals("qwen3.8-flash", resolved.rawModelId());

        ModelResolver.ResolvedModel byProviderName = ModelResolver.resolve(
                "qianwen", env(Map.of("TOKEN_PLAN_API_KEY", "sk-sp-test")));
        assertEquals("qwen3.8-max", byProviderName.rawModelId());
    }

    @Test
    void explicitModelSpecOverridesDetection() {
        ModelResolver.ResolvedModel resolved = ModelResolver.resolve(
                "openai:gpt-5.6-sol", env(Map.of("ANTHROPIC_API_KEY", "a", "OPENAI_API_KEY", "o")));

        assertEquals("openai", resolved.provider().name());
        assertEquals("gpt-5.6-sol", resolved.rawModelId());
        assertEquals("gpt-5.6-sol", resolved.model().modelId());
    }

    @Test
    void providerNameUsesDefaultModel() {
        ModelResolver.ResolvedModel resolved =
                ModelResolver.resolve("zhipu", env(Map.of("ZHIPU_API_KEY", "z")));

        assertEquals("zhipu", resolved.provider().name());
        assertEquals("glm-5.3", resolved.rawModelId());
    }

    @Test
    void customProviderReadsEscapeHatchEnvVars() {
        ModelResolver.ResolvedModel resolved = ModelResolver.resolve(
                "custom:my-model",
                env(Map.of("OPENAI_COMPATIBLE_API_KEY", "c", "OPENAI_COMPATIBLE_BASE_URL", "http://localhost:9999/v1")));

        assertEquals("custom", resolved.provider().name());
        assertEquals("my-model", resolved.rawModelId());
        assertEquals("my-model", resolved.model().modelId());
    }

    @Test
    void reportsMissingKeysAndUnsupportedProviders() {
        ProviderConfigException noKey = assertThrows(
                ProviderConfigException.class, () -> ModelResolver.resolve(null, env(Map.of())));
        assertTrue(noKey.getMessage().contains("No API key found"));

        ProviderConfigException missingEnv = assertThrows(
                ProviderConfigException.class, () -> ModelResolver.resolve("openai:gpt-5.6-sol", env(Map.of())));
        assertTrue(missingEnv.getMessage().contains("OPENAI_API_KEY"));

        ProviderConfigException unknown = assertThrows(
                ProviderConfigException.class, () -> ModelResolver.resolve("bogus:x", env(Map.of())));
        assertTrue(unknown.getMessage().contains("Unknown provider"));

        ProviderConfigException missingUrl = assertThrows(
                ProviderConfigException.class,
                () -> ModelResolver.resolve("custom:m", env(Map.of("OPENAI_COMPATIBLE_API_KEY", "c"))));
        assertTrue(missingUrl.getMessage().contains("OPENAI_COMPATIBLE_BASE_URL"));

        ProviderConfigException google = assertThrows(
                ProviderConfigException.class,
                () -> ModelResolver.resolve("google:gemini-3.8-flash", env(Map.of("GOOGLE_GENERATIVE_AI_API_KEY", "g"))));
        assertTrue(google.getMessage().contains("Google Gemini adapter is not implemented yet"));
    }
}
