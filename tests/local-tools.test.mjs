import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { callLocalTool, fetchText, handleToolRequest, localTools } from '../runtime/local-tools.mjs';

async function serve(t, handler) {
  const server = http.createServer(handler);
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  t.after(() => new Promise(resolve => { server.closeAllConnections(); server.close(resolve); }));
  return `http://127.0.0.1:${server.address().port}`;
}

test('local MCP negotiates its protocol and advertises only implemented tools', async () => {
  const request = (method, params) => handleToolRequest({ jsonrpc: '2.0', id: 1, method, params });
  assert.equal((await request('initialize', { protocolVersion: '2025-03-26' })).result.protocolVersion, '2025-03-26');
  assert.equal((await request('tools/list')).result.tools, localTools);
  assert.equal(await handleToolRequest({ jsonrpc: '2.0', method: 'notifications/initialized' }), null);
  assert.equal((await request('unknown')).error.code, -32601);
  assert.equal((await request('tools/call', { name: 'unknown' })).error.code, -32602);
  assert.equal((await handleToolRequest(null)).error.code, -32600);
});

test('clock tool validates IANA zones and returns consistent UTC and local timestamps', async () => {
  const value = await callLocalTool('get_current_time');
  assert.equal(value.timezone, 'Asia/Shanghai');
  assert.equal(Date.parse(value.utc), value.unixMs);
  assert.ok(value.local.includes('GMT+8'));
  assert.equal((await callLocalTool('get_current_time', { timezone: 'UTC' })).timezone, 'UTC');
  await assert.rejects(callLocalTool('get_current_time', { timezone: 'not/a-zone' }), /Invalid IANA/);
  await assert.rejects(callLocalTool('get_current_time', { timezone: 8 }), /Expected/);
  await assert.rejects(callLocalTool('get_current_time', { extra: true }), /Unexpected/);
});

test('web fetch preserves text, final URL, status and bounded output without provider credentials', async t => {
  const url = await serve(t, (req, res) => {
    assert.equal(req.headers.authorization, undefined);
    if (req.url === '/redirect') { res.writeHead(302, { Location: '/text' }); res.end(); return; }
    res.writeHead(req.url === '/missing' ? 404 : 200, { 'Content-Type': 'text/plain; charset=utf-8' });
    res.end('你好'.repeat(2000));
  });
  const result = await fetchText({ url: `${url}/redirect`, max_chars: 1000 });
  assert.equal(result.url, `${url}/text`);
  assert.equal(result.status, 200);
  assert.equal(result.text, '你好'.repeat(500));
  assert.equal(result.truncated, true);
  assert.equal((await fetchText({ url: `${url}/missing` })).status, 404);
});

test('web fetch validates inputs, binary content, oversized streams and redirect loops', async t => {
  const url = await serve(t, (req, res) => {
    if (req.url === '/loop') { res.writeHead(302, { Location: '/loop' }); res.end(); return; }
    res.writeHead(200, { 'Content-Type': req.url === '/binary' ? 'image/png' : 'text/plain' });
    res.end(req.url === '/large' ? 'x'.repeat(1024 * 1024 + 1) : 'text');
  });
  for (const value of ['file:///root/token', 'http://user:password@example.test']) {
    await assert.rejects(fetchText({ url: value }), /HTTP\(S\)/);
  }
  await assert.rejects(fetchText({ url, max_chars: 1 }), /max_chars/);
  await assert.rejects(fetchText({ url: `${url}/binary` }), /content type/);
  await assert.rejects(fetchText({ url: `${url}/large` }), /1 MiB/);
  await assert.rejects(fetchText({ url: `${url}/loop` }), /redirect/);
  const response = await handleToolRequest({ jsonrpc: '2.0', id: 2, method: 'tools/call', params: { name: 'web_fetch', arguments: { url: 'bad' } } });
  assert.equal(response.result.isError, true);
});

test('packaged MCP entrypoint speaks JSON-RPC over stdio and keeps stdout clean', async t => {
  const child = spawn(process.execPath, [fileURLToPath(new URL('../runtime/local-tools.mjs', import.meta.url))], { stdio: ['pipe', 'pipe', 'pipe'], windowsHide: true });
  t.after(() => child.kill());
  let output = '', errors = '';
  child.stdout.on('data', chunk => { output += chunk; });
  child.stderr.on('data', chunk => { errors += chunk; });
  const exited = new Promise(resolve => child.once('exit', resolve));
  child.stdin.end(['not-json', JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'initialize', params: { protocolVersion: '2025-11-25' } }),
    JSON.stringify({ jsonrpc: '2.0', method: 'notifications/initialized' }),
    JSON.stringify({ jsonrpc: '2.0', id: 2, method: 'tools/call', params: { name: 'get_current_time', arguments: { timezone: 'UTC' } } })].join('\n') + '\n');
  assert.equal(await exited, 0);
  assert.equal(errors, '');
  const messages = output.trim().split('\n').map(line => JSON.parse(line));
  assert.equal(messages.length, 3);
  assert.equal(messages[0].error.code, -32700);
  assert.equal(messages[2].result.structuredContent.timezone, 'UTC');
});
