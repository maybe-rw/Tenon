package io.github.tenon.core.tools;

import java.util.List;

import io.github.tenon.core.tool.Tool;
import io.github.tenon.core.tool.ToolRegistry;

public final class BuiltinTools {

    private BuiltinTools() {}

    public static List<Tool> all() {
        return List.of(
                new ReadFileTool(),
                new WriteFileTool(),
                new EditTool(),
                new GlobTool(),
                new GrepTool(),
                new ListDirTool(),
                new ShellTool(),
                new TodoWriteTool(),
                new EnterPlanModeTool(),
                new ExitPlanModeTool(),
                new AskUserTool());
    }

    public static ToolRegistry registry() {
        return new ToolRegistry(all());
    }
}
