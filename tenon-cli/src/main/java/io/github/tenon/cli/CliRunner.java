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

import io.github.tenon.core.agent.AgentConfig;
import io.github.tenon.core.agent.AgentEnvironment;
import io.github.tenon.core.agent.AgentLoop;
import io.github.tenon.core.agent.AgentResult;
import io.github.tenon.core.agent.BaseSystemPrompt;
import io.github.tenon.core.agent.LoopState;
import io.github.tenon.core.agent.SystemPromptBuilder;
import io.github.tenon.core.permission.PermissionManager;
import io.github.tenon.core.permission.PermissionReply;
import io.github.tenon.core.permission.PermissionRequest;
import io.github.tenon.core.provider.LanguageModel;
import io.github.tenon.core.provider.ModelException;
import io.github.tenon.core.provider.ModelResolver;
import io.github.tenon.core.tool.AskUserHandler;
import io.github.tenon.core.tool.AskUserOption;
import io.github.tenon.core.tools.BuiltinTools;
import io.github.tenon.cli.tui.JlineTuiTerminal;
import io.github.tenon.cli.tui.TuiApp;
import io.github.tenon.cli.tui.TuiTerminal;

import org.springframework.stereotype.Component;

@Component
public class CliRunner {

    @FunctionalInterface
    interface ModelFactory {
        ModelBinding create(CliArgs args);
    }

    record ModelBinding(LanguageModel model, String displayName) {}

    private final InputStream in;
    private final PrintStream out;
    private final PrintStream err;
    private final Path workingDirectory;
    private final ModelFactory modelFactory;

    public CliRunner() {
        this(
                System.in,
                System.out,
                System.err,
                Path.of("").toAbsolutePath().normalize(),
                CliRunner::resolveModel);
    }

    CliRunner(
            InputStream in,
            PrintStream out,
            PrintStream err,
            Path workingDirectory,
            ModelFactory modelFactory) {
        this.in = in;
        this.out = out;
        this.err = err;
        this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
        this.modelFactory = modelFactory;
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
        if (parsed.continueSession() || parsed.resume() != null) {
            err.println("tenon: session resume is not available yet");
            return 2;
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

    private int runPrint(CliArgs parsed) {
        ModelBinding binding;
        try {
            binding = modelFactory.create(parsed);
        } catch (RuntimeException e) {
            err.println("tenon: " + message(e));
            return 1;
        }
        BufferedReader reader = newReader();
        AgentLoop loop = newLoop(parsed, binding, reader);
        LoopState state = newState(parsed);
        StreamPrinter printer = new StreamPrinter(out, err);
        String prompt = String.join(" ", parsed.positional());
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
        ModelBinding binding;
        try {
            binding = modelFactory.create(parsed);
        } catch (RuntimeException e) {
            err.println("tenon: " + message(e));
            return 1;
        }
        if (!parsed.plain() && in == System.in && out == System.out) {
            TuiTerminal tuiTerminal = null;
            try {
                tuiTerminal = JlineTuiTerminal.openIfInteractive();
            } catch (IOException | RuntimeException ignored) {
                tuiTerminal = null;
            }
            if (tuiTerminal != null) {
                TuiApp app = new TuiApp(
                        tuiTerminal,
                        binding.model(),
                        binding.displayName(),
                        workingDirectory,
                        configFor(parsed),
                        parsed.trust(),
                        parsed.plan());
                return app.run();
            }
        }
        BufferedReader reader = newReader();
        AgentLoop loop = newLoop(parsed, binding, reader);
        LoopState state = newState(parsed);
        out.println("Tenon " + io.github.tenon.core.TenonVersion.VERSION
                + " | model: " + binding.displayName()
                + (parsed.plan() ? " | plan mode" : ""));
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
                if (!handleSlashCommand(input, state)) {
                    break;
                }
                continue;
            }
            try {
                loop.run(input, state, printer::onEvent);
                printer.finishTurn();
            } catch (ModelException e) {
                printer.finishTurn();
                err.println("tenon: " + describe(e));
            } catch (RuntimeException e) {
                printer.finishTurn();
                err.println("tenon: " + message(e));
            }
        }
        return 0;
    }

    private boolean handleSlashCommand(String input, LoopState state) {
        String name = input.split("\\s+", 2)[0];
        switch (name) {
            case "/exit", "/quit" -> {
                return false;
            }
            case "/help" -> out.println("Commands: /help  /clear  /exit");
            case "/clear" -> {
                state.clear();
                out.println("Conversation cleared.");
            }
            default -> err.println("tenon: unknown command: " + name + " (type /help)");
        }
        return true;
    }

    private AgentConfig configFor(CliArgs parsed) {
        AgentConfig config = AgentConfig.defaults();
        if (parsed.maxTurns() != null) {
            config = config.withMaxTurns(parsed.maxTurns());
        }
        return config;
    }

    private AgentLoop newLoop(CliArgs parsed, ModelBinding binding, BufferedReader reader) {
        AgentConfig config = configFor(parsed);
        PermissionManager permissions = new PermissionManager(
                workingDirectory, request -> promptPermission(request, reader), parsed.trust());
        AskUserHandler askUser = (question, options) -> promptAskUser(question, options, reader);
        AgentEnvironment environment = new AgentEnvironment(workingDirectory, permissions, askUser);
        return new AgentLoop(binding.model(), BuiltinTools.registry(), config, environment);
    }

    private LoopState newState(CliArgs parsed) {
        LoopState state = new LoopState(SystemPromptBuilder.staticPrompt(BaseSystemPrompt.render(workingDirectory)));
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
                  -c, --continue          Resume latest session (not available yet)
                      --resume <session>  Resume a specific session (not available yet)""");
    }
}
