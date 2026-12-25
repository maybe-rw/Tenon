package io.github.tenon.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import io.github.tenon.cli.tui.JlineTuiTerminal;
import io.github.tenon.cli.tui.TuiApp;
import io.github.tenon.cli.tui.TuiTerminal;
import io.github.tenon.core.agent.AgentConfig;
import io.github.tenon.core.agent.AgentEnvironment;
import io.github.tenon.core.agent.AgentLoop;
import io.github.tenon.core.agent.AgentResult;
import io.github.tenon.core.agent.ContextCompressor;
import io.github.tenon.core.agent.LoopState;
import io.github.tenon.core.agent.SystemPromptBuilder;
import io.github.tenon.core.agent.TokenEstimator;
import io.github.tenon.core.command.CommandRegistry;
import io.github.tenon.core.config.TenonPaths;
import io.github.tenon.core.context.ProjectContext;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.ToolDefinition;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.permission.PermissionManager;
import io.github.tenon.core.permission.PermissionReply;
import io.github.tenon.core.permission.PermissionRequest;
import io.github.tenon.core.provider.LanguageModel;
import io.github.tenon.core.provider.ModelException;
import io.github.tenon.core.provider.ModelResolver;
import io.github.tenon.core.session.SessionData;
import io.github.tenon.core.session.SessionMeta;
import io.github.tenon.core.session.SessionRecorder;
import io.github.tenon.core.session.SessionStore;
import io.github.tenon.core.skill.SkillRegistry;
import io.github.tenon.core.tool.AskUserHandler;
import io.github.tenon.core.tool.AskUserOption;

import org.springframework.stereotype.Component;

@Component
public class CliRunner {

    @FunctionalInterface
    interface ModelFactory {
        ModelBinding create(CliArgs args);
    }

    record ModelBinding(LanguageModel model, String displayName) {}

    private record SessionSetup(
            CliArgs args, SessionData restored, SessionRecorder recorder, ModelBinding binding) {}

    private static final class SetupException extends RuntimeException {
        SetupException(String message) {
            super(message);
        }
    }

    private static final class ReplSession {
        final LoopState loopState;
        final CliArgs args;
        final ModelBinding binding;
        final SessionRecorder recorder;
        final ProjectContext context;
        Usage usage;

        ReplSession(
                LoopState loopState,
                CliArgs args,
                ModelBinding binding,
                SessionRecorder recorder,
                ProjectContext context,
                Usage usage) {
            this.loopState = loopState;
            this.args = args;
            this.binding = binding;
            this.recorder = recorder;
            this.context = context;
            this.usage = usage;
        }
    }

    private record SlashResult(boolean exit, String prompt) {
        static SlashResult handled() {
            return new SlashResult(false, null);
        }

        static SlashResult exitNow() {
            return new SlashResult(true, null);
        }

        static SlashResult prompt(String prompt) {
            return new SlashResult(false, prompt);
        }
    }

    private final InputStream in;
    private final PrintStream out;
    private final PrintStream err;
    private final Path workingDirectory;
    private final ModelFactory modelFactory;
    private final Path userHome;

    public CliRunner() {
        this(
                System.in,
                System.out,
                System.err,
                Path.of("").toAbsolutePath().normalize(),
                CliRunner::resolveModel,
                TenonPaths.userHome());
    }

    CliRunner(
            InputStream in,
            PrintStream out,
            PrintStream err,
            Path workingDirectory,
            ModelFactory modelFactory) {
        this(in, out, err, workingDirectory, modelFactory, TenonPaths.userHome());
    }

    CliRunner(
            InputStream in,
            PrintStream out,
            PrintStream err,
            Path workingDirectory,
            ModelFactory modelFactory,
            Path userHome) {
        this.in = in;
        this.out = out;
        this.err = err;
        this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
        this.modelFactory = modelFactory;
        this.userHome = (userHome == null ? TenonPaths.userHome() : userHome).toAbsolutePath().normalize();
    }

