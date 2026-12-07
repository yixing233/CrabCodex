# Terminal components

The Java emulator, renderer, keyboard/IME, gestures and text selection
sources are from termux/termux-app v0.118.3, commit
`5b657c6adf4304e5198951ce815fe0205dcac29c`. `upstream.json` records each source
path and SHA-256. Upstream's `LICENSE.md` identifies these two libraries as its
Apache-2.0 exception, derived from Jack Palevich's Android Terminal Emulator.
The Apache license text is retained in `LICENSE-APACHE-2.0.txt`.

Local patches: `TerminalView.onCreateInputConnection` includes `TYPE_CLASS_TEXT`
when character input is enforced, so Android IMEs receive a valid text class
and can compose Chinese input. The hashes in `upstream.json` describe the
original downloaded files before local patches. `TerminalView` also exposes
resize suspension so IME animations can keep the current terminal grid and
commit its final size once, after layout settles.

Upstream `TerminalSession`, `JNI` and `ByteQueue` are deliberately excluded.
`terminal/src/main/java/com/termux/terminal/TerminalSession.java` is our external
transport adapter, using the existing Python/PRoot PTY rather than starting a
second native process. Only the emulator/view libraries are included; the
Termux app and termux-shared sources are not bundled.
