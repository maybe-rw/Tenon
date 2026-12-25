package io.github.tenon.cli;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import io.github.tenon.core.agent.CompressionPolicy;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.session.SessionMeta;

public final class SessionFormat {

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private SessionFormat() {}

    public static String usage(
            String sessionId,
            String modelDisplay,
            Usage usage,
            int contextTokens,
            int messageCount,
            CompressionPolicy compression,
            boolean planMode) {
        Usage total = usage == null ? Usage.ZERO : usage;
        return "Session: " + (sessionId == null || sessionId.isBlank() ? "(none)" : sessionId) + "\n"
                + "Model: " + modelDisplay + (planMode ? " (plan mode)" : "") + "\n"
                + "Messages: " + messageCount + "\n"
                + "Tokens: input " + total.inputTokens() + " · output " + total.outputTokens()
                + " · total " + total.totalTokens() + "\n"
                + "Cache: read " + total.cacheReadInputTokens() + " · write " + total.cacheWriteInputTokens() + "\n"
                + "Context: ~" + contextTokens + " / " + compression.contextWindowTokens()
                + " tokens (auto-compact at " + compression.thresholdTokens() + ")";
    }

    public static String sessions(List<SessionMeta> sessions) {
        if (sessions == null || sessions.isEmpty()) {
            return "No saved sessions.";
        }
        StringBuilder builder = new StringBuilder("Saved sessions (most recent first):");
        for (SessionMeta meta : sessions) {
            String title = meta.title() == null || meta.title().isBlank() ? "(untitled)" : meta.title();
            if (title.length() > 48) {
                title = title.substring(0, 48) + "...";
            }
            builder.append("\n  ")
                    .append(meta.id())
                    .append("  |  ")
                    .append(title)
                    .append("  |  ")
                    .append(TIME.format(meta.updatedAt()))
                    .append("  |  ")
                    .append(meta.messageCount())
                    .append(" msgs")
                    .append("  |  ")
                    .append(meta.model().isBlank() ? "-" : meta.model());
        }
        return builder.toString();
    }
}