    private static ModelBinding resolveModel(CliArgs args) {
        ModelResolver.ResolvedModel resolved = ModelResolver.resolve(args.model());
        return new ModelBinding(resolved.model(), resolved.provider().name() + ":" + resolved.rawModelId());
    }

    public int run(String[] args) {
        CliArgs parsed;
        try {
            parsed = CliArgs.parse(args);
        } catch (IllegalArgumentException e) {
            err.println("tenon: " + e.getMessage());
            printUsage(err);
            return 2;
        }
        if (parsed.help()) {
            printUsage(out);
            return 0;
        }
        if (parsed.version()) {
            out.println("tenon " + io.github.tenon.core.TenonVersion.VERSION);
            return 0;
        }
        if (parsed.smoke()) {
            return SmokeCheck.run(out) ? 0 : 1;
        }
        if (parsed.continueSession() && parsed.resume() != null) {
            err.println("tenon: use either --continue or --resume, not both");
            printUsage(err);
            return 2;
        }
        if (parsed.sessions()) {
            out.println(SessionFormat.sessions(new SessionStore(workingDirectory).list()));
            return 0;
        }
        if (parsed.print()) {
            if (parsed.positional().isEmpty()) {
                err.println("tenon: no prompt provided for --print");
                printUsage(err);
                return 2;
            }
            return runPrint(parsed);
        }
        if (!parsed.positional().isEmpty()) {
            err.println("tenon: unexpected arguments; use --print to pass a prompt");
            printUsage(err);
            return 2;
        }
        return runRepl(parsed);
    }

    private SessionSetup prepareSession(CliArgs parsed) {
        SessionStore store = new SessionStore(workingDirectory);
        SessionData restored = null;
        try {
            if (parsed.resume() != null) {
                restored = store.load(parsed.resume());
            } else if (parsed.continueSession()) {
                SessionMeta latest = store.latest()
                        .orElseThrow(() -> new IOException("no saved sessions to continue"));
                restored = store.load(latest.id());
            }
        } catch (IOException e) {
            throw new SetupException(e.getMessage() == null ? "failed to load session" : e.getMessage());
        }
        CliArgs effective = parsed;
        if (restored != null
                && parsed.model() == null
                && restored.meta().model() != null
                && !restored.meta().model().isBlank()) {
            effective = parsed.withModel(restored.meta().model());
        }
        ModelBinding binding;
        try {
            binding = modelFactory.create(effective);
        } catch (RuntimeException e) {
            throw new SetupException(message(e));
        }
        SessionRecorder recorder = restored != null
                ? store.recorderFor(restored.meta())
                : store.newRecorder(binding.displayName());
        return new SessionSetup(effective, restored, recorder, binding);
    }

    private int runPrint(CliArgs parsed) {
        SessionSetup setup;
        try {
            setup = prepareSession(parsed);
        } catch (SetupException e) {
            err.println("tenon: " + e.getMessage());
            return 1;
        }
        ProjectContext context = newContext(setup.recorder());
        BufferedReader reader = newReader();
        AgentLoop loop = newLoop(setup.args(), setup.binding(), reader, setup.recorder(), context);
        LoopState state = newState(setup.args(), setup.restored(), context);
        StreamPrinter printer = new StreamPrinter(out, err);
        String prompt = expandCustomCommand(String.join(" ", parsed.positional()), context);
        try {
            loop.run(prompt, state, printer::onEvent);
            printer.finishTurn();
            return 0;
        } catch (ModelException e) {
            printer.finishTurn();
            err.println("tenon: " + describe(e));
            return 1;
        } catch (RuntimeException e) {
            printer.finishTurn();
            err.println("tenon: " + message(e));
            return 1;
        }
    }

