import codecs
import errno
import fcntl
import json
import os
import pty
import select
import secrets
import signal
import struct
import sys
import termios
import time


MAX_OUTPUT_BATCH_BYTES = 65536


def emit(kind, **fields):
    print(json.dumps(dict(type=kind, **fields), ensure_ascii=True), flush=True)


def drain_nonblocking(descriptor, limit=MAX_OUTPUT_BATCH_BYTES):
    batch = bytearray()
    eof = False
    while len(batch) < limit:
        try:
            chunk = os.read(descriptor, limit - len(batch))
        except BlockingIOError:
            break
        except OSError as error:
            if error.errno in (errno.EAGAIN, errno.EWOULDBLOCK):
                break
            if error.errno == errno.EIO:
                eof = True
                break
            raise
        if not chunk:
            eof = True
            break
        batch.extend(chunk)
    return bytes(batch), eof


def resize(descriptor, columns, rows):
    size = struct.pack('HHHH', max(2, min(500, rows)), max(2, min(500, columns)), 0, 0)
    fcntl.ioctl(descriptor, termios.TIOCSWINSZ, size)


def run():
    os.chdir(sys.argv[1] if len(sys.argv) > 1 else '/root')
    ready_token = 'codex-ready-' + secrets.token_hex(12)
    ready_marker = ('\x1b]777;' + ready_token + '\x07').encode('ascii')
    child, master = pty.fork()
    if child == 0:
        os.environ['TERM'] = 'xterm-256color'
        os.environ['COLORTERM'] = 'truecolor'
        os.environ['PS1'] = r'\[\033[32m\]\w\[\033[0m\] $ '
        os.environ['PS2'] = '> '
        # A PTY fork alone does not mean Bash has finished changing its terminal
        # modes. Release keyboard input only after its first prompt hook runs.
        os.environ['PROMPT_COMMAND'] = "printf '\\033]777;" + ready_token + "\\007'; unset PROMPT_COMMAND"
        os.execv('/bin/bash', ['/bin/bash', '--noprofile', '--norc', '-i'])
    os.set_blocking(master, False)
    resize(master, 80, 24)
    decoder = codecs.getincrementaldecoder('utf-8')('replace')
    incoming = bytearray()
    pending = bytearray()
    closing = None
    master_open = True
    startup = bytearray()
    ready = False

    def output(chunk):
        nonlocal ready
        if not ready:
            startup.extend(chunk)
            marker_index = startup.find(ready_marker)
            if marker_index < 0:
                if len(startup) > 65536:
                    raise ValueError('Shell did not reach its first prompt')
                return
            chunk = bytes(startup[:marker_index] + startup[marker_index + len(ready_marker):])
            startup.clear()
            ready = True
            emit('ready', cwd=os.getcwd())
        text = decoder.decode(chunk)
        if text:
            emit('output', data=text)
    try:
        while True:
            waited, status = os.waitpid(child, os.WNOHANG)
            if waited:
                if master_open:
                    while True:
                        try:
                            chunk = os.read(master, 4096)
                            if not chunk:
                                break
                            output(chunk)
                        except OSError:
                            break
                if startup:
                    emit('output', data=decoder.decode(startup))
                tail = decoder.decode(b'', final=True)
                if tail:
                    emit('output', data=tail)
                emit('exit', code=os.waitstatus_to_exitcode(status))
                child = None
                return
            if closing is not None and time.monotonic() > closing:
                os.killpg(child, signal.SIGKILL)
                closing = time.monotonic() + 2
            readers = ([master] if master_open else []) + ([sys.stdin.fileno()] if closing is None else [])
            readable, writable, _ = select.select(readers, [master] if pending and master_open else [], [], 0.1)
            if master in writable:
                try:
                    written = os.write(master, pending)
                    del pending[:written]
                except BlockingIOError:
                    pass
                except OSError as error:
                    if error.errno != errno.EIO:
                        raise
                    pending.clear()
                    master_open = False
            if master in readable:
                batch, eof = drain_nonblocking(master)
                if batch:
                    output(batch)
                if eof:
                    master_open = False
            if sys.stdin.fileno() in readable:
                chunk = os.read(sys.stdin.fileno(), 65536)
                if not chunk:
                    os.killpg(child, signal.SIGHUP)
                    closing = time.monotonic() + 2
                    continue
                incoming.extend(chunk)
                if len(incoming) > 262144:
                    raise ValueError('Terminal input frame is too large')
                while b'\n' in incoming:
                    line, _, remaining = incoming.partition(b'\n')
                    incoming[:] = remaining
                    message = json.loads(line)
                    kind = message.get('type')
                    if kind == 'input':
                        pending.extend(message.get('data', '').encode('utf-8'))
                    elif kind == 'resize':
                        resize(master, int(message.get('columns', 80)), int(message.get('rows', 24)))
                    elif kind == 'close':
                        os.killpg(child, signal.SIGHUP)
                        closing = time.monotonic() + 2
    finally:
        os.close(master)
        if child is not None:
            try:
                os.killpg(child, signal.SIGKILL)
            except ProcessLookupError:
                pass
            os.waitpid(child, 0)


if __name__ == '__main__':
    try:
        run()
    except Exception as error:
        emit('error', message=str(error))
        sys.exit(1)
