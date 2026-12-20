package io.github.tenon.core.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.UserMessage;
import org.junit.jupiter.api.Test;

class ConversationRepairTest {

    private static String text(ToolResultMessage message) {
        return message.content().stream()
                .filter(TextPart.class::isInstance)
                .map(part -> ((TextPart) part).text())
                .reduce("", String::concat);
    }

    @Test
    void insertsSyntheticResultsForMissingToolCallsBeforeNextMessage() {
        List<Message> messages = new ArrayList<>(List.of(
                UserMessage.ofText("run"),
                AssistantMessage.toolCalls(List.of(
                        new ToolCall("c1", "a", "{}"), new ToolCall("c2", "b", "{}"))),
                ToolResultMessage.ofText("c1", "a", "ok"),
                UserMessage.ofText("next")));

        int inserted = ConversationRepair.repair(messages);

        assertEquals(1, inserted);
        assertEquals(5, messages.size());
        ToolResultMessage synthetic = assertInstanceOf(ToolResultMessage.class, messages.get(3));
        assertEquals("c2", synthetic.toolCallId());
        assertEquals("b", synthetic.toolName());
        assertTrue(synthetic.isError());
        assertEquals(ConversationRepair.INTERRUPTED_RESULT, text(synthetic));
        UserMessage next = assertInstanceOf(UserMessage.class, messages.get(4));
        assertEquals(new TextPart("next"), next.content().getFirst());
    }

    @Test
    void insertsAllMissingResultsWhenNoToolResultsExist() {
        List<Message> messages = new ArrayList<>(List.of(
                UserMessage.ofText("run"),
                AssistantMessage.toolCalls(List.of(
                        new ToolCall("c1", "a", "{}"), new ToolCall("c2", "b", "{}"))),
                UserMessage.ofText("next")));

        int inserted = ConversationRepair.repair(messages);

        assertEquals(2, inserted);
        assertEquals(5, messages.size());
        assertEquals("c1", ((ToolResultMessage) messages.get(2)).toolCallId());
        assertEquals("c2", ((ToolResultMessage) messages.get(3)).toolCallId());
        assertInstanceOf(UserMessage.class, messages.get(4));
    }

    @Test
    void doesNothingWhenAllToolCallsHaveResultsAndIsIdempotent() {
        List<Message> messages = new ArrayList<>(List.of(
                UserMessage.ofText("run"),
                AssistantMessage.toolCalls(List.of(new ToolCall("c1", "a", "{}"))),
                ToolResultMessage.ofText("c1", "a", "ok"),
                AssistantMessage.text("done")));

        assertEquals(0, ConversationRepair.repair(messages));
        assertEquals(4, messages.size());

        List<Message> broken = new ArrayList<>(List.of(
                UserMessage.ofText("run"),
                AssistantMessage.toolCalls(List.of(new ToolCall("c1", "a", "{}")))));
        assertEquals(1, ConversationRepair.repair(broken));
        assertEquals(0, ConversationRepair.repair(broken));
        assertEquals(3, broken.size());
    }
}
