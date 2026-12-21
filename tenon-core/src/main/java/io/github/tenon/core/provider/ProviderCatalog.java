package io.github.tenon.core.provider;

import java.util.List;
import java.util.Optional;

public final class ProviderCatalog {

    private static final List<ProviderInfo> PROVIDERS = List.of(
            new ProviderInfo(
                    "qianwen",
                    "Qianwen Token Plan",
                    ProviderProtocol.OPENAI_COMPATIBLE,
                    "TOKEN_PLAN_API_KEY",
                    "qianwen:qwen3.8-max",
                    "https://platform.qianwenai.com/home/api-keys",
                    "https://token-plan.maas.qianwenaiapi.com/compatible-mode/v1",
                    List.of(
                            model("qianwen:qwen4-max", "Qwen4 Max", "Latest Qwen reasoning flagship", true),
                            model("qianwen:qwen3.8-max", "Qwen3.8 Max", "Reasoning, vision, and text flagship", true),
                            model("qianwen:qwen3.8-flash", "Qwen3.8 Flash", "Fast multimodal model", true),
                            model("qianwen:qwen3.7-plus", "Qwen3.7 Plus", "Balanced model", true),
                            model("qianwen:qwen3.6-flash", "Qwen3.6 Flash", "Lightweight multimodal model", true),
                            model("qianwen:deepseek-v4.1-flash", "DeepSeek V4.1 Flash", "Third-party model on Token Plan", true),
                            model("qianwen:glm-5.3", "GLM-5.3", "Third-party text model on Token Plan", false))),
            new ProviderInfo(
                    "anthropic",
                    "Anthropic",
                    ProviderProtocol.ANTHROPIC,
                    "ANTHROPIC_API_KEY",
                    "anthropic:claude-sonnet-5",
                    "https://console.anthropic.com/",
                    "https://api.anthropic.com",
                    List.of(
                            model("anthropic:claude-fable-5-1", "Fable 5.1", "Newest adaptive-reasoning flagship", true),
                            model("anthropic:claude-opus-5", "Opus 5", "Latest Opus for complex reasoning", true),
                            model("anthropic:claude-sonnet-5", "Sonnet 5", "Best balance of speed and capability", true),
                            model("anthropic:claude-haiku-4-5", "Haiku 4.5", "Fastest, cheapest", true))),
            new ProviderInfo(
                    "openai",
                    "OpenAI",
                    ProviderProtocol.OPENAI_COMPATIBLE,
                    "OPENAI_API_KEY",
                    "openai:gpt-5.6-sol",
                    "https://platform.openai.com/api-keys",
                    "https://api.openai.com/v1",
                    List.of(
                            model("openai:gpt-6-astra", "GPT-6 Astra", "Newest flagship", true),
                            model("openai:gpt-5.6-sol", "GPT-5.6 Sol", "Balanced flagship", true),
                            model("openai:gpt-5.6-terra", "GPT-5.6 Terra", "Coding-focused", true),
                            model("openai:gpt-5.4-mini", "GPT-5.4 Mini", "Fast and cheap", true))),
            new ProviderInfo(
                    "deepseek",
                    "DeepSeek",
                    ProviderProtocol.OPENAI_COMPATIBLE,
                    "DEEPSEEK_API_KEY",
                    "deepseek:deepseek-flash",
                    "https://platform.deepseek.com/api_keys",
                    "https://api.deepseek.com/v1",
                    List.of(
                            model("deepseek:deepseek-flash", "DeepSeek V4.1 Flash", "Fast multimodal", true),
                            model("deepseek:deepseek-v4-pro", "DeepSeek V4 Pro", "Reasoning flagship", false))),
            new ProviderInfo(
                    "alibaba",
                    "Alibaba (Qwen)",
                    ProviderProtocol.OPENAI_COMPATIBLE,
                    "ALIBABA_API_KEY",
                    "alibaba:qwen3.8-max",
                    "https://bailian.console.aliyun.com/",
                    "https://dashscope.aliyuncs.com/compatible-mode/v1",
                    List.of(
                            model("alibaba:qwen3.8-max", "Qwen3.8 Max", "Text flagship", false),
                            model("alibaba:qwen3.8-flash", "Qwen3.8 Flash", "Fast text model", false),
                            model("alibaba:qwen3-vl-plus", "Qwen3-VL Plus", "Vision-language model", true))),
            new ProviderInfo(
                    "google",
                    "Google (Gemini)",
                    ProviderProtocol.GOOGLE,
                    "GOOGLE_GENERATIVE_AI_API_KEY",
                    "google:gemini-3.8-flash",
                    "https://aistudio.google.com/apikey",
                    "https://generativelanguage.googleapis.com",
                    List.of(
                            model("google:gemini-3.8-flash", "Gemini 3.8 Flash", "Fast multimodal", true),
                            model("google:gemini-2.5-pro", "Gemini 2.5 Pro", "Reasoning flagship", true))),
            new ProviderInfo(
                    "xai",
                    "xAI (Grok)",
                    ProviderProtocol.OPENAI_COMPATIBLE,
                    "XAI_API_KEY",
                    "xai:grok-4.6",
                    "https://console.x.ai/",
                    "https://api.x.ai/v1",
                    List.of(
                            model("xai:grok-4.6", "Grok 4.6", "Flagship multimodal", true),
                            model("xai:grok-4.5", "Grok 4.5", "Previous flagship", true))),
            new ProviderInfo(
                    "zhipu",
                    "Zhipu (GLM)",
                    ProviderProtocol.OPENAI_COMPATIBLE,
                    "ZHIPU_API_KEY",
                    "zhipu:glm-5.3",
                    "https://open.bigmodel.cn/usercenter/apikeys",
                    "https://open.bigmodel.cn/api/paas/v4",
                    List.of(
                            model("zhipu:glm-5.3", "GLM-5.3", "Text flagship", false),
                            model("zhipu:glm-5v-turbo", "GLM-5V Turbo", "Vision model", true))),
            new ProviderInfo(
                    "moonshotai",
                    "Moonshot (Kimi)",
                    ProviderProtocol.OPENAI_COMPATIBLE,
                    "MOONSHOT_API_KEY",
                    "moonshotai:kimi-k3",
                    "https://platform.moonshot.cn/console/api-keys",
                    "https://api.moonshot.cn/v1",
                    List.of(
                            model("moonshotai:kimi-k3", "Kimi K3", "Flagship multimodal", true),
                            model("moonshotai:kimi-k2.7-code", "Kimi K2.7 Code", "Coding model", true))),
            new ProviderInfo(
                    "custom",
                    "Custom (OpenAI-compatible)",
                    ProviderProtocol.OPENAI_COMPATIBLE,
                    "OPENAI_COMPATIBLE_API_KEY",
                    null,
                    null,
                    null,
                    List.of()));

    private ProviderCatalog() {}

    private static ProviderModel model(String id, String label, String description, boolean vision) {
        return new ProviderModel(id, label, description, vision);
    }

    public static List<ProviderInfo> providers() {
        return PROVIDERS;
    }

    public static Optional<ProviderInfo> find(String name) {
        return PROVIDERS.stream().filter(provider -> provider.name().equals(name)).findFirst();
    }
}
