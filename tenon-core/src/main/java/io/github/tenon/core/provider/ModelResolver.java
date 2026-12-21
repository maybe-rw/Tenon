package io.github.tenon.core.provider;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

public final class ModelResolver {

    public record ResolvedModel(ProviderInfo provider, String rawModelId, LanguageModel model) {}

    private static final List<String> DETECTION_ORDER = List.of(
            "qianwen", "anthropic", "openai", "deepseek", "alibaba", "google", "xai", "zhipu", "moonshotai");

    private ModelResolver() {}

    public static ResolvedModel resolve(String modelSpec) {
        return resolve(modelSpec, System::getenv);
    }

    public static ResolvedModel resolve(String modelSpec, Function<String, String> env) {
        Objects.requireNonNull(env, "env");
        if (modelSpec != null && !modelSpec.isBlank()) {
            String spec = modelSpec.trim();
            int colon = spec.indexOf(':');
            if (colon >= 0) {
                String providerName = spec.substring(0, colon);
                String rawModel = spec.substring(colon + 1).trim();
                if (rawModel.isEmpty()) {
                    throw new ProviderConfigException("Missing model name in spec: " + spec);
                }
                ProviderInfo info = ProviderCatalog.find(providerName)
                        .orElseThrow(() -> new ProviderConfigException("Unknown provider: " + providerName));
                return build(info, rawModel, env);
            }
            ProviderInfo info = ProviderCatalog.find(spec)
                    .orElseThrow(() -> new ProviderConfigException(
                            "Unknown model spec '" + spec + "'; use <provider>:<model> or a provider name"));
            if (info.defaultModel() == null) {
                throw new ProviderConfigException("Provider " + spec + " requires an explicit model: " + spec + ":<model>");
            }
            return build(info, defaultRawModel(info), env);
        }
        for (String name : DETECTION_ORDER) {
            ProviderInfo info = ProviderCatalog.find(name).orElseThrow();
            String key = env.apply(info.envKey());
            if (key != null && !key.isBlank() && info.defaultModel() != null) {
                return build(info, defaultRawModel(info), env);
            }
        }
        throw new ProviderConfigException(
                "No API key found. Set one of: TOKEN_PLAN_API_KEY (Qianwen Token Plan), ANTHROPIC_API_KEY,"
                        + " OPENAI_API_KEY, DEEPSEEK_API_KEY, ALIBABA_API_KEY, GOOGLE_GENERATIVE_AI_API_KEY,"
                        + " XAI_API_KEY, ZHIPU_API_KEY, MOONSHOT_API_KEY,"
                        + " or pass --model <provider>:<model> with OPENAI_COMPATIBLE_API_KEY.");
    }

    private static String defaultRawModel(ProviderInfo info) {
        return info.findModel(info.defaultModel()).map(ProviderModel::rawId).orElse(info.defaultModel());
    }

    private static ResolvedModel build(ProviderInfo info, String rawModel, Function<String, String> env) {
        String apiKey = env.apply(info.envKey());
        if (apiKey == null || apiKey.isBlank()) {
            throw new ProviderConfigException(
                    "Environment variable " + info.envKey() + " is not set for provider " + info.name());
        }
        String baseUrl = info.baseUrl();
        if ("custom".equals(info.name())) {
            baseUrl = env.apply("OPENAI_COMPATIBLE_BASE_URL");
            if (baseUrl == null || baseUrl.isBlank()) {
                throw new ProviderConfigException("Environment variable OPENAI_COMPATIBLE_BASE_URL is not set");
            }
        }
        LanguageModel model = switch (info.protocol()) {
            case ANTHROPIC -> new AnthropicProvider(rawModel, baseUrl, apiKey);
            case OPENAI_COMPATIBLE -> new OpenAiCompatibleProvider(info.name(), rawModel, baseUrl, apiKey);
            case GOOGLE -> throw new ProviderConfigException("Google Gemini adapter is not implemented yet");
        };
        return new ResolvedModel(info, rawModel, model);
    }
}
