package io.github.tenon.cli.tui;

import java.util.ArrayList;
import java.util.List;

import org.commonmark.node.BlockQuote;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.Emphasis;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.ListItem;
import org.commonmark.node.Node;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.node.Text;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.Parser;

public final class MarkdownRenderer {

    private final Parser parser = Parser.builder().build();

    public List<StyledText> render(String markdown) {
        Node document = parser.parse(markdown == null ? "" : markdown);
        List<StyledText> lines = new ArrayList<>();
        renderChildrenBlocks(document, lines, 0);
        while (!lines.isEmpty() && lines.getLast().width() == 0) {
            lines.removeLast();
        }
        return lines.isEmpty() ? List.of(StyledText.empty()) : lines;
    }

    private void renderChildrenBlocks(Node parent, List<StyledText> lines, int indent) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNext()) {
            renderBlock(child, lines, indent);
        }
    }

    private void renderBlock(Node node, List<StyledText> lines, int indent) {
        if (node instanceof Heading heading) {
            StyledText content = inlineChildren(heading, Theme.HEADING);
            lines.add(indent(indent, StyledText.concat(content)));
            lines.add(StyledText.empty());
        } else if (node instanceof Paragraph paragraph) {
            appendInlineLines(inlineChildren(paragraph, Style.NONE), lines, indent);
            lines.add(StyledText.empty());
        } else if (node instanceof FencedCodeBlock codeBlock) {
            String language = codeBlock.getInfo() == null ? "" : codeBlock.getInfo().trim();
            appendCode(codeBlock.getLiteral(), language, lines, indent);
        } else if (node instanceof IndentedCodeBlock codeBlock) {
            appendCode(codeBlock.getLiteral(), "", lines, indent);
        } else if (node instanceof BulletList list) {
            renderListItems(list, lines, indent, null);
        } else if (node instanceof OrderedList list) {
            renderListItems(list, lines, indent, list.getMarkerStartNumber() == null ? 1 : list.getMarkerStartNumber());
        } else if (node instanceof BlockQuote quote) {
            List<StyledText> inner = new ArrayList<>();
            renderChildrenBlocks(quote, inner, 0);
            for (StyledText line : inner) {
                if (line.width() == 0) {
                    continue;
                }
                lines.add(indent(indent, StyledText.concat(StyledText.of("│ ", Theme.QUOTE), restyle(line, Theme.QUOTE))));
            }
            if (!lines.isEmpty()) {
                lines.add(StyledText.empty());
            }
        } else if (node instanceof ThematicBreak) {
            lines.add(indent(indent, StyledText.of("────────", Theme.BORDER)));
            lines.add(StyledText.empty());
        } else if (node instanceof HtmlBlock html) {
            for (String line : html.getLiteral().split("\n", -1)) {
                if (!line.isBlank()) {
                    lines.add(indent(indent, StyledText.of(line, Theme.SYSTEM)));
                }
            }
            lines.add(StyledText.empty());
        } else {
            renderChildrenBlocks(node, lines, indent);
        }
    }

    private void renderListItems(Node list, List<StyledText> lines, int indent, Integer startNumber) {
        int number = startNumber == null ? 0 : startNumber;
        for (Node item = list.getFirstChild(); item != null; item = item.getNext()) {
            if (!(item instanceof ListItem listItem)) {
                continue;
            }
            String marker = startNumber == null ? "• " : (number++) + ". ";
            boolean firstBlock = true;
            for (Node child = listItem.getFirstChild(); child != null; child = child.getNext()) {
                if (child instanceof Paragraph paragraph) {
                    StyledText content = inlineChildren(paragraph, Style.NONE);
                    List<StyledText> wrapped = splitInlineLines(content);
                    boolean firstLine = true;
                    for (StyledText line : wrapped) {
                        String prefix = firstBlock && firstLine ? marker : "  ";
                        lines.add(indent(indent, StyledText.concat(StyledText.of(prefix), line)));
                        firstLine = false;
                    }
                    firstBlock = false;
                } else {
                    renderBlock(child, lines, indent + 2);
                    firstBlock = false;
                }
            }
            if (startNumber == null && firstBlock) {
                lines.add(indent(indent, StyledText.of(marker)));
            }
        }
        lines.add(StyledText.empty());
    }

    private void appendCode(String literal, String language, List<StyledText> lines, int indent) {
        String content = literal.endsWith("\n") ? literal.substring(0, literal.length() - 1) : literal;
        List<StyledText> highlighted = SyntaxHighlighter.highlight(content, language);
        for (StyledText line : highlighted) {
            lines.add(indent(indent, StyledText.concat(StyledText.of("  ", Theme.CODE_COMMENT), line)));
        }
        lines.add(StyledText.empty());
    }

    private List<StyledText> splitInlineLines(StyledText text) {
        List<StyledText> lines = new ArrayList<>();
        List<StyledText.Span> current = new ArrayList<>();
        for (StyledText.Span span : text.spans()) {
            StringBuilder buffer = new StringBuilder();
            for (int i = 0; i < span.text().length(); i++) {
                char c = span.text().charAt(i);
                if (c == '\n') {
                    if (!buffer.isEmpty()) {
                        current.add(new StyledText.Span(buffer.toString(), span.style()));
                        buffer.setLength(0);
                    }
                    lines.add(new StyledText(current));
                    current.clear();
                } else {
                    buffer.append(c);
                }
            }
            if (!buffer.isEmpty()) {
                current.add(new StyledText.Span(buffer.toString(), span.style()));
            }
        }
        if (!current.isEmpty() || lines.isEmpty()) {
            lines.add(new StyledText(current));
        }
        return lines;
    }

    private void appendInlineLines(StyledText text, List<StyledText> lines, int indent) {
        for (StyledText line : splitInlineLines(text)) {
            lines.add(indent(indent, line));
        }
    }

    private StyledText inlineChildren(Node parent, Style base) {
        List<StyledText.Span> spans = new ArrayList<>();
        for (Node child = parent.getFirstChild(); child != null; child = child.getNext()) {
            collectInline(child, base, spans);
        }
        return new StyledText(spans);
    }

    private void collectInline(Node node, Style base, List<StyledText.Span> out) {
        if (node instanceof Text text) {
            append(out, text.getLiteral(), base);
        } else if (node instanceof Code code) {
            append(out, code.getLiteral(), base.withForeground(45));
        } else if (node instanceof Emphasis emphasis) {
            Style style = base.italic();
            for (Node child = emphasis.getFirstChild(); child != null; child = child.getNext()) {
                collectInline(child, style, out);
            }
        } else if (node instanceof StrongEmphasis strong) {
            Style style = base.bold();
            for (Node child = strong.getFirstChild(); child != null; child = child.getNext()) {
                collectInline(child, style, out);
            }
        } else if (node instanceof Link link) {
            Style style = base.underline().withForeground(45);
            for (Node child = link.getFirstChild(); child != null; child = child.getNext()) {
                collectInline(child, style, out);
            }
            if (link.getDestination() != null && !link.getDestination().isBlank()) {
                append(out, " (" + link.getDestination() + ")", base.withForeground(45).underline());
            }
        } else if (node instanceof Image image) {
            for (Node child = image.getFirstChild(); child != null; child = child.getNext()) {
                collectInline(child, base.dim(), out);
            }
        } else if (node instanceof SoftLineBreak) {
            append(out, " ", base);
        } else if (node instanceof HardLineBreak) {
            append(out, "\n", base);
        } else if (node instanceof HtmlInline html) {
            append(out, html.getLiteral(), base.withForeground(244));
        } else {
            for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
                collectInline(child, base, out);
            }
        }
    }

    private static void append(List<StyledText.Span> spans, String text, Style style) {
        if (text == null || text.isEmpty()) {
            return;
        }
        if (!spans.isEmpty() && spans.getLast().style().equals(style)) {
            StyledText.Span last = spans.removeLast();
            spans.add(new StyledText.Span(last.text() + text, style));
        } else {
            spans.add(new StyledText.Span(text, style));
        }
    }

    private static StyledText indent(int indent, StyledText text) {
        if (indent <= 0) {
            return text;
        }
        return StyledText.concat(StyledText.space(indent), text);
    }

    private static StyledText restyle(StyledText text, Style style) {
        List<StyledText.Span> spans = new ArrayList<>();
        for (StyledText.Span span : text.spans()) {
            spans.add(new StyledText.Span(span.text(), style));
        }
        return new StyledText(spans);
    }
}
