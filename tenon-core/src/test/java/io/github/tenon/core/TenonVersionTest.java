package io.github.tenon.core;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class TenonVersionTest {

    @Test
    void versionIsPresent() {
        assertFalse(TenonVersion.VERSION.isBlank());
    }
}