    private int runRepl(CliArgs parsed) {
        SessionSetup setup;
        try {
            setup = prepareSession(parsed);
        } catch (SetupException e) {
            err.println("tenon: " + e.getMessage());
            return 1;
        }
        ProjectContext context = newContext(setup.recorder());
        CliArgs effective = setup.args();
        if (!effective.plain() && in == System.in && out == System.out) {
            TuiTerminal tuiTerminal = null;
            try {
                tuiTerminal = JlineTuiTerminal.openIfInteractive();
            } catch (IOException | RuntimeException ignored) {
                tuiTerminal = null;
            }
            if (tuiTerminal != null) {
                TuiApp app = new TuiApp(
                        tuiTerminal,
                        setup.binding().model(),
                        setup.binding().displayName(),
                        workingDirectory,
                        configFor(effective),
                        effective.trust(),
                        effective.plan(),
                        setup.recorder(),
                        setup.restored(),
                        context);
                return app.run();
            }
        }
        BufferedReader reader = newReader();
        AgentLoop loop = newLoop(effective, setup.binding(), reader, setup.recorder(), context);
        LoopState state = newState(effective, setup.restored(), context);
        Usage restoredUsage = setup.restored() == null ? Usage.ZERO : setup.restored().usage();
        ReplSession session =
                new ReplSession(state, effective, setup.binding(), setup.recorder(), context, restoredUsage);
        out.println("Tenon " + io.github.tenon.core.TenonVersion.VERSION
                + " | model: " + setup.binding().displayName()
                + " | session: " + setup.recorder().sessionId()
                + (effective.plan() ? " | plan mode" : ""));
        if (setup.restored() != null) {
            out.println("Resumed session " + setup.restored().meta().id()
                    + " (" + setup.restored().messages().size() + " messages).");
        }
        out.println("Type /help for commands, /exit to quit.");
        StreamPrinter printer = new StreamPrinter(out, err);
        while (true) {
            out.print("> ");
            out.flush();
            String line = readLine(reader);
            if (line == null) {
                out.println();
                break;
            }
            String input = line.trim();
            if (input.isEmpty()) {
                continue;
            }
            if (input.startsWith("/")) {
                SlashResult result = handleSlashCommand(input, session);
                if (result.exit()) {
                    break;
                }
                if (result.prompt() != null) {
                    runPrompt(result.prompt(), loop, printer, session);
                }
                continue;
            }
            runPrompt(input, loop, printer, session);
        }
        return 0;
    }

    private void runPrompt(String input, AgentLoop loop, StreamPrinter printer, ReplSession session) {
        try {
            AgentResult result = loop.run(input, session.loopState, printer::onEvent);
            session.usage = session.usage.plus(result.usage());
            printer.finishTurn();
        } catch (ModelException e) {
            printer.finishTurn();
            err.println("tenon: " + describe(e));
        } catch (RuntimeException e) {
            printer.finishTurn();
            err.println("tenon: " + message(e));
        }
    }

