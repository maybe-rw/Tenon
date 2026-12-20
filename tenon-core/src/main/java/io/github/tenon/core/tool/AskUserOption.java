package io.github.tenon.core.tool;

public record AskUserOption(String label, String description) {

    public AskUserOption {
        label = label == null ? "" : label;
        description = description == null ? "" : description;
    }
}
