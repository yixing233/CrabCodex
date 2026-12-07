// Optional protocol smoke test. Uses an isolated home and never starts a model turn.
import { mkdtemp, mkdir, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join, resolve, sep } from 'node:path';
import assert from 'node:assert/strict';
import { startBridge } from '../runtime/bridge.mjs';
const temp = await mkdtemp(join(tmpdir(), 'codex-android-smoke-'));
const token = 'cd'.repeat(32);
let bridge;
try {
  await mkdir(join(temp, 'home'));
  bridge = await startBridge({ token, port: 0, command: process.argv[2] ?? 'codex', cwd: temp,
    env: { ...process.env, CODEX_HOME: join(temp, 'home') } });
  const rpc = async (method, params = {}) => {
    const response = await fetch(`http://127.0.0.1:${bridge.port}/rpc`, {
      method: 'POST', headers: { Authorization: `Bearer ${token}` }, body: JSON.stringify({ method, params }),
    });
    const body = await response.json();
    assert.equal(response.status, 200, JSON.stringify(body));
    return body.result;
  };
  const config = await rpc('config/read');
  assert.ok(config.config);
  const thread = await rpc('thread/start', { cwd: temp, ephemeral: true, approvalPolicy: 'untrusted', sandbox: 'read-only' });
  assert.ok(thread.thread.id);
  const history = await rpc('thread/list', { limit: 1 });
  assert.ok(Array.isArray(history.data));
  console.log('PASS: real Codex initialize, config/read, thread/start, thread/list; no model turn sent.');
} finally {
  await bridge?.close();
  // Only the freshly created temporary fixture is removed.
  await new Promise(resolve => setTimeout(resolve, 500));
  if (!resolve(temp).startsWith(resolve(tmpdir()) + sep + 'codex-android-smoke-')) throw new Error('Unexpected fixture path');
  await rm(temp, { recursive: true, force: true, maxRetries: 3, retryDelay: 300 });
}
