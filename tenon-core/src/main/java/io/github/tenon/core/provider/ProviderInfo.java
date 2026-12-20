package io.github.tenon.core.provider;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public record ProviderInfo(
        String name,
        String displayName,
        ProviderProtocol protocol,
        String envKey,
        String defaultModel,
        String keyUrl,
        String baseUrl,
        List<ProviderModel> models) {

    public ProviderInfo {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(protocol, "protocol");
        Objects.requireNonNull(envKey, "envKey");
        models = models == null ? List.of() : List.copyOf(models);
    }

    public Optional<ProviderModel> findModel(String modelId) {
        return models.stream().filter(model -> model.id().equals(modelId)).findFirst();
    }
}
