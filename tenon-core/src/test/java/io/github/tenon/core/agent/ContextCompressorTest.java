package io.github.tenon.core.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.SystemMessage;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.UserMessage;
import org.junit.jupiter.api.Test;

class ContextCompressorTest {

    @Test
    void leavesMessagesUntouchedBelowThreshold() {
        List<Message> messages = List.of(UserMessage.ofText("hi"), AssistantMessage.text("hello"));

        ContextCompressor.Result result = ContextCompressor.compress(
                messages, "sys", List.of(), new CompressionPolicy(10_000, 0.8, 1_000));

        assertFalse(result.compacted());
        assertEquals(messages, result.messages());
        assertEquals(result.originalTokens(), result.newTokens());
        assertEquals(0, result.droppedMessages());
        assertEquals(0, result.prunedToolResults());
    }

    @Test
    void prunesOldToolResultsBeforeDroppingMessages() {
        List<Message> messages = List.of(
                UserMessage.ofText("u1"),
                AssistantMessage.toolCalls(List.of(new ToolCall("c1", "big", "{}"))),
                ToolResultMessage.ofText("c1", "big", "x".repeat(800)),
                UserMessage.ofText("u2"),
                AssistantMessage.text("short"));
        int original = TokenEstimator.estimateRequest("sys", messages, List.of());
        CompressionPolicy policy = new CompressionPolicy(original - 50, 1.0, 60);

        ContextCompressor.Result result = ContextCompressor.compress(messages, "sys", List.of(), policy);

        assertTrue(result.compacted());
        assertEquals(0, result.droppedMessages());
        assertEquals(1, result.prunedToolResults());
        assertEquals(5, result.messages().size());
        assertTrue(result.newTokens() < result.originalTokens());
        ToolResultMessage pruned = assertInstanceOf(ToolResultMessage.class, result.messages().get(2));
        assertEquals("c1", pruned.toolCallId());
        assertEquals("big", pruned.toolName());
        assertTrue(pruned.content().stream().anyMatch(part -> part.toString().contains("omitted")));
    }

    @Test
    void forceCompressCompactsEvenBelowThreshold() {
        List<Message> messages = new ArrayList<>(List.of(
                UserMessage.ofText("first question ".repeat(20)),
                AssistantMessage.text("first answer ".repeat(20)),
                UserMessage.ofText("second question with some words"),
                AssistantMessage.text("second answer")));
        CompressionPolicy policy = new CompressionPolicy(100_000, 0.8, 10);

        assertFalse(ContextCompressor.compress(messages, "sys", List.of(), policy).compacted());

        ContextCompressor.Result forced = ContextCompressor.forceCompress(messages, "sys", List.of(), policy);

        assertTrue(forced.compacted());
        assertTrue(forced.droppedMessages() > 0);
        assertInstanceOf(SystemMessage.class, forced.messages().getFirst());
        assertTrue(forced.newTokens() < forced.originalTokens());
    }

    @Test
    void dropsOldestGroupsAndKeepsRecentCompleteGroup() {
        List<Message> messages = new ArrayList<>(List.of(
                UserMessage.ofText("first"),
                AssistantMessage.toolCalls(List.of(new ToolCall("c1", "a", "{}"))),
                ToolResultMessage.ofText("c1", "a", "ok"),
                UserMessage.ofText("second"),
                AssistantMessage.text("answer"),
                UserMessage.ofText("third")));
        int original = TokenEstimator.estimateRequest("sys", messages, List.of());
        CompressionPolicy policy = new CompressionPolicy((int) Math.floor(original * 0.8), 1.0, 10);

        ContextCompressor.Result result = ContextCompressor.compress(messages, "sys", List.of(), policy);

        assertTrue(result.compacted());
        assertEquals(5, result.droppedMessages());
        assertEquals(2, result.messages().size());
        SystemMessage marker = assertInstanceOf(SystemMessage.class, result.messages().get(0));
        assertTrue(marker.content().contains("Conversation compacted"));
        UserMessage kept = assertInstanceOf(UserMessage.class, result.messages().get(1));
        assertEquals("third", ((io.github.tenon.core.model.TextPart) kept.content().getFirst()).text());
        assertTrue(result.newTokens() < result.originalTokens());
    }
}
