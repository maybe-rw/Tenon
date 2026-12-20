package io.github.tenon.core.provider;

@FunctionalInterface
public interface AbortSignal {

    AbortSignal NONE = () -> false;

    boolean isAborted();
}
