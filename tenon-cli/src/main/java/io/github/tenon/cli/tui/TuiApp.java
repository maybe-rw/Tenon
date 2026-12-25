package io.github.tenon.cli.tui;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.tenon.cli.ContextFormat;
import io.github.tenon.cli.SessionFormat;
import io.github.tenon.core.TenonVersion;
import io.github.tenon.core.agent.AgentConfig;
import io.github.tenon.core.agent.AgentEnvironment;
import io.github.tenon.core.agent.AgentEvent;
import io.github.tenon.core.agent.AgentLoop;
import io.github.tenon.core.agent.AgentResult;
import io.github.tenon.core.agent.ContextCompressor;
import io.github.tenon.core.agent.LoopState;
import io.github.tenon.core.agent.SystemPromptBuilder;
import io.github.tenon.core.agent.TokenEstimator;
import io.github.tenon.core.context.ProjectContext;
import io.github.tenon.core.model.AssistantMessage;
import io.github.tenon.core.model.ContentPart;
import io.github.tenon.core.model.FinishReason;
import io.github.tenon.core.model.Message;
import io.github.tenon.core.model.SystemMessage;
import io.github.tenon.core.model.TextPart;
import io.github.tenon.core.model.ToolCall;
import io.github.tenon.core.model.ToolDefinition;
import io.github.tenon.core.model.ToolResultMessage;
import io.github.tenon.core.model.Usage;
import io.github.tenon.core.model.UserMessage;
import io.github.tenon.core.permission.PermissionManager;
import io.github.tenon.core.permission.PermissionReply;
import io.github.tenon.core.permission.PermissionRequest;
import io.github.tenon.core.provider.LanguageModel;
import io.github.tenon.core.provider.ModelException;
import io.github.tenon.core.session.SessionData;
import io.github.tenon.core.session.SessionRecorder;
import io.github.tenon.core.session.SessionStore;
import io.github.tenon.core.skill.SkillRegistry;
import io.github.tenon.core.tool.AskUserHandler;
import io.github.tenon.core.tool.AskUserOption;
import io.github.tenon.core.tool.ToolRegistry;

public final class TuiApp {

    private static final String[] SPINNER = {"|", "/", "-", "\\"};
    private static final int MAX_INPUT_LINES = 6;

    private sealed interface Block
            permits UserBlock, AssistantBlock, ReasoningBlock, ToolBlock, SystemBlock, ErrorBlock {}

    private record UserBlock(String text) implements Block {}

    private static final class AssistantBlock implements Block {
        final StringBuilder text = new StringBuilder();
        boolean streaming = true;
    }

    private static final class ReasoningBlock implements Block {
        final StringBuilder text = new StringBuilder();
        boolean streaming = true;
    }

    private static final class ToolBlock implements Block {
        final String callId;
        final String name;
        final String args;
        String status = "running";
        String output = "";

        ToolBlock(String callId, String name, String args) {
            this.callId = callId;
            this.name = name;
            this.args = args == null ? "" : args;
        }
    }

    private record SystemBlock(String text) implements Block {}

    private record ErrorBlock(String text) implements Block {}

    private record PendingPermission(PermissionRequest request, CompletableFuture<PermissionReply> future) {}

    private static final class PendingAskUser {
        final String question;
        final List<AskUserOption> options;
        final CompletableFuture<String> future;
        int selected;

        PendingAskUser(String question, List<AskUserOption> options, CompletableFuture<String> future) {
            this.question = question;
            this.options = options;
            this.future = future;
        }
    }

    private record InputRender(List<StyledText> lines, int cursorRow, int cursorColumn) {}

    private final TuiTerminal terminal;
    private final String modelDisplay;
    private final Path workingDirectory;
    private final boolean trustMode;

    private final FrameRenderer frameRenderer;
    private final KeyReader keyReader;
    private final MarkdownRenderer markdownRenderer = new MarkdownRenderer();
    private final InputEditor editor = new InputEditor();
    private final List<String> history = new ArrayList<>();
    private int historyIndex = -1;
    private String historyDraft = "";
    private final List<Block> blocks = new ArrayList<>();
    private final Map<String, ToolBlock> activeTools = new HashMap<>();
    private AssistantBlock currentAssistant;
    private ReasoningBlock currentReasoning;
    private final ProjectContext context;
    private final ToolRegistry toolRegistry;
    private final LoopState loopState;
    private final AgentLoop agentLoop;
    private final AgentConfig agentConfig;
    private final SessionRecorder session;

