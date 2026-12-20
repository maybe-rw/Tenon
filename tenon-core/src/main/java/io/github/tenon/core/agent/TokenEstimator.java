package io.github.tenon.core.agent;

import java.util.List;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.ContentPart;
import io.github.tenon.core.model.ImagePart;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.SystemMessage;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolDefinition;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.UserMessage;

public final class TokenEstimator {

    private static final int MESSAGE_OVERHEAD = 4;
    private static final int IMAGE_TOKENS = 256;

    private TokenEstimator() {}

    public static int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int ascii = 0;
        int nonAscii = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) < 128) {
                ascii++;
            } else {
                nonAscii++;
            }
        }
        return (ascii + 3) / 4 + nonAscii;
    }

    public static int estimate(Message message) {
        int tokens = MESSAGE_OVERHEAD;
        switch (message) {
            case SystemMessage m -> tokens += estimate(m.content());
            case UserMessage m -> tokens += estimateParts(m.content());
            case AssistantMessage m -> {
                tokens += estimateParts(m.content());
                for (ToolCall call : m.toolCalls()) {
                    tokens += 4 + estimate(call.name()) + estimate(call.argumentsJson());
                }
            }
            case ToolResultMessage m -> tokens += estimate(m.toolName()) + estimateParts(m.content());
        }
        return tokens;
    }

    public static int estimateRequest(String systemPrompt, List<Message> messages, List<ToolDefinition> tools) {
        int tokens = estimate(systemPrompt);
        for (Message message : messages) {
            tokens += estimate(message);
        }
        for (ToolDefinition tool : tools) {
            tokens += 8 + estimate(tool.name()) + estimate(tool.description()) + estimate(String.valueOf(tool.parametersSchema()));
        }
        return tokens;
    }

    private static int estimateParts(List<ContentPart> parts) {
        int tokens = 0;
        for (ContentPart part : parts) {
            switch (part) {
                case TextPart text -> tokens += estimate(text.text());
                case ImagePart ignored -> tokens += IMAGE_TOKENS;
            }
        }
        return tokens;
    }
}
