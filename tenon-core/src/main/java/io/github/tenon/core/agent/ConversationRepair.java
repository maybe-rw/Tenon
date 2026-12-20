package io.github.tenon.core.agent;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolResultMessage;

public final class ConversationRepair {

    static final String INTERRUPTED_RESULT = "Tool call was interrupted before producing a result.";

    private ConversationRepair() {}

    public static int repair(List<Message> messages) {
        int inserted = 0;
        int index = 0;
        while (index < messages.size()) {
            if (!(messages.get(index) instanceof AssistantMessage assistant) || assistant.toolCalls().isEmpty()) {
                index++;
                continue;
            }
            Set<String> missing = new LinkedHashSet<>();
            for (ToolCall call : assistant.toolCalls()) {
                missing.add(call.id());
            }
            int cursor = index + 1;
            while (cursor < messages.size() && messages.get(cursor) instanceof ToolResultMessage result) {
                missing.remove(result.toolCallId());
                cursor++;
            }
            if (!missing.isEmpty()) {
                int insertAt = cursor;
                List<Message> synthetic = new ArrayList<>();
                for (ToolCall call : assistant.toolCalls()) {
                    if (missing.contains(call.id())) {
                        synthetic.add(ToolResultMessage.ofError(call.id(), call.name(), INTERRUPTED_RESULT));
                        inserted++;
                    }
                }
                messages.addAll(insertAt, synthetic);
                cursor += synthetic.size();
            }
            index = cursor;
        }
        return inserted;
    }
}
