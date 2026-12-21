package io.github.tenon.cli.tui;

public final class Theme {

    public static final Style HEADER = Style.bg(24).withForeground(255).bold();
    public static final Style FOOTER = Style.fg(244);
    public static final Style USER = Style.fg(45).bold();
    public static final Style ASSISTANT = Style.fg(252);
    public static final Style REASONING = Style.fg(244).italic();
    public static final Style SYSTEM = Style.fg(244);
    public static final Style ERROR = Style.fg(203).bold();
    public static final Style TOOL_RUNNING = Style.fg(214);
    public static final Style TOOL_OK = Style.fg(114);
    public static final Style TOOL_ERROR = Style.fg(203);
    public static final Style BORDER = Style.fg(240);
    public static final Style BORDER_ACTIVE = Style.fg(39);
    public static final Style INPUT = Style.fg(252);
    public static final Style DIALOG_BORDER = Style.fg(214);
    public static final Style DIALOG_TITLE = Style.fg(214).bold();
    public static final Style DIALOG_OPTION = Style.fg(252);
    public static final Style HEADING = Style.fg(141).bold();
    public static final Style BOLD = Style.fg(255).bold();
    public static final Style ITALIC = Style.NONE.italic();
    public static final Style INLINE_CODE = Style.fg(45);
    public static final Style LINK = Style.fg(45).underline();
    public static final Style QUOTE = Style.fg(244).italic();
    public static final Style CODE_DEFAULT = Style.fg(252);
    public static final Style CODE_KEYWORD = Style.fg(141).bold();
    public static final Style CODE_STRING = Style.fg(114);
    public static final Style CODE_COMMENT = Style.fg(244).italic();
    public static final Style CODE_NUMBER = Style.fg(214);
    public static final Style DIFF_ADD = Style.fg(114);
    public static final Style DIFF_DEL = Style.fg(203);
    public static final Style DIFF_HUNK = Style.fg(45).bold();
    public static final Style SPINNER = Style.fg(45).bold();

    private Theme() {}
}
