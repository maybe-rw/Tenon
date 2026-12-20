package io.github.tenon.core.tools;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class ShellCommands {

    private static final List<String> READ_ONLY_COMMANDS = List.of(
            "cd", "ls", "dir", "pwd", "cat", "head", "tail", "wc", "echo", "which", "where", "type", "file", "stat", "du",
            "df", "env", "printenv", "find", "tree", "sort", "uniq", "grep", "cut", "nl", "basename", "dirname", "realpath",
            "get-childitem", "get-location", "set-location", "push-location", "pop-location", "get-content", "get-item",
            "get-itemproperty", "get-date", "get-process", "get-service", "get-command", "get-help", "get-member",
            "get-variable", "get-alias", "get-psdrive", "get-module", "get-history", "get-ciminstance", "select-string",
            "select-object", "sort-object", "group-object", "where-object", "foreach-object", "measure-object",
            "compare-object", "tee-object", "format-table", "format-list", "format-wide", "format-custom", "out-string",
            "out-default", "out-host", "write-output", "write-host", "write-verbose", "write-debug", "write-information",
            "convertto-json", "convertfrom-json", "convertto-csv", "convertfrom-csv", "convertto-xml", "convertfrom-xml",
            "convertto-html", "resolve-path", "split-path", "join-path", "convert-path", "test-path");

    private static final Set<String> READ_ONLY_SET = Set.copyOf(READ_ONLY_COMMANDS);

    private static final List<String> READ_ONLY_GIT_SUBCOMMANDS =
            List.of("status", "log", "diff", "show", "remote", "tag", "reflog");

    private static final List<Pattern> DESTRUCTIVE_PATTERNS = List.of(
            Pattern.compile("\\brm\\s+(-[a-z]*f|-[a-z]*r|--force|--recursive)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\brm\\s+-rf\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bsudo\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bmkfs\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bdd\\s+if=", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(chmod|chown)\\s+.*/", Pattern.CASE_INSENSITIVE),
            Pattern.compile(">\\s*/dev/sd", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bformat\\s+[a-z]:", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bRemove-Item\\s+.*-(Recurse|Force)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bdel\\s+/[sS]", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\brmdir\\s+/[sS]", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bgit\\s+push\\s+.*--force\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bgit\\s+push\\s+-f\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bgit\\s+reset\\s+--hard\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bgit\\s+clean\\s+-[a-z]*f", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bgit\\s+checkout\\s+--\\s*\\.", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bgit\\s+rebase\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bgit\\s+filter-branch\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bgit\\s+reflog\\s+expire\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bgit\\s+gc\\s+--prune\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bcurl\\b.*\\|\\s*(ba)?sh\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bwget\\b.*\\|\\s*(ba)?sh\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bcurl\\b.*\\|\\s*python", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bwget\\b.*\\|\\s*python", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bshutdown\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\breboot\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\binit\\s+[06]\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bsystemctl\\s+(stop|disable|mask|halt|poweroff)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bkillall\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bpkill\\s+-9\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bStop-Computer\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bRestart-Computer\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bDROP\\s+(DATABASE|TABLE|SCHEMA)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bTRUNCATE\\s+TABLE\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bDELETE\\s+FROM\\s+\\S+\\s*;?\\s*$", Pattern.CASE_INSENSITIVE | Pattern.MULTILINE),
            Pattern.compile("\\bdocker\\s+(rm|rmi|system\\s+prune|volume\\s+rm)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bkubectl\\s+delete\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(npm|pnpm|yarn)\\s+publish\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bfdisk\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bparted\\b", Pattern.CASE_INSENSITIVE));

    private ShellCommands() {}

    public static List<String> split(String command) {
        List<String> parts = new ArrayList<>();
        if (command == null) {
            return parts;
        }
        StringBuilder current = new StringBuilder();
        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;
        int braceDepth = 0;
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            char next = i + 1 < command.length() ? command.charAt(i + 1) : '\0';
            char prev = i > 0 ? command.charAt(i - 1) : '\0';

            if (c == '\'' && !inDoubleQuote) {
                inSingleQuote = !inSingleQuote;
                current.append(c);
            } else if (c == '"' && !inSingleQuote) {
                inDoubleQuote = !inDoubleQuote;
                current.append(c);
            } else if (!inSingleQuote && !inDoubleQuote) {
                if (c == '{') {
                    braceDepth++;
                    current.append(c);
                } else if (c == '}' && braceDepth > 0) {
                    braceDepth--;
                    current.append(c);
                } else if (braceDepth > 0) {
                    current.append(c);
                } else if ((c == '|' && next == '|') || (c == '&' && next == '&')) {
                    parts.add(current.toString());
                    current.setLength(0);
                    i++;
                } else if (c == '|') {
                    parts.add(current.toString());
                    current.setLength(0);
                } else if (c == ';' || c == '\n' || c == '\r') {
                    parts.add(current.toString());
                    current.setLength(0);
                } else if (c == '&' && prev != '>' && next != '>') {
                    parts.add(current.toString());
                    current.setLength(0);
                } else {
                    current.append(c);
                }
            } else {
                current.append(c);
            }
        }
        if (!current.toString().trim().isEmpty()) {
            parts.add(current.toString());
        }
        List<String> result = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result;
    }

    public static boolean isDestructive(String command) {
        if (command == null || command.isBlank()) {
            return false;
        }
        for (Pattern pattern : DESTRUCTIVE_PATTERNS) {
            if (pattern.matcher(command).find()) {
                return true;
            }
        }
        return false;
    }

    public static boolean isReadOnly(String command) {
        if (command == null || command.isBlank()) {
            return false;
        }
        String trimmed = command.trim();
        if (containsUnsafeSyntax(trimmed)) {
            return false;
        }
        String[] tokens = trimmed.split("\\s+");
        String first = normalizeCommandName(tokens[0]);
        if ("git".equals(first)) {
            if (tokens.length < 2) {
                return false;
            }
            String sub = tokens[1].toLowerCase(Locale.ROOT);
            if (READ_ONLY_GIT_SUBCOMMANDS.contains(sub)) {
                return true;
            }
            if ("branch".equals(sub)) {
                String rest = trimmed.substring(trimmed.indexOf("branch") + "branch".length()).trim();
                return rest.isEmpty()
                        || rest.startsWith("--show-current")
                        || rest.startsWith("--list");
            }
            return false;
        }
        return READ_ONLY_SET.contains(first);
    }

    public static List<String> rulePrefixes(String command) {
        Set<String> prefixes = new LinkedHashSet<>();
        for (String sub : split(command)) {
            prefixes.add(extractPrefix(sub));
        }
        return List.copyOf(prefixes);
    }

    public static String extractPrefix(String subCommand) {
        String trimmed = subCommand.trim();
        String[] tokens = trimmed.split("\\s+");
        if (tokens.length == 0) {
            return "";
        }
        String first = tokens[0];
        String normalized = normalizeCommandName(first).toLowerCase(Locale.ROOT);
        if (("git".equals(normalized) || "npm".equals(normalized) || "pnpm".equals(normalized)
                        || "yarn".equals(normalized) || "docker".equals(normalized) || "kubectl".equals(normalized))
                && tokens.length >= 2
                && !tokens[1].startsWith("-")) {
            return first + " " + tokens[1];
        }
        return first;
    }

    public static boolean matchesRulePrefix(String subCommand, String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            return false;
        }
        String trimmed = subCommand.trim();
        return trimmed.equals(prefix) || trimmed.startsWith(prefix + " ");
    }

    private static String normalizeCommandName(String token) {
        String tokenValue = token;
        if (tokenValue.startsWith("&")) {
            tokenValue = tokenValue.substring(1);
        }
        int slash = Math.max(tokenValue.lastIndexOf('/'), tokenValue.lastIndexOf('\\'));
        if (slash >= 0) {
            tokenValue = tokenValue.substring(slash + 1);
        }
        String lower = tokenValue.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".exe")) {
            lower = lower.substring(0, lower.length() - 4);
        }
        return lower;
    }

    private static boolean containsUnsafeSyntax(String command) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            if (c == '\\' && !inSingle) {
                i++;
                continue;
            }
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
                continue;
            }
            if (c == '"' && !inSingle) {
                inDouble = !inDouble;
                continue;
            }
            if (inSingle) {
                continue;
            }
            if (c == '$' && i + 1 < command.length() && command.charAt(i + 1) == '(') {
                return true;
            }
            if (c == '`') {
                return true;
            }
            if ((c == '<' || c == '>') && i + 1 < command.length() && command.charAt(i + 1) == '(') {
                return true;
            }
            if (c == '|' || c == ';' || c == '\n' || c == '\r') {
                return true;
            }
            if (c == '&') {
                if (i > 0 && command.charAt(i - 1) == '>') {
                    continue;
                }
                if (i + 1 < command.length() && command.charAt(i + 1) == '>') {
                    continue;
                }
                return true;
            }
            if (c == '>') {
                if (i + 1 < command.length() && command.charAt(i + 1) == '&') {
                    continue;
                }
                String rest = command.substring(i + 1).trim();
                String target = rest.isEmpty() ? "" : rest.split("\\s+", 2)[0];
                String lowerTarget = target.toLowerCase(Locale.ROOT);
                if (target.startsWith("/dev/null") || lowerTarget.equals("$null") || lowerTarget.equals("nul")) {
                    continue;
                }
                return true;
            }
        }
        return false;
    }
}
