package io.github.tenon.core.tool;

public record TodoItem(String content, String activeForm, String status) {

    public TodoItem {
        content = content == null ? "" : content;
        activeForm = activeForm == null ? "" : activeForm;
        status = status == null ? "pending" : status;
    }
}
