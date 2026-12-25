package io.github.tenon.core.session;

import java.util.List;

import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.Usage;

public interface ConversationJournal {

    ConversationJournal NONE = new ConversationJournal() {};

    default void onMessage(Message message) {}

    default void onCompaction(List<Message> messages, int beforeTokens, int afterTokens, int droppedMessages) {}

    default void onUsage(Usage usage) {}

    default void onClear() {}
}
