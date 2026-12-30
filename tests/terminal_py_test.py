import json
import os
import select
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "runtime"))
import terminal  # noqa: E402


class TerminalPyBatchingTest(unittest.TestCase):
    def test_drain_nonblocking_returns_single_byte_immediately(self):
        read_fd, write_fd = os.pipe()
        try:
            os.set_blocking(read_fd, False)
            os.write(write_fd, b"x")
            start = time.monotonic()
            data, eof = terminal.drain_nonblocking(read_fd)
            elapsed = time.monotonic() - start
            self.assertEqual(data, b"x")
            self.assertFalse(eof)
            self.assertLess(elapsed, 0.05)
        finally:
            os.close(read_fd)
            os.close(write_fd)

    def test_drain_nonblocking_caps_batch_at_limit_and_reports_eof(self):
        read_fd, write_fd = os.pipe()
        try:
            os.set_blocking(read_fd, False)
            payload = b"a" * 32768
            os.write(write_fd, payload)
            os.close(write_fd)
            write_fd = -1

            first, eof1 = terminal.drain_nonblocking(read_fd, limit=16384)
            self.assertEqual(len(first), 16384)
            self.assertFalse(eof1)

            second, eof2 = terminal.drain_nonblocking(read_fd, limit=16384)
            self.assertEqual(len(second), 16384)

            third, eof3 = terminal.drain_nonblocking(read_fd, limit=16384)
            self.assertEqual(third, b"")
            self.assertTrue(eof2 or eof3)
        finally:
            os.close(read_fd)
            if write_fd >= 0:
                os.close(write_fd)

    def test_pty_batches_burst_output_and_echoes_single_char_immediately(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            proc = subprocess.Popen(
                [sys.executable, "-u", str(ROOT / "runtime" / "terminal.py"), tmpdir],
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
                bufsize=1,
            )
            try:
                def read_event(timeout=5.0):
                    ready, _, _ = select.select([proc.stdout], [], [], timeout)
                    self.assertTrue(ready, "Timed out waiting for terminal.py event")
                    line = proc.stdout.readline()
                    self.assertTrue(line, "Unexpected EOF from terminal.py")
                    return json.loads(line)

                # Wait for ready event and initial prompt.
                while True:
                    event = read_event()
                    if event["type"] == "ready":
                        break

                # Interactive single-character echo must arrive immediately without waiting for a full batch.
                echo_start = time.monotonic()
                proc.stdin.write(json.dumps({"type": "input", "data": "z"}) + "\n")
                proc.stdin.flush()
                echo_buf = ""
                while "z" not in echo_buf:
                    event = read_event(timeout=2.0)
                    if event["type"] == "output":
                        echo_buf += event["data"]
                echo_latency = time.monotonic() - echo_start
                self.assertLess(echo_latency, 1.0, f"Single-char echo took too long: {echo_latency:.3f}s")

                # Clear line and run a ~600 KB burst (`seq 1 100000`). Split the sentinel
                # in printf so the echoed command line does not match before output completes.
                proc.stdin.write(json.dumps({"type": "input", "data": "\u0003seq 1 100000; printf 'BURST-%s\\n' 'DONE'\r"}) + "\n")
                proc.stdin.flush()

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

                proc.stdin.write(json.dumps({"type": "close"}) + "\n")
                proc.stdin.flush()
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
