package io.github.tenon.core.tool;

import java.util.List;

@FunctionalInterface
public interface AskUserHandler {

    String ask(String question, List<AskUserOption> options);
}