    private SlashResult handleSlashCommand(String input, ReplSession session) {
        String[] parts = input.split("\\s+", 2);
        String name = parts[0];
        String args = parts.length > 1 ? parts[1].trim() : "";
        LoopState state = session.loopState;
        ProjectContext context = session.context;
        switch (name) {
            case "/exit", "/quit" -> {
                return SlashResult.exitNow();
            }
            case "/help" -> {
                out.println("Commands: /help  /clear  /compact  /usage  /sessions  /exit");
                out.println("Extended: /skills  /skill <name>  /commands  /refresh");
                if (!context.commands().all().isEmpty()) {
                    out.println(ContextFormat.commands(context.commands().all()));
                }
            }
            case "/clear" -> {
                state.clear();
                session.recorder.onClear();
                session.usage = Usage.ZERO;
                out.println("Conversation cleared.");
            }
            case "/compact" -> {
                AgentConfig config = configFor(session.args);
                List<ToolDefinition> defs = toolDefinitions(state, context);
                ContextCompressor.Result result = ContextCompressor.forceCompress(
                        state.messages(), state.systemPrompt().render(), defs, config.compression());
                if (result.compacted()) {
                    state.replaceMessages(result.messages());
                    session.recorder.onCompaction(
                            result.messages(), result.originalTokens(), result.newTokens(), result.droppedMessages());
                    out.println("Compacted conversation: " + result.originalTokens() + " -> " + result.newTokens()
                            + " tokens (" + result.droppedMessages() + " messages omitted, "
                            + result.prunedToolResults() + " tool results pruned).");
                } else {
                    out.println("Nothing to compact (" + result.originalTokens() + " tokens, "
                            + state.messages().size() + " messages).");
                }
            }
            case "/usage" -> {
                AgentConfig config = configFor(session.args);
                List<ToolDefinition> defs = toolDefinitions(state, context);
                int contextTokens = TokenEstimator.estimateRequest(
                        state.systemPrompt().render(), state.messages(), defs);
                out.println(SessionFormat.usage(
                        session.recorder.sessionId(),
                        session.binding.displayName(),
                        session.usage,
                        contextTokens,
                        state.messages().size(),
                        config.compression(),
                        state.toolState().planMode()));
            }
            case "/sessions" -> out.println(SessionFormat.sessions(new SessionStore(workingDirectory).list()));
            case "/skills" -> out.println(ContextFormat.skills(context.skills().all()));
            case "/skill" -> {
                if (args.isEmpty() || args.equals("list")) {
                    out.println(ContextFormat.skills(context.skills().all()));
                } else if (args.equals("refresh")) {
                    context.skills().reload();
                    state.systemPrompt().invalidate();
                    out.println("Skills reloaded (" + context.skills().all().size() + " available).");
                } else {
                    Optional<SkillRegistry.Skill> skill = context.skills().find(args);
                    if (skill.isEmpty()) {
                        err.println("tenon: unknown skill: " + args);
                    } else {
                        return SlashResult.prompt(ContextFormat.skillPrompt(skill.get()));
                    }
                }
            }
            case "/commands" -> out.println(ContextFormat.commands(context.commands().all()));
            case "/refresh" -> {
                context.reload();
                state.systemPrompt().invalidate();
                out.println("Context reloaded.");
            }
            default -> {
                String commandName = name.startsWith("/") ? name.substring(1) : name;
                Optional<String> expanded = context.commands().expand(commandName, args);
                if (expanded.isPresent()) {
                    return SlashResult.prompt(expanded.get());
                }
                err.println("tenon: unknown command: " + name + " (type /help)");
            }
        }
        return SlashResult.handled();
    }

    private static List<ToolDefinition> toolDefinitions(LoopState state, ProjectContext context) {
        return context.toolRegistry()
                .definitions(tool -> !state.toolState().planMode() || !tool.writeTool());
    }

    private ProjectContext newContext(SessionRecorder recorder) {
        ProjectContext context = new ProjectContext(workingDirectory, userHome);
        context.setSessionId(recorder.sessionId());
        return context;
    }

    private static String expandCustomCommand(String prompt, ProjectContext context) {
        if (prompt == null || !prompt.startsWith("/") || prompt.startsWith("//")) {
            return prompt;
        }
        String trimmed = prompt.substring(1);
        int space = trimmed.indexOf(' ');
        String name = space < 0 ? trimmed : trimmed.substring(0, space);
        if (name.isEmpty() || CommandRegistry.isBuiltin(name)) {
            return prompt;
        }
        String args = space < 0 ? "" : trimmed.substring(space + 1).trim();
        return context.commands().expand(name, args).orElse(prompt);
    }

    private AgentConfig configFor(CliArgs parsed) {
        AgentConfig config = AgentConfig.defaults();
        if (parsed.maxTurns() != null) {
            config = config.withMaxTurns(parsed.maxTurns());
        }
        return config;
    }

