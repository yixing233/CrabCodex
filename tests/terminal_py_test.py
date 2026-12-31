import errno
import fcntl
import json
import os
import select
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "runtime"))
import terminal  # noqa: E402

F_SETPIPE_SZ = getattr(fcntl, "F_SETPIPE_SZ", 1031)


def _write_all_with_timeout(fd, data, timeout=5.0):
    view = memoryview(data)
    offset = 0
    deadline = time.monotonic() + timeout
    while offset < len(view):
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise TimeoutError(f"Timed out writing to fd after {offset}/{len(view)} bytes")
        _, writable, _ = select.select([], [fd], [], remaining)
        if not writable:
            raise TimeoutError(f"Timed out waiting for writable fd after {offset}/{len(view)} bytes")
        try:
            written = os.write(fd, view[offset:])
        except BlockingIOError:
            continue
        except OSError as error:
            if error.errno in (errno.EAGAIN, errno.EWOULDBLOCK):
                continue
            raise
        if written <= 0:
            raise OSError("os.write returned 0 bytes")
        offset += written


class TerminalPyBatchingTest(unittest.TestCase):
    def _run_concurrent_drain(self, payload_size, limit, pipe_size=None, timeout=5.0):
        read_fd, write_fd = os.pipe()
        writer_closed = False
        writer_error = []
        writer = None
        try:
            if pipe_size is not None:
                try:
                    fcntl.fcntl(write_fd, F_SETPIPE_SZ, pipe_size)
                except OSError as error:
                    self.skipTest(f"F_SETPIPE_SZ({pipe_size}) unsupported: {error}")

            os.set_blocking(read_fd, False)
            os.set_blocking(write_fd, False)
            payload = b"a" * payload_size

            def produce():
                nonlocal writer_closed
                try:
                    _write_all_with_timeout(write_fd, payload, timeout=timeout)
                except BaseException as error:  # pragma: no cover - surfaced in main thread
                    writer_error.append(error)
                finally:
                    os.close(write_fd)
                    writer_closed = True

            writer = threading.Thread(target=produce, daemon=True)
            writer.start()

            received = bytearray()
            eof = False
            deadline = time.monotonic() + timeout
            while not eof:
                remaining = deadline - time.monotonic()
                self.assertGreater(remaining, 0, "Timed out draining pipe")
                ready, _, _ = select.select([read_fd], [], [], remaining)
                self.assertTrue(ready, "Timed out waiting for readable pipe")
                batch, eof = terminal.drain_nonblocking(read_fd, limit=limit)
                self.assertLessEqual(len(batch), limit)
                received.extend(batch)

            writer.join(timeout=timeout)
            self.assertFalse(writer.is_alive(), "Producer thread did not finish before timeout")
            if writer_error:
                raise writer_error[0]

            self.assertEqual(bytes(received), payload)
            tail, eof_after = terminal.drain_nonblocking(read_fd, limit=limit)
            self.assertEqual(tail, b"")
            self.assertTrue(eof_after)
        finally:
            os.close(read_fd)
            if writer is not None:
                writer.join(timeout=1.0)
            if not writer_closed:
                try:
                    os.close(write_fd)
                except OSError:
                    pass

    def test_drain_nonblocking_returns_single_byte_immediately(self):
        read_fd, write_fd = os.pipe()
        try:
            os.set_blocking(read_fd, False)
            os.set_blocking(write_fd, False)
            _write_all_with_timeout(write_fd, b"x", timeout=2.0)
            start = time.monotonic()
            data, eof = terminal.drain_nonblocking(read_fd)
            elapsed = time.monotonic() - start
            self.assertEqual(data, b"x")
            self.assertFalse(eof)
            self.assertLess(elapsed, 0.5)
        finally:
            os.close(read_fd)
            os.close(write_fd)

    def test_drain_nonblocking_caps_batch_at_limit_and_reports_eof(self):
        # Deterministic exact-limit cap check with <= PIPE_BUF (4096 bytes) payload.
        read_fd, write_fd = os.pipe()
        try:
            os.set_blocking(read_fd, False)
            os.set_blocking(write_fd, False)
            _write_all_with_timeout(write_fd, b"b" * 2560, timeout=2.0)
            os.close(write_fd)
            write_fd = -1

            first, eof1 = terminal.drain_nonblocking(read_fd, limit=1024)
            self.assertEqual(first, b"b" * 1024)
            self.assertFalse(eof1)

            second, eof2 = terminal.drain_nonblocking(read_fd, limit=1024)
            self.assertEqual(second, b"b" * 1024)
            self.assertFalse(eof2)

            third, eof3 = terminal.drain_nonblocking(read_fd, limit=1024)
            self.assertEqual(third, b"b" * 512)

            fourth, eof4 = terminal.drain_nonblocking(read_fd, limit=1024)
            self.assertEqual(fourth, b"")
            self.assertTrue(eof3 or eof4)
        finally:
            os.close(read_fd)
            if write_fd >= 0:
                os.close(write_fd)

        # Concurrent producer for > PIPE_BUF payloads so small pipes never deadlock.
        self._run_concurrent_drain(payload_size=32768, limit=16384)

    def test_drain_nonblocking_handles_small_pipe_capacity_without_deadlock(self):
        self._run_concurrent_drain(payload_size=32768, limit=16384, pipe_size=8192)
        self._run_concurrent_drain(payload_size=32768, limit=4096, pipe_size=8192)

    def test_pty_batches_burst_output_and_echoes_single_char_immediately(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            proc = subprocess.Popen(
                [sys.executable, "-u", str(ROOT / "runtime" / "terminal.py"), tmpdir],
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                bufsize=0,
            )
            try:
                stdout_fd = proc.stdout.fileno()
                stdin_fd = proc.stdin.fileno()
                os.set_blocking(stdin_fd, False)
                read_buf = bytearray()

                def send_event(payload, timeout=5.0):
                    encoded = (json.dumps(payload) + "\n").encode("utf-8")
                    _write_all_with_timeout(stdin_fd, encoded, timeout=timeout)

                def read_event(timeout=5.0):
                    deadline = time.monotonic() + timeout
                    while True:
                        newline = read_buf.find(b"\n")
                        if newline != -1:
                            line = bytes(read_buf[:newline])
                            del read_buf[: newline + 1]
                            return json.loads(line.decode("utf-8"))
                        remaining = deadline - time.monotonic()
                        self.assertGreater(remaining, 0, "Timed out waiting for terminal.py event")
                        ready, _, _ = select.select([stdout_fd], [], [], remaining)
                        self.assertTrue(ready, "Timed out waiting for terminal.py event")
                        chunk = os.read(stdout_fd, 65536)
                        self.assertTrue(chunk, "Unexpected EOF from terminal.py")
                        read_buf.extend(chunk)

                # Wait for ready event and initial prompt.
                while True:
                    event = read_event()
                    if event["type"] == "ready":
                        break

                # Interactive single-character echo must arrive immediately without waiting for a full batch.
                echo_start = time.monotonic()
                send_event({"type": "input", "data": "z"})
                echo_buf = ""
                while "z" not in echo_buf:
                    event = read_event(timeout=2.0)
                    if event["type"] == "output":
                        echo_buf += event["data"]
                echo_latency = time.monotonic() - echo_start
                self.assertLess(echo_latency, 2.0, f"Single-char echo took too long: {echo_latency:.3f}s")

                # Clear line and run a ~600 KB burst (`seq 1 100000`). Split the sentinel
                # in printf so the echoed command line does not match before output completes.
                send_event({"type": "input", "data": "\u0003seq 1 100000; printf 'BURST-%s\\n' 'DONE'\r"})

                output_frames = 0
                total_chars = 0
                max_frame_chars = 0
                tail = ""
                deadline = time.monotonic() + 15.0
                while "BURST-DONE" not in tail:
                    remaining = deadline - time.monotonic()
                    self.assertGreater(remaining, 0, "Timed out waiting for BURST_DONE")
                    event = read_event(timeout=remaining)
                    if event["type"] == "output":
                        data = event["data"]
                        output_frames += 1
                        total_chars += len(data)
                        max_frame_chars = max(max_frame_chars, len(data))
                        tail = (tail + data)[-1024:]

                # At 4 KB per frame, ~600 KB would take ~150+ frames; with 64 KB batching we should see
                # frames larger than 4096 bytes and significantly fewer frames than naive 4 KB reads.
                naive_4k_frames = total_chars / 4096.0
                self.assertGreater(max_frame_chars, 4096, f"Expected batched frame > 4096 chars, got {max_frame_chars}")
                self.assertLess(
                    output_frames,
                    naive_4k_frames * 0.75,
                    f"Expected fewer JSON frames than 4 KB baseline: frames={output_frames}, total_chars={total_chars}",
                )

                send_event({"type": "close"})
                proc.wait(timeout=5)
            finally:
                if proc.poll() is None:
                    proc.kill()
                    proc.wait(timeout=5)
                for stream in (proc.stdin, proc.stdout, proc.stderr):
                    if stream is not None:
                        stream.close()


if __name__ == "__main__":
    unittest.main()
