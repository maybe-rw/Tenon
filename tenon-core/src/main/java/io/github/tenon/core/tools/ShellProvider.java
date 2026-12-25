package io.github.tenon.core.tools;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public final class ShellProvider {

    private ShellProvider() {}

    public static List<String> commandLine(String command) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            String systemRoot = System.getenv("SystemRoot");
            Path powershell = systemRoot == null
                    ? null
                    : Path.of(systemRoot, "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
            String executable = powershell != null && Files.isRegularFile(powershell)
                    ? powershell.toString()
                    : "powershell.exe";
            return List.of(executable, "-NoLogo", "-NoProfile", "-NonInteractive", "-Command", command);
        }
        return List.of("sh", "-c", command);
    }
}