    private final LinkedBlockingQueue<Runnable> uiTasks = new LinkedBlockingQueue<>();
    private volatile boolean running;
    private volatile AtomicBoolean abortFlag = new AtomicBoolean(false);
    private final Deque<String> queuedInputs = new ArrayDeque<>();
    private PendingPermission pendingPermission;
    private PendingAskUser pendingAskUser;
    private Usage sessionUsage = Usage.ZERO;
    private int contextTokens = 0;
    private int scrollOffset = 0;
    private int lastTranscriptHeight = 10;
    private boolean dirty = true;
    private boolean exitRequested;
    private int exitCode = 0;
    private int lastSpinnerStep = -1;

    public TuiApp(
            TuiTerminal terminal,
            LanguageModel model,
            String modelDisplay,
            Path workingDirectory,
            AgentConfig config,
            boolean trustMode,
            boolean planMode) {
        this(
                terminal,
                model,
                modelDisplay,
                workingDirectory,
                config,
                trustMode,
                planMode,
                new SessionStore(workingDirectory).newRecorder(modelDisplay),
                null,
                ProjectContext.load(workingDirectory));
    }

    public TuiApp(
            TuiTerminal terminal,
            LanguageModel model,
            String modelDisplay,
            Path workingDirectory,
            AgentConfig config,
            boolean trustMode,
            boolean planMode,
            SessionRecorder session,
            SessionData restored) {
        this(
                terminal,
                model,
                modelDisplay,
                workingDirectory,
                config,
                trustMode,
                planMode,
                session,
                restored,
                ProjectContext.load(workingDirectory));
    }

    public TuiApp(
            TuiTerminal terminal,
            LanguageModel model,
            String modelDisplay,
            Path workingDirectory,
            AgentConfig config,
            boolean trustMode,
            boolean planMode,
            SessionRecorder session,
            SessionData restored,
            ProjectContext context) {
        this.terminal = Objects.requireNonNull(terminal, "terminal");
        Objects.requireNonNull(model, "model");
        this.modelDisplay = modelDisplay == null ? "model" : modelDisplay;
        this.workingDirectory = workingDirectory.toAbsolutePath().normalize();
        this.trustMode = trustMode;
        AgentConfig effectiveConfig = config == null ? AgentConfig.defaults() : config;
        this.agentConfig = effectiveConfig;
        this.frameRenderer = new FrameRenderer(terminal);
        this.keyReader = new KeyReader(terminal);
        this.session = session == null
                ? new SessionStore(this.workingDirectory).newRecorder(this.modelDisplay)
                : session;
        this.context = context == null ? ProjectContext.load(this.workingDirectory) : context;
        this.toolRegistry = this.context.toolRegistry();
        this.context.setSessionId(this.session.sessionId());
        List<Message> initial = restored == null ? List.of() : restored.messages();
        this.loopState = new LoopState(new SystemPromptBuilder(this.context::systemPrompt), initial);
        if (planMode) {
            loopState.toolState().setPlanMode(true);
        }
        if (restored != null) {
            this.sessionUsage = restored.usage();
            restoreBlocks(restored.messages());
        }
        PermissionManager permissions = new PermissionManager(this.workingDirectory, this::requestPermission, trustMode);
        AskUserHandler askUser = this::requestAskUser;
        AgentEnvironment environment =
                new AgentEnvironment(this.workingDirectory, permissions, askUser, this.context.hooks());
        this.agentLoop = new AgentLoop(model, toolRegistry, effectiveConfig, environment, this.session);
        updateContextTokens();
    }

    public int run() {
        frameRenderer.enter();
        try {
            while (!exitRequested) {
                drainTasks();
                int spinnerStep = running ? spinnerStep() : -1;
                if (dirty || spinnerStep != lastSpinnerStep) {
                    lastSpinnerStep = spinnerStep;
                    render(spinnerStep);
                    dirty = false;
                }
                long timeout = running ? 30 : 100;
                Key key = keyReader.read(timeout);
                if (key != null) {
                    handleKey(key);
                    drainTasks();
                }
            }
        } catch (IOException e) {
            exitCode = 1;
        } finally {
            cleanup();
        }
        return exitCode;
    }

    private static int spinnerStep() {
        return (int) ((System.currentTimeMillis() / 110) % SPINNER.length);
    }

    private void drainTasks() {
        Runnable task;
        while ((task = uiTasks.poll()) != null) {
            task.run();
        }
    }

    private void cleanup() {
        abortFlag.set(true);
        if (pendingPermission != null) {
            pendingPermission.future().complete(PermissionReply.deny("exit"));
            pendingPermission = null;
        }
        if (pendingAskUser != null) {
            pendingAskUser.future.complete("");
            pendingAskUser = null;
        }
        try {
            frameRenderer.close();
        } finally {
            terminal.close();
        }
    }

