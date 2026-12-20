package io.github.tenon.core.provider;

import java.util.Objects;

public record ProviderModel(String id, String label, String description, boolean vision) {

    public ProviderModel {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        description = description == null ? "" : description;
    }

    public String rawId() {
        int separator = id.indexOf(':');
        return separator >= 0 ? id.substring(separator + 1) : id;
    }
}
