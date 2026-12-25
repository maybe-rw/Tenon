package io.github.tenon.core.agent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import io.github.tenon.core.model.Message;
import io.github.tenon.core.tool.ToolSessionState;

public final class LoopState {

    private final List<Message> messages = new ArrayList<>();
    private final SystemPromptBuilder systemPrompt;
    private final ToolSessionState toolState = new ToolSessionState();

    public LoopState() {
        this(SystemPromptBuilder.staticPrompt(""));
    }

    public LoopState(String systemPrompt) {
        this(SystemPromptBuilder.staticPrompt(systemPrompt));
    }

    public LoopState(SystemPromptBuilder systemPrompt) {
        this(systemPrompt, List.of());
    }

    public LoopState(SystemPromptBuilder systemPrompt, List<Message> initialMessages) {
        this.systemPrompt = Objects.requireNonNull(systemPrompt, "systemPrompt");
        this.messages.addAll(Objects.requireNonNull(initialMessages, "initialMessages"));
    }

    public List<Message> messages() {
        return Collections.unmodifiableList(messages);
    }

    public SystemPromptBuilder systemPrompt() {
        return systemPrompt;
    }

    public ToolSessionState toolState() {
        return toolState;
    }

    public void clear() {
        messages.clear();
    }

    void append(Message message) {
        messages.add(message);
    }

    public void replaceMessages(List<Message> newMessages) {
        messages.clear();
        messages.addAll(newMessages);
    }

    List<Message> mutableMessages() {
        return messages;
    }
}
