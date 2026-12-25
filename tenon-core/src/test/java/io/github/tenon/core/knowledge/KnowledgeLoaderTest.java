package io.github.tenon.core.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KnowledgeLoaderTest {

    @TempDir
    Path tempDir;

    @Test
    void loadsUserProjectChainAndLocalInPrecedenceOrder() throws Exception {
        Path home = tempDir.resolve("home");
        Path repo = tempDir.resolve("repo");
        Path sub = repo.resolve("sub");
        Path cwd = sub.resolve("pkg");
        Files.createDirectories(repo.resolve(".git"));
        Files.createDirectories(cwd);
        Files.createDirectories(home);
        Files.writeString(home.resolve("AGENTS.md"), "user rules");
        Files.writeString(repo.resolve("AGENTS.md"), "root rules");
        Files.writeString(sub.resolve("AGENTS.md"), "sub rules");
        Files.writeString(cwd.resolve("AGENTS.md"), "cwd rules");
        Files.writeString(cwd.resolve("AGENTS.local.md"), "local rules");

        String knowledge = new KnowledgeLoader(cwd, home).load();

        int userIndex = knowledge.indexOf("user rules");
        int rootIndex = knowledge.indexOf("root rules");
        int subIndex = knowledge.indexOf("sub rules");
        int cwdIndex = knowledge.indexOf("cwd rules");
        int localIndex = knowledge.indexOf("local rules");
        assertTrue(userIndex >= 0 && rootIndex > userIndex, knowledge);
        assertTrue(subIndex > rootIndex, knowledge);
        assertTrue(cwdIndex > subIndex, knowledge);
        assertTrue(localIndex > cwdIndex, knowledge);
    }

    @Test
    void toleratesMissingAndNonFileEntries() throws Exception {
        Path home = tempDir.resolve("home");
        Path repo = tempDir.resolve("repo");
        Files.createDirectories(repo.resolve(".git"));
        Files.createDirectories(repo.resolve("AGENTS.md"));

        String knowledge = new KnowledgeLoader(repo, home).load();

        assertTrue(knowledge.isEmpty());
        assertFalse(knowledge.contains("null"));
    }

    @Test
    void truncatesLongKnowledge() throws Exception {
        Path cwd = tempDir.resolve("repo");
        Files.createDirectories(cwd);
        Files.writeString(cwd.resolve("AGENTS.md"), "x".repeat(500));

        String knowledge = new KnowledgeLoader(cwd, tempDir.resolve("home"), 120).load();

        assertTrue(knowledge.contains("project knowledge truncated"), knowledge);
        assertTrue(knowledge.length() < 220, "length=" + knowledge.length());
    }

    @Test
    void blankFilesAreIgnored() throws Exception {
        Path cwd = tempDir.resolve("repo");
        Files.createDirectories(cwd);
        Files.writeString(cwd.resolve("AGENTS.md"), "   \n\n");

        assertEquals("", new KnowledgeLoader(cwd, tempDir.resolve("home")).load());
    }
}
