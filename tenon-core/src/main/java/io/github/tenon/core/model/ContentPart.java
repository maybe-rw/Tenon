package io.github.tenon.core.model;

public sealed interface ContentPart permits TextPart, ImagePart {

    static ContentPart text(String text) {
        return new TextPart(text);
    }

    static ContentPart image(String mediaType, String base64Data) {
        return new ImagePart(mediaType, base64Data);
    }
}
