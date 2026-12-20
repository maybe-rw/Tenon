package io.github.tenon.core.model;

public enum FinishReason {
    STOP,
    LENGTH,
    TOOL_CALLS,
    CONTENT_FILTER,
    OTHER,
    ABORTED
}
