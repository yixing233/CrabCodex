package com.termux.terminal;

import android.util.Log;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/** External PTY adapter for the upstream view. All emulator access is on the UI thread. */
public final class TerminalSession extends TerminalOutput implements TerminalSessionClient {
    public interface Transport {
        void input(String text);
        void resize(int columns, int rows);
    }

    private final Transport transport;
    private final Object lock;
    private final TerminalEmulator emulator;
    private Consumer<String> copy;
    private Runnable paste;

    public TerminalSession(Transport transport) {
        this(transport, new Object());
    }

    public TerminalSession(Transport transport, Object lock) {
        this.transport = transport;
        this.lock = lock != null ? lock : new Object();
        emulator = new TerminalEmulator(this, 80, 24, 0, 0, 2000, this);
    }

    public TerminalEmulator getEmulator() { return emulator; }

    public void updateSize(int columns, int rows, int cellWidth, int cellHeight) {
        synchronized (lock) {
            emulator.resize(columns, rows, cellWidth, cellHeight);
        }
        transport.resize(columns, rows);
    }

    public void append(String text) {
        synchronized (lock) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            emulator.append(bytes, bytes.length);
        }
    }

    public void reset() {
        synchronized (lock) {
            // RIS returns from alternate screen and resets cursor, modes and color overrides.
            append("\033[?1049l\033c");
            emulator.getScreen().clearTranscript();
        }
    }

    @Override public void write(byte[] bytes, int offset, int count) {
        transport.input(new String(bytes, offset, count, StandardCharsets.UTF_8));
    }

    public void writeCodePoint(boolean prependEscape, int codePoint) {
        write((prependEscape ? "\033" : "") + new String(Character.toChars(codePoint)));
    }

    public void setClipboardCallbacks(Consumer<String> copy, Runnable paste) {
        this.copy = copy;
        this.paste = paste;
    }

    @Override public void onCopyTextToClipboard(String text) { if (copy != null) copy.accept(text); }
    @Override public void onPasteTextFromClipboard() { if (paste != null) paste.run(); }
    @Override public void titleChanged(String oldTitle, String newTitle) { }
    @Override public void onBell() { }
    @Override public void onColorsChanged() { }
    @Override public void onTextChanged(TerminalSession session) { }
    @Override public void onTitleChanged(TerminalSession session) { }
    @Override public void onSessionFinished(TerminalSession session) { }
    @Override public void onCopyTextToClipboard(TerminalSession session, String text) { onCopyTextToClipboard(text); }
    @Override public void onPasteTextFromClipboard(TerminalSession session) { onPasteTextFromClipboard(); }
    @Override public void onBell(TerminalSession session) { }
    @Override public void onColorsChanged(TerminalSession session) { }
    @Override public void onTerminalCursorStateChange(boolean state) { }
    @Override public Integer getTerminalCursorStyle() { return TerminalEmulator.TERMINAL_CURSOR_STYLE_BAR; }
    @Override public void logError(String tag, String message) { Log.e(tag, message); }
    @Override public void logWarn(String tag, String message) { Log.w(tag, message); }
    @Override public void logInfo(String tag, String message) { }
    @Override public void logDebug(String tag, String message) { }
    @Override public void logVerbose(String tag, String message) { }
    @Override public void logStackTraceWithMessage(String tag, String message, Exception error) { Log.e(tag, message, error); }
    @Override public void logStackTrace(String tag, Exception error) { Log.e(tag, "Terminal error", error); }
}
