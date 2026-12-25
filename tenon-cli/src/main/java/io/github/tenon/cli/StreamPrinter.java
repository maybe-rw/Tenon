package io.github.tenon.cli;

import java.io.PrintStream;

import io.github.tenon.core.agent.AgentEvent;
import io.github.tenon.core.tool.ToolResult;

final class StreamPrinter {

    private final PrintStream out;
    private final PrintStream err;
    private boolean wroteText;
    private char lastTextChar;
    private boolean wroteReasoning;

    StreamPrinter(PrintStream out, PrintStream err) {
        this.out = out;
        this.err = err;
    }

    void onEvent(AgentEvent event) {
        switch (event) {
            case AgentEvent.TextDelta delta -> {
                if (!delta.text().isEmpty()) {
                    out.print(delta.text());
                    out.flush();
                    wroteText = true;
                    lastTextChar = delta.text().charAt(delta.text().length() - 1);
                }
            }
            case AgentEvent.ReasoningDelta delta -> {
                if (!delta.text().isEmpty()) {
                    err.print(delta.text());
                    err.flush();
                    wroteReasoning = true;
                }
            }
            case AgentEvent.ToolStart start ->
                    err.println("[tool] " + start.toolName() + " " + abbreviate(start.argumentsJson(), 160));
            case AgentEvent.ToolEnd end -> {
                ToolResult result = end.result();
                err.println("[tool] " + end.toolName()
                        + (result.isError() ? " error: " : " ok: ")
                        + abbreviate(result.text(), 200));
            }
            case AgentEvent.Retry retry -> err.println(
                    "[retry] attempt " + retry.attempt() + " in " + retry.delayMillis() + "ms (" + retry.reason() + ")");
            case AgentEvent.Compacted compacted -> err.println("[context] compacted "
                    + compacted.beforeTokens() + " -> " + compacted.afterTokens() + " tokens, "
                    + compacted.droppedMessages() + " messages omitted");
            case AgentEvent.HookBlocked blocked ->
                    err.println("[hook] " + blocked.hook().key() + " blocked: " + blocked.message());
            case AgentEvent.TurnCompleted ignored -> {
                // finishTurn() handles trailing output
            }
        }
    }

    void finishTurn() {
        if (wroteReasoning) {
            err.println();
            wroteReasoning = false;
        }
        if (wroteText && lastTextChar != '\n') {
            out.println();
        }
        out.flush();
        err.flush();
        wroteText = false;
        lastTextChar = '\0';
    }

    static String abbreviate(String text, int max) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ').replace('\r', ' ').replaceAll("\\s+", " ").trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "...";
    }
}
