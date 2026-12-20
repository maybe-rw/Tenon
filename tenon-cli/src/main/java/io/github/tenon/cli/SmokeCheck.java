package io.github.tenon.cli;

import java.io.PrintStream;

import org.jline.terminal.Attributes;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import tools.jackson.databind.json.JsonMapper;

public final class SmokeCheck {

    private SmokeCheck() {}

    public static boolean run(PrintStream out) {
        boolean ok = checkJackson(out);
        ok &= checkJline(out);
        return ok;
    }

    static boolean checkJackson(PrintStream out) {
        try {
            JsonMapper mapper = JsonMapper.builder().build();
            BuildInfo info = BuildInfo.current();
            String json = mapper.writeValueAsString(info);
            BuildInfo roundTripped = mapper.readValue(json, BuildInfo.class);
            if (!info.equals(roundTripped)) {
                throw new IllegalStateException("roundtrip mismatch: " + json);
            }
            out.println("jackson: ok " + json);
            return true;
        } catch (Exception e) {
            out.println("jackson: FAILED " + e);
            return false;
        }
    }

    static boolean checkJline(PrintStream out) {
        try (Terminal terminal = TerminalBuilder.builder().system(true).build()) {
            out.println("jline: terminal=" + terminal.getType()
                    + " size=" + terminal.getSize().getColumns() + "x" + terminal.getSize().getRows());
            if ("dumb".equals(terminal.getType())) {
                out.println("jline: raw mode skipped (non-tty)");
                return true;
            }
            Attributes saved = terminal.enterRawMode();
            try {
                out.println("jline: raw mode ok, echo=" + saved.getLocalFlag(Attributes.LocalFlag.ECHO));
            } finally {
                terminal.setAttributes(saved);
            }
            return true;
        } catch (Exception e) {
            out.println("jline: FAILED " + e);
            return false;
        }
    }
}
