package io.github.tenon.core.model;

public sealed interface Message
        permits SystemMessage, UserMessage, AssistantMessage, ToolResultMessage {}
