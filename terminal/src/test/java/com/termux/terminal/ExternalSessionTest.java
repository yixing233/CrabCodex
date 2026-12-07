package com.termux.terminal;

import org.junit.Test;
import static org.junit.Assert.*;

public class ExternalSessionTest {
    private final StringBuilder input = new StringBuilder();
    private int columns, rows;
    private final TerminalSession session = new TerminalSession(new TerminalSession.Transport() {
        public void input(String value) { input.append(value); }
        public void resize(int width, int height) { columns = width; rows = height; }
    });

    @Test public void positionsCursorAndOverwritesExistingCells() {
        session.append("abcdef\033[3DXYZ\033[2;4H中文");
        assertEquals("abcXYZ", session.getEmulator().getScreen().getSelectedText(0, 0, 6, 0));
        assertEquals(7, session.getEmulator().getCursorCol());
        assertEquals(1, session.getEmulator().getCursorRow());
    }

    @Test public void decodesIndexedAndTrueColorWithoutLosingStyle() {
        session.append("\033[31mR\033[38;2;18;52;86mT\033[0mN");
        TerminalBuffer screen = session.getEmulator().getScreen();
        assertEquals(1, TextStyle.decodeForeColor(screen.getStyleAt(0, 0)));
        assertEquals(0xff123456, TextStyle.decodeForeColor(screen.getStyleAt(0, 1)));
        assertEquals(TextStyle.COLOR_INDEX_FOREGROUND, TextStyle.decodeForeColor(screen.getStyleAt(0, 2)));
    }

    @Test public void alternateScreenRestoresShellAndResetClearsBothModesAndHistory() {
        session.append("shell\033[?1049h\033[Heditor");
        assertTrue(session.getEmulator().isAlternateBufferActive());
        assertTrue(session.getEmulator().getScreen().getTranscriptText().contains("editor"));
        session.append("\033[?1049l");
        assertEquals("shell", session.getEmulator().getScreen().getTranscriptText());
        session.append("\033[?1049h\033[?1h\033[?2004h");
        session.reset();
        assertFalse(session.getEmulator().isAlternateBufferActive());
        assertFalse(session.getEmulator().isCursorKeysApplicationMode());
        assertEquals("", session.getEmulator().getScreen().getTranscriptText());
    }

    @Test public void repliesToCursorQueryThroughExternalTransport() {
        session.append("\033[4;7H\033[6n");
        assertEquals("\033[4;7R", input.toString());
    }

    @Test public void forwardsUnicodeAndBracketedPasteWithoutExecutingNewlines() {
        session.writeCodePoint(false, 0x1f600);
        session.writeCodePoint(true, 'b');
        assertEquals("😀\033b", input.toString());
        input.setLength(0);
        session.append("\033[?2004h");
        session.getEmulator().paste("中文\nsecond");
        assertEquals("\033[200~中文\rsecond\033[201~", input.toString());
    }

    @Test public void resizesExternalPtyAndKeepsScrollbackBounded() {
        session.updateSize(40, 10, 8, 16);
        assertEquals(40, columns);
        assertEquals(10, rows);
        for (int i = 0; i < 2500; i++) session.append("row" + i + "\r\n");
        assertTrue(session.getEmulator().getScreen().getActiveTranscriptRows() <= 2000);
        assertFalse(session.getEmulator().getScreen().getTranscriptText().contains("row0\n"));
        assertTrue(session.getEmulator().getScreen().getTranscriptText().contains("row2499"));
    }
}
