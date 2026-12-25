package io.github.tenon.cli;

import java.util.ArrayList;
import java.util.List;

public record CliArgs(
        boolean help,
        boolean version,
        boolean smoke,
        boolean sessions,
        boolean print,
        boolean plan,
        boolean continueSession,
        boolean trust,
        boolean plain,
        String resume,
        String name,
        String model,
        Integer maxTurns,
        List<String> positional) {

    public CliArgs withModel(String newModel) {
        return new CliArgs(
                help,
                version,
                smoke,
                sessions,
                print,
                plan,
                continueSession,
                trust,
                plain,
                resume,
                name,
                newModel,
                maxTurns,
                positional);
    }

    public static CliArgs parse(String[] args) {
        boolean help = false;
        boolean version = false;
        boolean smoke = false;
        boolean sessions = false;
        boolean print = false;
        boolean plan = false;
        boolean continueSession = false;
        boolean trust = false;
        boolean plain = false;
        String resume = null;
        String name = null;
        String model = null;
        Integer maxTurns = null;
        List<String> positional = new ArrayList<>();

        boolean optionsEnded = false;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!optionsEnded && arg.equals("--")) {
                optionsEnded = true;
                continue;
            }
            if (!optionsEnded && arg.startsWith("-") && !arg.equals("-")) {
                String option = arg;
                String value = null;
                if (arg.startsWith("--")) {
                    int equals = arg.indexOf('=');
                    if (equals > 0) {
                        option = arg.substring(0, equals);
                        value = arg.substring(equals + 1);
                    }
                }
                switch (option) {
                    case "-h", "--help" -> help = true;
                    case "-v", "--version" -> version = true;
                    case "--smoke" -> smoke = true;
                    case "--sessions" -> sessions = true;
                    case "-p", "--print" -> print = true;
                    case "--plan" -> plan = true;
                    case "-c", "--continue" -> continueSession = true;
                    case "--trust" -> trust = true;
                    case "--plain" -> plain = true;
                    case "-m", "--model" -> model = value != null ? value : nextValue(args, ++i, option);
                    case "--resume" -> resume = value != null ? value : nextValue(args, ++i, option);
                    case "--name" -> name = value != null ? value : nextValue(args, ++i, option);
                    case "--max-turns" -> maxTurns = parsePositiveInt(
                            value != null ? value : nextValue(args, ++i, option), option);
                    default -> throw new IllegalArgumentException("Unknown option: " + option);
                }
                continue;
            }
            positional.add(arg);
        }

        return new CliArgs(
                help,
                version,
                smoke,
                sessions,
                print,
                plan,
                continueSession,
                trust,
                plain,
                resume,
                name,
                model,
                maxTurns,
                List.copyOf(positional));
    }

    private static String nextValue(String[] args, int index, String option) {
        if (index >= args.length) {
            throw new IllegalArgumentException("Missing value for " + option);
        }
        return args[index];
    }

    private static int parsePositiveInt(String raw, String option) {
        try {
            int value = Integer.parseInt(raw);
            if (value <= 0) {
                throw new IllegalArgumentException(option + " must be a positive integer");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(option + " must be a positive integer: " + raw);
        }
    }
}
