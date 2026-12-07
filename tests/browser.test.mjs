import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { mkdtemp, writeFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { browserTools, callBrowserTool } from '../runtime/browser.mjs';
import { handleToolRequest } from '../runtime/local-tools.mjs';

async function fixture(t, handler) {
  const directory = await mkdtemp(join(tmpdir(), 'android-browser-'));
  const tokenFile = join(directory, 'token');
  await writeFile(tokenFile, 'ab'.repeat(32));
  const server = http.createServer(handler);
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  t.after(async () => { server.closeAllConnections(); await new Promise(resolve => server.close(resolve)); await rm(directory, { recursive: true }); });
  return { CODEX_ANDROID_BROWSER_ENDPOINT: `http://127.0.0.1:${server.address().port}`, CODEX_ANDROID_BROWSER_TOKEN_FILE: tokenFile };
}

test('browser MCP tools are advertised for interactive rendering and return fresh snapshots', async t => {
  const seen = [];
  const env = await fixture(t, async (req, res) => {
    assert.equal(req.url, '/command');
    assert.equal(req.headers.authorization, `Bearer ${'ab'.repeat(32)}`);
    assert.equal(req.headers.origin, undefined);
    let body = ''; for await (const chunk of req) body += chunk;
    const args = JSON.parse(body); seen.push(args);
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ tab_id: 'tab-1', snapshot_id: 'snapshot-2', text: 'Hello 中文', elements: [{ ref: 'r1', name: 'Continue' }] }));
  });
  const response = await callBrowserTool('browser_click', { tab_id: 'tab-1', ref: 'r1', snapshot_id: 'snapshot-1' }, env);
  assert.equal(response.snapshot_id, 'snapshot-2');
  assert.equal(response.text, 'Hello 中文');
  assert.equal(seen[0].action, 'click');
  const list = await handleToolRequest({ jsonrpc: '2.0', id: 1, method: 'tools/list' });
  for (const tool of browserTools) assert.ok(list.result.tools.some(entry => entry.name === tool.name));
});

test('browser input validation blocks invented targets, invalid actions, coordinates and remote control endpoints', async () => {
  const cases = [
    ['browser_click', { ref: 'r1' }], ['browser_click', {}], ['browser_click', { x: NaN, y: 1 }],
    ['browser_type', { ref: 'r1', snapshot_id: 's1', text: 5 }], ['browser_type', { ref: 'r1', snapshot_id: 's1', text: 'x'.repeat(100001) }],
    ['browser_navigate', {}], ['browser_tabs', { operation: 'close' }], ['browser_press_key', { key: 'DeleteEverything' }],
    ['browser_snapshot', { javascript: 'anything' }], ['browser_scroll', { y: 10001 }],
  ];
  for (const [name, args] of cases) await assert.rejects(callBrowserTool(name, args));
  await assert.rejects(callBrowserTool('browser_tabs', {}, { CODEX_ANDROID_BROWSER_ENDPOINT: 'https://remote.test' }), /loopback/);
});

test('browser propagates stale-reference failures and rejects redirects without forwarding the token', async t => {
  let remoteRequests = 0;
  const remote = http.createServer((_req, res) => { remoteRequests++; res.end('{}'); });
  await new Promise(resolve => remote.listen(0, '127.0.0.1', resolve));
  t.after(() => new Promise(resolve => remote.close(resolve)));
  const env = await fixture(t, (req, res) => {
    if (req.headers['x-unused']) return;
    res.writeHead(400, { 'Content-Type': 'application/json' }); res.end('{"error":"Snapshot expired. Read again."}');
  });
  await assert.rejects(callBrowserTool('browser_click', { ref: 'r1', snapshot_id: 'old' }, env), /Snapshot expired/);
  const redirect = await fixture(t, (_req, res) => { res.writeHead(302, { Location: `http://127.0.0.1:${remote.address().port}` }); res.end(); });
  await assert.rejects(callBrowserTool('browser_tabs', {}, redirect));
  assert.equal(remoteRequests, 0);
});

test('screenshots use MCP image content without duplicating base64 into text or structured metadata', async t => {
  const png = 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQIHWP4z8DwHwAFgAI/ScLbtAAAAABJRU5ErkJggg==';
  const env = await fixture(t, (_req, res) => { res.end(JSON.stringify({ data: png, mime_type: 'image/png', width: 1, height: 1, tab_id: 't1' })); });
  const old = Object.fromEntries(Object.keys(env).map(key => [key, process.env[key]]));
  Object.assign(process.env, env);
  t.after(() => { for (const [key, value] of Object.entries(old)) if (value === undefined) delete process.env[key]; else process.env[key] = value; });
  const response = await handleToolRequest({ jsonrpc: '2.0', id: 1, method: 'tools/call', params: { name: 'browser_screenshot', arguments: {} } });
  assert.equal(response.result.isError, false);
  assert.equal(response.result.content[1].type, 'image');
  assert.equal(response.result.content[1].data, png);
  assert.ok(!JSON.stringify(response.result.structuredContent).includes(png));
  assert.ok(!response.result.content[0].text.includes(png));
});
