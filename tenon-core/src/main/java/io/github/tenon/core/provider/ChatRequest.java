package io.github.tenon.core.provider;

import java.util.List;

import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.ToolDefinition;

public record ChatRequest(
        String systemPrompt,
        List<Message> messages,
        List<ToolDefinition> tools,
        Integer maxOutputTokens,
        Double temperature) {

    public ChatRequest {
        messages = List.copyOf(messages);
        tools = tools == null ? List.of() : List.copyOf(tools);
    }

    public static ChatRequest of(String systemPrompt, List<Message> messages) {
        return new ChatRequest(systemPrompt, messages, List.of(), null, null);
    }

    public static ChatRequest of(String systemPrompt, Message message) {
        return of(systemPrompt, List.of(message));
    }
}
