package io.github.tenon.core.model;

import java.util.Objects;

public record ImagePart(String mediaType, String base64Data) implements ContentPart {

    public ImagePart {
        Objects.requireNonNull(mediaType, "mediaType");
        Objects.requireNonNull(base64Data, "base64Data");
    }
}
