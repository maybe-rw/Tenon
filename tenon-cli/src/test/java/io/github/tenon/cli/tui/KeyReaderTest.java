package io.github.tenon.cli.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class KeyReaderTest {

    private static Key readSequence(int... codes) throws Exception {
        FakeTuiTerminal terminal = new FakeTuiTerminal(80, 24);
        terminal.sendBytes(codes);
        return new KeyReader(terminal).read(50);
    }

    @Test
    void readsControlKeys() throws Exception {
        assertEquals(Key.Special.ENTER, readSequence(13));
        assertEquals(Key.Special.NEWLINE, readSequence(10));
        assertEquals(Key.Special.BACKSPACE, readSequence(127));
        assertEquals(Key.Special.CTRL_C, readSequence(3));
        assertEquals(Key.Special.CTRL_D, readSequence(4));
        assertEquals(Key.Special.CTRL_U, readSequence(21));
        assertEquals(Key.Special.CTRL_A, readSequence(1));
        assertEquals(Key.Special.CTRL_E, readSequence(5));
        assertEquals(Key.Special.CTRL_W, readSequence(23));
        assertEquals(Key.Special.CTRL_L, readSequence(12));
    }

    @Test
    void readsArrowFunctionAndEditingSequences() throws Exception {
        assertEquals(Key.Special.UP, readSequence(27, '[', 'A'));
        assertEquals(Key.Special.DOWN, readSequence(27, '[', 'B'));
        assertEquals(Key.Special.RIGHT, readSequence(27, '[', 'C'));
        assertEquals(Key.Special.LEFT, readSequence(27, '[', 'D'));
        assertEquals(Key.Special.HOME, readSequence(27, '[', 'H'));
        assertEquals(Key.Special.END, readSequence(27, '[', 'F'));
        assertEquals(Key.Special.DELETE, readSequence(27, '[', '3', '~'));
        assertEquals(Key.Special.PAGE_UP, readSequence(27, '[', '5', '~'));
        assertEquals(Key.Special.PAGE_DOWN, readSequence(27, '[', '6', '~'));
        assertEquals(Key.Special.UP, readSequence(27, 'O', 'A'));
    }

    @Test
    void readsPrintableCharactersAndEsc() throws Exception {
        Key.Char a = assertInstanceOf(Key.Char.class, readSequence('a'));
        assertEquals("a", a.text());

        Key.Special esc = assertInstanceOf(Key.Special.class, readSequence(27));
        assertEquals(Key.Special.ESC, esc);
    }

    @Test
    void readsBracketedPaste() throws Exception {
        FakeTuiTerminal terminal = new FakeTuiTerminal(80, 24);
        terminal.send("\u001b[200~line1\r\nline2\u001b[201~");
        KeyReader reader = new KeyReader(terminal);

        Key key = reader.read(50);

        Key.Paste paste = assertInstanceOf(Key.Paste.class, key);
        assertEquals("line1\nline2", paste.text());
        assertNull(reader.read(20));
    }
}
