package io.github.tenon.core.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.tenon.core.model.UserMessage;
import org.junit.jupiter.api.Test;

class TokenEstimatorTest {

    @Test
    void estimatesAsciiAndCjkText() {
        assertEquals(0, TokenEstimator.estimate(""));
        assertEquals(1, TokenEstimator.estimate("abcd"));
        assertEquals(2, TokenEstimator.estimate("abcdefgh"));
        assertEquals(2, TokenEstimator.estimate("你好"));
    }

    @Test
    void includesPerMessageOverhead() {
        assertEquals(4 + 2, TokenEstimator.estimate(UserMessage.ofText("12345678")));
        assertTrue(TokenEstimator.estimateRequest("sys", java.util.List.of(UserMessage.ofText("hi")), java.util.List.of())
                > TokenEstimator.estimate("sys"));
    }
}