    private AgentLoop newLoop(
            CliArgs parsed,
            ModelBinding binding,
            BufferedReader reader,
            SessionRecorder recorder,
            ProjectContext context) {
        AgentConfig config = configFor(parsed);
        PermissionManager permissions = new PermissionManager(
                workingDirectory, request -> promptPermission(request, reader), parsed.trust());
        AskUserHandler askUser = (question, options) -> promptAskUser(question, options, reader);
        AgentEnvironment environment =
                new AgentEnvironment(workingDirectory, permissions, askUser, context.hooks());
        return new AgentLoop(binding.model(), context.toolRegistry(), config, environment, recorder);
    }

    private LoopState newState(CliArgs parsed, SessionData restored, ProjectContext context) {
        List<Message> initial = restored == null ? List.of() : restored.messages();
        LoopState state = new LoopState(new SystemPromptBuilder(context::systemPrompt), initial);
        if (parsed.plan()) {
            state.toolState().setPlanMode(true);
        }
        return state;
    }

    private PermissionReply promptPermission(PermissionRequest request, BufferedReader reader) {
        err.println();
        err.println("Permission required for " + request.toolName() + " "
                + StreamPrinter.abbreviate(request.argumentsJson(), 200));
        err.print("Allow? [y]es / [a]lways / [n]o: ");
        err.flush();
        String line = readLine(reader);
        if (line == null) {
            return PermissionReply.deny("no interactive input");
        }
        String answer = line.trim().toLowerCase(Locale.ROOT);
        return switch (answer) {
            case "y", "yes" -> PermissionReply.allow();
            case "a", "always" -> PermissionReply.alwaysAllow();
            case "", "n", "no" -> PermissionReply.deny();
            default -> PermissionReply.deny("unrecognized answer: " + line.trim());
        };
    }

    private String promptAskUser(String question, List<AskUserOption> options, BufferedReader reader) {
        err.println();
        err.println("? " + question);
        for (int i = 0; i < options.size(); i++) {
            AskUserOption option = options.get(i);
            err.println("  [" + (i + 1) + "] " + option.label()
                    + (option.description().isBlank() ? "" : " - " + option.description()));
        }
        err.print("Choose [1-" + options.size() + "]: ");
        err.flush();
        String line = readLine(reader);
        if (line == null) {
            return "";
        }
        String trimmed = line.trim();
        try {
            int index = Integer.parseInt(trimmed);
            if (index >= 1 && index <= options.size()) {
                return options.get(index - 1).label();
            }
        } catch (NumberFormatException ignored) {
            // fall through to label matching
        }
        for (AskUserOption option : options) {
            if (option.label().equalsIgnoreCase(trimmed)) {
                return option.label();
            }
        }
        return trimmed;
    }

    private BufferedReader newReader() {
        return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    private static String readLine(BufferedReader reader) {
        try {
            return reader.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    private static String describe(ModelException e) {
        String detail = e.getMessage() == null ? "model request failed" : e.getMessage();
        return e.code() + ": " + detail;
    }

    private static String message(RuntimeException e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private void printUsage(PrintStream stream) {
        stream.println("""
                Usage: tenon [options]
                       tenon --print [options] <prompt>

                Options:
                  -h, --help              Show this help message
                  -v, --version           Show version
                      --smoke             Run native runtime smoke checks (developers)
                  -p, --print             Run one prompt non-interactively and exit
                  -m, --model <spec>      Model as <provider>:<model> or provider name
                      --plan              Start in plan mode (read-only exploration)
                      --trust             Auto-approve ask-level tools except destructive commands
                      --plain             Use the simple line REPL instead of the full-screen TUI
                      --max-turns <n>     Maximum model rounds per message
                      --name <name>       Session name (reserved for peers)
                  -c, --continue          Resume the most recent session
                      --resume <session>  Resume a session by id or unique prefix
                      --sessions          List saved sessions and exit

                Commands (interactive): /help  /clear  /compact  /usage  /sessions  /model  /exit
                                         /skills  /skill <name>  /commands  /refresh""");
    }
}