    private PermissionReply requestPermission(PermissionRequest request) {
        CompletableFuture<PermissionReply> future = new CompletableFuture<>();
        uiTasks.add(() -> pendingPermission = new PendingPermission(request, future));
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PermissionReply.deny("interrupted");
        } catch (ExecutionException e) {
            return PermissionReply.deny("ui failure");
        }
    }

    private String requestAskUser(String question, List<AskUserOption> options) {
        CompletableFuture<String> future = new CompletableFuture<>();
        List<AskUserOption> copy = List.copyOf(options);
        uiTasks.add(() -> pendingAskUser = new PendingAskUser(question, copy, future));
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        } catch (ExecutionException e) {
            return "";
        }
    }

    private void handleKey(Key key) {
        if (key == Key.Special.EOF) {
            exitRequested = true;
            return;
        }
        if (pendingPermission != null) {
            handlePermissionKey(key);
            return;
        }
        if (pendingAskUser != null) {
            handleAskUserKey(key);
            return;
        }
        if (key instanceof Key.Char character) {
            editor.insert(character.text());
            historyIndex = -1;
            dirty = true;
            return;
        }
        if (key instanceof Key.Paste paste) {
            editor.insert(paste.text());
            historyIndex = -1;
            dirty = true;
            return;
        }
        if (!(key instanceof Key.Special special)) {
            return;
        }
        switch (special) {
            case ENTER -> submitInput();
            case NEWLINE -> {
                editor.insert("\n");
                dirty = true;
            }
            case BACKSPACE -> {
                editor.backspace();
                dirty = true;
            }
            case DELETE -> {
                editor.delete();
                dirty = true;
            }
            case LEFT -> {
                editor.left();
                dirty = true;
            }
            case RIGHT -> {
                editor.right();
                dirty = true;
            }
            case HOME, CTRL_A -> {
                editor.home();
                dirty = true;
            }
            case END, CTRL_E -> {
                editor.end();
                dirty = true;
            }
            case UP -> navigateHistory(-1);
            case DOWN -> navigateHistory(1);
            case PAGE_UP -> {
                scrollOffset = Math.min(scrollOffset + Math.max(1, lastTranscriptHeight - 1), 100_000);
                dirty = true;
            }
            case PAGE_DOWN -> {
                scrollOffset = Math.max(0, scrollOffset - Math.max(1, lastTranscriptHeight - 1));
                dirty = true;
            }
            case ESC -> {
                if (running) {
                    abortRun();
                } else if (!editor.isEmpty()) {
                    editor.clear();
                    dirty = true;
                }
            }
            case CTRL_C -> {
                if (running) {
                    abortRun();
                } else if (!editor.isEmpty()) {
                    editor.clear();
                    dirty = true;
                } else {
                    exitRequested = true;
                }
            }
            case CTRL_D -> {
                if (editor.isEmpty() && !running) {
                    exitRequested = true;
                }
            }
            case CTRL_L -> {
                frameRenderer.invalidate();
                dirty = true;
            }
            case CTRL_U -> {
                editor.clear();
                dirty = true;
            }
            case CTRL_K -> {
                editor.deleteToEnd();
                dirty = true;
            }
            case CTRL_W -> {
                editor.deleteWordBack();
                dirty = true;
            }
            case TAB, UNKNOWN -> {
                // ignored
            }
        }
    }

    private void handlePermissionKey(Key key) {
        PendingPermission pending = pendingPermission;
        if (pending == null) {
            return;
        }
        PermissionReply reply = null;
        if (key instanceof Key.Char character) {
            String answer = character.text().toLowerCase(Locale.ROOT);
            reply = switch (answer) {
                case "y" -> PermissionReply.allow();
                case "a" -> PermissionReply.alwaysAllow();
                case "n" -> PermissionReply.deny();
                default -> null;
            };
        } else if (key == Key.Special.ESC || key == Key.Special.CTRL_C) {
            reply = PermissionReply.deny("cancelled");
        }
        if (reply != null) {
            pendingPermission = null;
            pending.future().complete(reply);
            dirty = true;
        }
    }

    private void handleAskUserKey(Key key) {
        PendingAskUser pending = pendingAskUser;
        if (pending == null) {
            return;
        }
        if (key instanceof Key.Char character) {
            String text = character.text();
            if (text.length() == 1 && text.charAt(0) >= '1' && text.charAt(0) <= '9') {
                int index = text.charAt(0) - '1';
                if (index < pending.options.size()) {
                    pendingAskUser = null;
                    pending.future.complete(pending.options.get(index).label());
                    dirty = true;
                }
            }
            return;
        }
        if (key instanceof Key.Special special) {
            switch (special) {
                case UP -> {
                    pending.selected = Math.max(0, pending.selected - 1);
                    dirty = true;
                }
                case DOWN -> {
                    pending.selected = Math.min(pending.options.size() - 1, pending.selected + 1);
                    dirty = true;
                }
                case ENTER -> {
                    pendingAskUser = null;
                    pending.future.complete(pending.options.get(pending.selected).label());
                    dirty = true;
                }
                case ESC, CTRL_C -> {
                    pendingAskUser = null;
                    pending.future.complete("");
                    dirty = true;
                }
                default -> {
                    // ignore
                }
            }
        }
    }

    private void navigateHistory(int delta) {
        if (history.isEmpty()) {
            return;
        }
        if (historyIndex == -1) {
            historyDraft = editor.text();
            historyIndex = history.size();
        }
        int next = historyIndex + delta;
        if (next >= history.size()) {
            historyIndex = -1;
            editor.setText(historyDraft);
            dirty = true;
            return;
        }
        if (next < 0) {
            next = 0;
        }
        historyIndex = next;
        editor.setText(history.get(next));
        dirty = true;
    }

    private void submitInput() {
        String raw = editor.text();
        if (raw.isBlank()) {
            return;
        }
        if (raw.endsWith("\\")) {
            editor.setText(raw.substring(0, raw.length() - 1));
            editor.insert("\n");
            dirty = true;
            return;
        }
        String input = raw.trim();
        editor.clear();
        historyIndex = -1;
        dirty = true;
        if (!input.contains("\n") && input.startsWith("/")) {
            handleSlashCommand(input);
            return;
        }
        if (history.isEmpty() || !history.getLast().equals(input)) {
            history.add(input);
        }
        scrollOffset = 0;
        if (running) {
            queuedInputs.add(input);
            blocks.add(new SystemBlock("Queued: " + input));
            return;
        }
        startRun(input);
    }

    private void handleSlashCommand(String input) {
        String[] parts = input.split("\\s+", 2);
        String name = parts[0];
        String args = parts.length > 1 ? parts[1].trim() : "";
        switch (name) {
            case "/exit", "/quit" -> exitRequested = true;
            case "/help" -> {
                String help = "Commands: /help  /clear  /compact  /usage  /sessions  /model  /exit\n"
                        + "Extended: /skills  /skill <name>  /commands  /refresh\n"
                        + "Enter send · Ctrl+J newline · Esc abort · PgUp/PgDn scroll";
                if (!context.commands().all().isEmpty()) {
                    help += "\n" + ContextFormat.commands(context.commands().all());
                }
                blocks.add(new SystemBlock(help));
            }
            case "/clear" -> {
                if (running) {
                    blocks.add(new SystemBlock("Cannot clear while a turn is running."));
                } else {
                    loopState.clear();
                    session.onClear();
                    blocks.clear();
                    activeTools.clear();
                    sessionUsage = Usage.ZERO;
                    contextTokens = 0;
                    blocks.add(new SystemBlock("Conversation cleared."));
                }
            }
            case "/compact" -> {
                if (running) {
                    blocks.add(new SystemBlock("Cannot compact while a turn is running."));
                } else {
                    blocks.add(new SystemBlock(compactConversation()));
                }
            }
            case "/usage" -> blocks.add(new SystemBlock(SessionFormat.usage(
                    session.sessionId(),
                    modelDisplay,
                    sessionUsage,
                    contextTokens,
                    loopState.messages().size(),
                    agentConfig.compression(),
                    loopState.toolState().planMode())));
            case "/sessions" -> blocks.add(new SystemBlock(
                    SessionFormat.sessions(new SessionStore(workingDirectory).list())));
            case "/skills" -> blocks.add(new SystemBlock(ContextFormat.skills(context.skills().all())));
            case "/skill" -> {
                if (args.isEmpty() || args.equals("list")) {
                    blocks.add(new SystemBlock(ContextFormat.skills(context.skills().all())));
                } else if (args.equals("refresh")) {
                    context.skills().reload();
                    loopState.systemPrompt().invalidate();
                    updateContextTokens();
                    blocks.add(new SystemBlock(
                            "Skills reloaded (" + context.skills().all().size() + " available)."));
                } else {
                    SkillRegistry.Skill skill = context.skills().find(args).orElse(null);
                    if (skill == null) {
                        blocks.add(new ErrorBlock("Unknown skill: " + args));
                    } else {
                        invokePrompt(ContextFormat.skillPrompt(skill), name);
                    }
                }
            }
            case "/commands" -> blocks.add(new SystemBlock(ContextFormat.commands(context.commands().all())));
            case "/refresh" -> {
                context.reload();
                loopState.systemPrompt().invalidate();
                updateContextTokens();
                blocks.add(new SystemBlock("Context reloaded."));
            }
            case "/model" -> blocks.add(new SystemBlock(
                    "Model: " + modelDisplay + (loopState.toolState().planMode() ? " (plan mode)" : "")));
            default -> {
                String commandName = name.startsWith("/") ? name.substring(1) : name;
                java.util.Optional<String> expanded = context.commands().expand(commandName, args);
                if (expanded.isPresent()) {
                    invokePrompt(expanded.get(), name);
                } else {
                    blocks.add(new ErrorBlock("Unknown command: " + name + " (type /help)"));
                }
            }
        }
        dirty = true;
    }

    private void invokePrompt(String prompt, String display) {
        if (running) {
            queuedInputs.add(prompt);
            blocks.add(new SystemBlock("Queued: " + display));
            return;
        }
        scrollOffset = 0;
        startRun(prompt);
    }

    private String compactConversation() {
        try {
            List<ToolDefinition> defs = toolRegistry.definitions(
                    tool -> !loopState.toolState().planMode() || !tool.writeTool());
            ContextCompressor.Result result = ContextCompressor.forceCompress(
                    loopState.messages(), loopState.systemPrompt().render(), defs, agentConfig.compression());
            if (result.compacted()) {
                loopState.replaceMessages(result.messages());
                session.onCompaction(
                        result.messages(), result.originalTokens(), result.newTokens(), result.droppedMessages());
                updateContextTokens();
                return "Compacted conversation: " + result.originalTokens() + " -> " + result.newTokens()
                        + " tokens (" + result.droppedMessages() + " messages omitted, "
                        + result.prunedToolResults() + " tool results pruned).";
            }
            return "Nothing to compact (" + result.originalTokens() + " tokens, "
                    + loopState.messages().size() + " messages).";
        } catch (RuntimeException e) {
            return "Compaction failed: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private void restoreBlocks(List<Message> messages) {
        Map<String, ToolBlock> restoredTools = new HashMap<>();
        for (Message message : messages) {
            switch (message) {
                case UserMessage user -> blocks.add(new UserBlock(partsText(user.content())));
                case AssistantMessage assistant -> {
                    String text = partsText(assistant.content());
                    if (!text.isBlank()) {
                        AssistantBlock block = new AssistantBlock();
                        block.text.append(text);
                        block.streaming = false;
                        blocks.add(block);
                    }
                    for (ToolCall call : assistant.toolCalls()) {
                        ToolBlock tool = new ToolBlock(call.id(), call.name(), call.argumentsJson());
                        restoredTools.put(call.id(), tool);
                        blocks.add(tool);
                    }
                }
                case ToolResultMessage result -> {
                    ToolBlock tool = restoredTools.remove(result.toolCallId());
                    if (tool == null) {
                        tool = new ToolBlock(result.toolCallId(), result.toolName(), "");
                        blocks.add(tool);
                    }
                    tool.status = result.isError() ? "error" : "ok";
                    tool.output = partsText(result.content());
                }
                case SystemMessage system -> blocks.add(new SystemBlock(system.content()));
            }
        }
        for (ToolBlock interrupted : restoredTools.values()) {
            interrupted.status = "error";
            interrupted.output = "interrupted before completion";
        }
    }

    private static String partsText(List<ContentPart> parts) {
        StringBuilder builder = new StringBuilder();
        for (ContentPart part : parts) {
            switch (part) {
                case TextPart text -> builder.append(text.text());
                case io.github.tenon.core.model.ImagePart ignored -> builder.append("[image]");
            }
        }
        return builder.toString();
    }

    private void startRun(String input) {
        running = true;
        AtomicBoolean flag = new AtomicBoolean(false);
        abortFlag = flag;
        currentAssistant = null;
        currentReasoning = null;
        blocks.add(new UserBlock(input));
        Thread.ofVirtual().name("tenon-agent").start(() -> {
            try {
                AgentResult result = agentLoop.run(
                        input, loopState, event -> uiTasks.add(() -> handleAgentEvent(event)), flag::get);
                uiTasks.add(() -> finishRun(result, null));
            } catch (Throwable error) {
                uiTasks.add(() -> finishRun(null, error));
            }
        });
        dirty = true;
    }

    private void abortRun() {
        if (!running) {
            return;
        }
        abortFlag.set(true);
        dirty = true;
    }

    private void handleAgentEvent(AgentEvent event) {
        switch (event) {
            case AgentEvent.TextDelta delta -> {
                if (currentAssistant == null) {
                    currentReasoning = null;
                    currentAssistant = new AssistantBlock();
                    blocks.add(currentAssistant);
                }
                currentAssistant.text.append(delta.text());
            }
            case AgentEvent.ReasoningDelta delta -> {
                if (currentReasoning == null) {
                    currentAssistant = null;
                    currentReasoning = new ReasoningBlock();
                    blocks.add(currentReasoning);
                }
                currentReasoning.text.append(delta.text());
            }
            case AgentEvent.ToolStart start -> {
                currentAssistant = null;
                currentReasoning = null;
                ToolBlock tool = new ToolBlock(start.callId(), start.toolName(), start.argumentsJson());
                activeTools.put(start.callId(), tool);
                blocks.add(tool);
            }
            case AgentEvent.ToolEnd end -> {
                ToolBlock tool = activeTools.remove(end.callId());
                if (tool == null) {
                    tool = new ToolBlock(end.callId(), end.toolName(), "");
                    blocks.add(tool);
                }
                tool.status = end.result().isError() ? "error" : "ok";
                tool.output = end.result().text();
            }
            case AgentEvent.Retry retry -> blocks.add(new SystemBlock(
                    "Retrying (attempt " + retry.attempt() + ") in " + retry.delayMillis() + "ms: " + retry.reason()));
            case AgentEvent.Compacted compacted -> blocks.add(new SystemBlock(
                    "Context compacted: " + compacted.beforeTokens() + " -> " + compacted.afterTokens()
                            + " tokens (" + compacted.droppedMessages() + " messages omitted)"));
            case AgentEvent.HookBlocked blocked -> blocks.add(new ErrorBlock(blocked.message()));
            case AgentEvent.TurnCompleted ignored -> {
                // finishRun handles completion
            }
        }
        dirty = true;
    }

    private void finishRun(AgentResult result, Throwable error) {
        running = false;
        if (currentAssistant != null) {
            currentAssistant.streaming = false;
            currentAssistant = null;
        }
        if (currentReasoning != null) {
            currentReasoning.streaming = false;
            currentReasoning = null;
        }
        pendingPermission = null;
        pendingAskUser = null;
        if (error != null) {
            String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            if (error instanceof ModelException modelError) {
                message = modelError.code() + ": " + message;
            }
            blocks.add(new ErrorBlock(message));
        } else if (result != null) {
            sessionUsage = sessionUsage.plus(result.usage());
            if (result.finishReason() == FinishReason.ABORTED) {
                blocks.add(new SystemBlock("Aborted."));
            }
        }
        updateContextTokens();
        dirty = true;
        if (error == null && !queuedInputs.isEmpty()) {
            startRun(queuedInputs.poll());
        }
    }

    private void updateContextTokens() {
        try {
            contextTokens = TokenEstimator.estimateRequest(
                    loopState.systemPrompt().render(), loopState.messages(), toolRegistry.definitions());
        } catch (RuntimeException e) {
            contextTokens = 0;
        }
    }

    private void render(int spinnerStep) {
        TuiTerminal.Size size = terminal.size();
        int columns = size.columns();
        int rows = size.rows();

        String headerText = " Tenon " + TenonVersion.VERSION
                + "  |  " + modelDisplay
                + (loopState.toolState().planMode() ? "  |  plan mode" : "")
                + (trustMode ? "  |  trust" : "")
                + "  |  " + toolRegistry.size() + " tools";
        StyledText header = fit(StyledText.of(headerText, Theme.HEADER), columns, Theme.HEADER);

        List<StyledText> dialogLines = null;
        InputRender inputRender = null;
        if (pendingPermission != null) {
            dialogLines = renderPermissionDialog(pendingPermission.request(), columns);
        } else if (pendingAskUser != null) {
            dialogLines = renderAskDialog(pendingAskUser, columns);
        } else {
            inputRender = buildInputRender(columns);
        }
        List<StyledText> bottomLines = dialogLines != null ? dialogLines : inputRender.lines();
        if (bottomLines.size() > rows - 2) {
            bottomLines = new ArrayList<>(bottomLines.subList(0, Math.max(0, rows - 2)));
        }
        int bottomHeight = bottomLines.size();
        int transcriptHeight = Math.max(0, rows - 2 - bottomHeight);
        lastTranscriptHeight = transcriptHeight;

        int contentWidth = Math.max(1, columns - 2);
        List<StyledText> transcript = composeTranscriptLines(contentWidth);
        int totalLines = transcript.size();
        int end = scrollOffset == 0 ? totalLines : Math.max(0, totalLines - scrollOffset);
        int start = Math.max(0, end - transcriptHeight);
        end = Math.min(totalLines, start + transcriptHeight);
        List<StyledText> visibleTranscript = new ArrayList<>(transcriptHeight);
        for (int i = start; i < end; i++) {
            visibleTranscript.add(fit(
                    StyledText.concat(StyledText.of(" ", Style.NONE), transcript.get(i)), columns, Style.NONE));
        }
        while (visibleTranscript.size() < transcriptHeight) {
            visibleTranscript.add(fit(StyledText.empty(), columns, Style.NONE));
        }

        StyledText footer = renderFooter(columns, spinnerStep);

        List<StyledText> frame = new ArrayList<>(rows + 2);
        frame.add(header);
        frame.addAll(visibleTranscript);
        frame.addAll(bottomLines);
        frame.add(footer);
        Integer cursorRow = null;
        Integer cursorColumn = null;
        if (inputRender != null) {
            cursorRow = 1 + transcriptHeight + inputRender.cursorRow();
            cursorColumn = inputRender.cursorColumn();
        }
        frameRenderer.render(frame, columns, rows, cursorRow, cursorColumn);
    }

    private StyledText renderFooter(int columns, int spinnerStep) {
        StyledText left;
        if (running) {
            String spinner = SPINNER[spinnerStep < 0 ? 0 : spinnerStep];
            left = StyledText.concat(
                    StyledText.of(" " + spinner + " Working... (esc to interrupt) ", Theme.SPINNER),
                    StyledText.of("  in " + sessionUsage.inputTokens() + " / out " + sessionUsage.outputTokens(), Theme.FOOTER));
        } else {
            String text = " Enter send · Ctrl+J newline · /help"
                    + "  |  tokens in " + sessionUsage.inputTokens() + " / out " + sessionUsage.outputTokens()
                    + (contextTokens > 0 ? " · ctx " + contextTokens : "");
            left = StyledText.of(text, Theme.FOOTER);
        }
        return fit(left, columns, Theme.FOOTER);
    }

    private InputRender buildInputRender(int columns) {
        int innerWidth = Math.max(1, columns - 4);
        String text = editor.text();
        int cursor = editor.cursor();
        String[] rawLines = text.split("\n", -1);
        List<String> allLines = new ArrayList<>(List.of(rawLines));
        String before = text.substring(0, cursor);
        int cursorLine = 0;
        for (int i = 0; i < before.length(); i++) {
            if (before.charAt(i) == '\n') {
                cursorLine++;
            }
        }
        String cursorLinePrefix = before.substring(before.lastIndexOf('\n') + 1);
        int cursorColumn = TextWidth.width(cursorLinePrefix);
        if (cursorColumn > innerWidth) {
            cursorColumn = innerWidth;
        }
        int visibleMax = MAX_INPUT_LINES;
        int startLine = Math.max(0, cursorLine - visibleMax + 1);
        int endLine = Math.min(allLines.size(), startLine + visibleMax);
        int contentRows = Math.max(1, endLine - startLine);
        List<StyledText> lines = new ArrayList<>();
        String top = "╭" + "─".repeat(Math.max(0, columns - 2)) + "╮";
        lines.add(fit(StyledText.of(top, Theme.BORDER_ACTIVE), columns, Theme.BORDER_ACTIVE));
        for (int i = startLine; i < endLine; i++) {
            String lineText = allLines.get(i);
            String visible = TextWidth.truncate(lineText, innerWidth, "");
            String padded = TextWidth.padRight(visible, innerWidth);
            StyledText row = StyledText.concat(
                    StyledText.of("│ ", Theme.BORDER_ACTIVE),
                    StyledText.of(padded, Theme.INPUT),
                    StyledText.of(" │", Theme.BORDER_ACTIVE));
            lines.add(fit(row, columns, Theme.BORDER_ACTIVE));
        }
        String bottom = "╰" + "─".repeat(Math.max(0, columns - 2)) + "╯";
        lines.add(fit(StyledText.of(bottom, Theme.BORDER_ACTIVE), columns, Theme.BORDER_ACTIVE));
        int cursorRow = 1 + Math.min(contentRows - 1, Math.max(0, cursorLine - startLine));
        int cursorColumnAbsolute = 2 + Math.min(cursorColumn, innerWidth);
        return new InputRender(lines, cursorRow, cursorColumnAbsolute);
    }

    private List<StyledText> renderPermissionDialog(PermissionRequest request, int columns) {
        int innerWidth = Math.max(1, columns - 4);
        List<StyledText> content = new ArrayList<>();
        content.addAll(TextLayout.wrap(
                StyledText.of("Tool: " + request.toolName(), Theme.DIALOG_OPTION.bold()), innerWidth));
        content.addAll(TextLayout.wrap(
                StyledText.of("Args: " + abbreviate(request.argumentsJson(), 200), Theme.SYSTEM), innerWidth));
        content.add(StyledText.of("[y] Allow once    [a] Always allow    [n] Deny", Theme.DIALOG_OPTION));
        return boxLines("Permission required", content, columns);
    }

    private List<StyledText> renderAskDialog(PendingAskUser pending, int columns) {
        int innerWidth = Math.max(1, columns - 4);
        List<StyledText> content = new ArrayList<>(TextLayout.wrap(
                StyledText.of(pending.question, Theme.DIALOG_OPTION.bold()), innerWidth));
        for (int i = 0; i < pending.options.size(); i++) {
            AskUserOption option = pending.options.get(i);
            String description = option.description().isBlank() ? "" : " - " + option.description();
            String line = "[" + (i + 1) + "] " + option.label() + description;
            Style style = i == pending.selected ? Theme.HEADING : Theme.DIALOG_OPTION;
            content.add(StyledText.of(TextWidth.truncate(line, innerWidth, "..."), style));
        }
        content.add(StyledText.of(
                "Press 1-" + pending.options.size() + " or Up/Down + Enter · Esc cancel", Theme.SYSTEM));
        return boxLines("Question", content, columns);
    }

    private static List<StyledText> boxLines(String title, List<StyledText> content, int columns) {
        int innerWidth = Math.max(1, columns - 4);
        List<StyledText> out = new ArrayList<>();
        String titleText = TextWidth.truncate(" " + title + " ", Math.max(0, columns - 2), "");
        int titleWidth = TextWidth.width(titleText);
        StyledText top = StyledText.concat(
                StyledText.of("╭─", Theme.DIALOG_BORDER),
                StyledText.of(titleText, Theme.DIALOG_TITLE),
                StyledText.of("─".repeat(Math.max(0, columns - 3 - titleWidth)) + "╮", Theme.DIALOG_BORDER));
        out.add(fit(top, columns, Theme.DIALOG_BORDER));
        for (StyledText line : content) {
            StyledText clipped = TextLayout.truncate(line, innerWidth, Theme.DIALOG_BORDER);
            StyledText row = StyledText.concat(
                    StyledText.of("│ ", Theme.DIALOG_BORDER),
                    clipped,
                    StyledText.of(" │", Theme.DIALOG_BORDER));
            out.add(fit(row, columns, Theme.DIALOG_BORDER));
        }
        String bottom = "╰" + "─".repeat(Math.max(0, columns - 2)) + "╯";
        out.add(fit(StyledText.of(bottom, Theme.DIALOG_BORDER), columns, Theme.DIALOG_BORDER));
        return out;
    }

    private List<StyledText> composeTranscriptLines(int width) {
        List<StyledText> lines = new ArrayList<>();
        if (blocks.isEmpty()) {
            lines.add(StyledText.of(" Ask Tenon to inspect or change the project. Type /help for commands.", Theme.SYSTEM));
            lines.add(StyledText.empty());
            return lines;
        }
        for (Block block : blocks) {
            switch (block) {
                case UserBlock user -> {
                    addWrapped(lines, StyledText.of("> " + user.text(), Theme.USER), width);
                    lines.add(StyledText.empty());
                }
                case AssistantBlock assistant -> {
                    List<StyledText> rendered = markdownRenderer.render(assistant.text.toString());
                    int index = 0;
                    for (StyledText line : rendered) {
                        boolean last = index == rendered.size() - 1;
                        StyledText content = StyledText.concat(StyledText.of(" ", Style.NONE), line);
                        if (last && assistant.streaming) {
                            content = StyledText.concat(content, StyledText.of("▋", Theme.SPINNER));
                        }
                        addWrapped(lines, content, width);
                        index++;
                    }
                    lines.add(StyledText.empty());
                }
                case ReasoningBlock reasoning -> {
                    addWrapped(lines, StyledText.of("· " + reasoning.text, Theme.REASONING), width);
                    lines.add(StyledText.empty());
                }
                case ToolBlock tool -> {
                    Style statusStyle = switch (tool.status) {
                        case "ok" -> Theme.TOOL_OK;
                        case "error" -> Theme.TOOL_ERROR;
                        default -> Theme.TOOL_RUNNING;
                    };
                    String marker = "running".equals(tool.status) ? "◐ " : "● ";
                    StyledText toolLine = StyledText.concat(
                            StyledText.of(marker + tool.name + " ", statusStyle),
                            StyledText.of(abbreviate(tool.args, 80), Theme.SYSTEM));
                    addWrapped(lines, toolLine, width);
                    if (tool.output != null && !tool.output.isBlank()) {
                        addWrapped(lines, StyledText.of("  " + abbreviate(tool.output, 160), Theme.SYSTEM), width);
                    }
                    lines.add(StyledText.empty());
                }
                case SystemBlock system -> {
                    addWrapped(lines, StyledText.of(system.text(), Theme.SYSTEM), width);
                    lines.add(StyledText.empty());
                }
                case ErrorBlock error -> {
                    addWrapped(lines, StyledText.of("Error: " + error.text(), Theme.ERROR), width);
                    lines.add(StyledText.empty());
                }
            }
        }
        return lines;
    }

    private static void addWrapped(List<StyledText> out, StyledText line, int width) {
        for (StyledText wrapped : TextLayout.wrap(line, Math.max(1, width))) {
            out.add(wrapped);
        }
    }

    private static StyledText fit(StyledText text, int columns, Style padStyle) {
        return TextLayout.truncate(text, columns, padStyle);
    }

    private static String abbreviate(String text, int max) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ').replace('\r', ' ').replaceAll("\\s+", " ").trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "...";
    }
}
