package io.github.tenon.core.tool;

import java.util.List;

public final class ToolSessionState {

    private boolean planMode;
    private List<TodoItem> todos = List.of();

    public boolean planMode() {
        return planMode;
    }

    public void setPlanMode(boolean planMode) {
        this.planMode = planMode;
    }

    public List<TodoItem> todos() {
        return todos;
    }

    public void setTodos(List<TodoItem> todos) {
        this.todos = todos == null ? List.of() : List.copyOf(todos);
    }
}
