package io.github.tenon.core.agent;

import java.util.ArrayList;
import java.util.List;

import io.github.tenon.core.model.ContentPart;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.SystemMessage;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolDefinition;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.UserMessage;

public final class ContextCompressor {

    public record Result(
            List<Message> messages,
            int originalTokens,
            int newTokens,
            int droppedMessages,
            int prunedToolResults,
            boolean compacted) {}

    private ContextCompressor() {}

    public static Result compress(
            List<Message> messages, String systemPrompt, List<ToolDefinition> tools, CompressionPolicy policy) {
        int threshold = policy.thresholdTokens();
        int originalTokens = TokenEstimator.estimateRequest(systemPrompt, messages, tools);
        if (originalTokens <= threshold) {
            return new Result(List.copyOf(messages), originalTokens, originalTokens, 0, 0, false);
        }
        return compressInternal(messages, systemPrompt, tools, policy, originalTokens, false);
    }

    public static Result forceCompress(
            List<Message> messages, String systemPrompt, List<ToolDefinition> tools, CompressionPolicy policy) {
        int originalTokens = TokenEstimator.estimateRequest(systemPrompt, messages, tools);
        return compressInternal(messages, systemPrompt, tools, policy, originalTokens, true);
    }

    private static Result compressInternal(
            List<Message> messages,
            String systemPrompt,
            List<ToolDefinition> tools,
            CompressionPolicy policy,
            int originalTokens,
            boolean force) {
        int threshold = policy.thresholdTokens();
        List<Message> working = new ArrayList<>(messages);
        int pruned = pruneOldToolResults(working, policy.keepRecentTokens());

        int currentTokens = TokenEstimator.estimateRequest(systemPrompt, working, tools);
        int dropped = 0;
        if (force || currentTokens > threshold) {
            List<int[]> groups = groupRanges(working);
            int keepFromGroup = groups.size();
            int budget = 0;
            for (int group = groups.size() - 1; group >= 0; group--) {
                int groupTokens = 0;
                for (int i = groups.get(group)[0]; i < groups.get(group)[1]; i++) {
                    groupTokens += TokenEstimator.estimate(working.get(i));
                }
                if (keepFromGroup < groups.size() && budget + groupTokens > policy.keepRecentTokens()) {
                    break;
                }
                budget += groupTokens;
                keepFromGroup = group;
            }
            if (keepFromGroup > 0 && keepFromGroup < groups.size()) {
                int cut = groups.get(keepFromGroup)[0];
                dropped = cut;
                List<Message> compacted = new ArrayList<>();
                compacted.add(new SystemMessage(
                        "[Conversation compacted: " + dropped + " earlier messages were omitted to save context]"));
                compacted.addAll(working.subList(cut, working.size()));
                working = compacted;
            }
        }

        int newTokens = TokenEstimator.estimateRequest(systemPrompt, working, tools);
        boolean compacted = dropped > 0 || pruned > 0;
        return new Result(List.copyOf(working), originalTokens, newTokens, dropped, pruned, compacted);
    }

    private static int pruneOldToolResults(List<Message> messages, int keepRecentTokens) {
        int recentStart = messages.size();
        int budget = 0;
        for (int i = messages.size() - 1; i >= 0; i--) {
            int tokens = TokenEstimator.estimate(messages.get(i));
            if (recentStart < messages.size() && budget + tokens > keepRecentTokens) {
                break;
            }
            budget += tokens;
            recentStart = i;
        }
        int pruned = 0;
        for (int i = 0; i < recentStart; i++) {
            if (messages.get(i) instanceof ToolResultMessage result) {
                String placeholder = "[Tool result omitted to save context: " + result.toolName() + "]";
                List<ContentPart> placeholderContent = List.of(new TextPart(placeholder));
                if (!result.content().equals(placeholderContent)) {
                    messages.set(
                            i,
                            new ToolResultMessage(
                                    result.toolCallId(), result.toolName(), placeholderContent, result.isError()));
                    pruned++;
                }
            }
        }
        return pruned;
    }

    private static List<int[]> groupRanges(List<Message> messages) {
        List<int[]> ranges = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < messages.size(); i++) {
            if (i > start && messages.get(i) instanceof UserMessage) {
                ranges.add(new int[] {start, i});
                start = i;
            }
        }
        if (start < messages.size()) {
            ranges.add(new int[] {start, messages.size()});
        }
        return ranges;
    }
}
