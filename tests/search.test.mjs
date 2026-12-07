import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { mkdtemp, writeFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join, dirname, basename } from 'node:path';
import { fileURLToPath } from 'node:url';
import { searchProviders, searchWeb, validateSearchConfig } from '../runtime/search.mjs';
import { callSearchTool } from '../runtime/search-tool.mjs';
import { startBridge } from '../runtime/bridge.mjs';
import { providerOptions } from '../runtime/provider.mjs';

const apiKey = 'search-fixture-secret';
const token = 'ab'.repeat(32);
async function serve(t, handler) {
  const server = http.createServer(handler);
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  t.after(() => new Promise(resolve => { server.closeAllConnections(); server.close(resolve); }));
  return `http://127.0.0.1:${server.address().port}`;
}
const config = (provider, endpoint) => ({ enabled: true, revision: 'search-fixture',
  providers: [{ provider, endpoint, apiKey, maxResults: 3 }] });
const chain = (...providers) => ({ enabled: true, revision: 'search-fixture',
  providers: providers.map(provider => ({ provider, apiKey, maxResults: 3 })) });

for (const provider of Object.keys(searchProviders)) {
  test(`${provider} search authenticates using its own API contract and normalizes bounded results`, async t => {
    const endpoint = await serve(t, async (req, res) => {
      const url = new URL(req.url, 'http://localhost');
      let raw = ''; for await (const chunk of req) raw += chunk;
      if (provider === 'brave') {
        assert.equal(req.method, 'GET');
        assert.equal(req.headers['x-subscription-token'], apiKey);
        assert.equal(url.searchParams.get('q'), '中文 search & tools');
        assert.equal(url.searchParams.get('count'), '2');
        assert.equal(url.searchParams.get('text_decorations'), 'false');
        assert.equal(req.headers.authorization, undefined);
        assert.equal(raw, '');
      } else {
        assert.equal(req.method, 'POST');
        const data = JSON.parse(raw);
        if (provider === 'tavily') {
          assert.equal(req.headers.authorization, `Bearer ${apiKey}`);
          assert.deepEqual(data, { query: '中文 search & tools', max_results: 2, search_depth: 'basic', include_answer: false, include_raw_content: false });
        } else if (provider === 'serper') {
          assert.equal(req.headers['x-api-key'], apiKey);
          assert.deepEqual(data, { q: '中文 search & tools', num: 10 });
        } else {
          assert.equal(req.headers['x-api-key'], apiKey);
          assert.deepEqual(data, { query: '中文 search & tools', numResults: 2, type: 'auto', contents: { highlights: true } });
        }
      }
      const entry = { title: `Result ${apiKey}`, url: 'https://example.test/result', link: 'https://example.test/result',
        ...(provider === 'brave' ? { description: 'snippet' } : provider === 'serper' ? { snippet: 'snippet' } :
          provider === 'exa' ? { highlights: ['snippet'], publishedDate: '2026-12-07', score: 0.9 } : { content: 'snippet' }) };
      const entries = [{ url: 'file:///root/token' }, entry, entry, { ...entry, url: 'https://example.test/long', link: 'https://example.test/long',
        content: 'x'.repeat(5000) }, { ...entry, url: 'https://example.test/third', link: 'https://example.test/third' }];
      const result = provider === 'brave' ? { web: { results: entries } } : provider === 'serper' ? { organic: entries } : { results: entries };
      res.writeHead(200, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(result));
    });
    const result = await searchWeb(config(provider, endpoint), { query: ' 中文 search & tools ', max_results: 2 });
    assert.equal(result.provider, provider);
    assert.equal(result.results.length, 2);
    assert.equal(result.results[0].url, 'https://example.test/result');
    assert.equal(result.results[0].snippet, 'snippet');
    assert.equal(result.results[1].snippet.length, 2000);
    assert.equal(result.truncated, true);
    assert.ok(!JSON.stringify(result).includes(apiKey));
  });
}

test('search validates settings and arguments before sending any requests', async () => {
  const single = provider => ({ provider, endpoint: undefined, apiKey, maxResults: 3 });
  for (const override of [{ provider: 'unknown' }, { provider: '__proto__' }, { endpoint: 'file:///root/key' },
    { endpoint: 'http://remote.example/search' }, { endpoint: 'https://user:key@example.test' }, { endpoint: 'https://example.test?key=x' },
    { endpoint: 'https://example.test#key' }, { apiKey: 'key\nsecret' }, { maxResults: 0 }, { maxResults: 11 }]) {
    assert.throws(() => validateSearchConfig({ enabled: true, providers: [{ ...single('tavily'), ...override }] }), /Invalid search/);
  }
  for (const invalid of [{ enabled: 'true', providers: [single('tavily')] }, { enabled: true, providers: [] }, { enabled: true, providers: {} }, { enabled: true },
    { enabled: true, providers: [single('tavily'), single('tavily')] }]) {
    assert.throws(() => validateSearchConfig(invalid), /Invalid search/);
  }
  assert.deepEqual(validateSearchConfig(chain('exa', 'tavily')).providers.map(entry => entry.provider), ['exa', 'tavily']);
  for (const args of [null, [], {}, { query: ' ' }, { query: 'x'.repeat(601) }, { query: 'x', max_results: 0 },
    { query: 'x', max_results: 1.5 }, { query: 'x', apiKey }, { query: 'x', provider: 'exa' }]) {
    await assert.rejects(searchWeb(config('tavily'), args), /Expected a search/);
  }
  await assert.rejects(searchWeb({}, { query: 'x' }), /disabled/);
  await assert.rejects(searchWeb(config('brave'), { query: 'a '.repeat(76) }), /75 words/);
  for (const provider of Object.keys(searchProviders)) assert.equal(validateSearchConfig(config(provider)).providers[0].endpoint, searchProviders[provider]);
});

test('search falls back through the saved priority order and reports every attempt', async t => {
  const calls = [];
  const endpoint = await serve(t, (req, res) => {
    const path = new URL(req.url, 'http://localhost').pathname;
    calls.push(path);
    if (path === '/tavily') { res.writeHead(401); res.end('{}'); return; }
    if (path === '/brave') { res.writeHead(500); res.end('{}'); return; }
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(path === '/serper'
      ? JSON.stringify({ organic: [{ title: 'fallback', link: 'https://example.test/fallback', snippet: 'serper answered' }] })
      : JSON.stringify({ results: [{ title: 'fallback', url: 'https://example.test/fallback', content: 'exa answered' }] }));
  });
  const settings = { enabled: true, revision: 'search-fixture', providers: [
    { provider: 'tavily', endpoint: `${endpoint}/tavily`, apiKey, maxResults: 3 },
    { provider: 'brave', endpoint: `${endpoint}/brave`, apiKey, maxResults: 3 },
    { provider: 'serper', endpoint: `${endpoint}/serper`, apiKey, maxResults: 3 },
    { provider: 'exa', endpoint: `${endpoint}/exa`, apiKey, maxResults: 3 }] };
  const result = await searchWeb(settings, { query: 'fallback fixture' });
  assert.deepEqual(calls, ['/tavily', '/brave', '/serper']);
  assert.equal(result.provider, 'serper');
  assert.equal(result.results[0].snippet, 'serper answered');
  assert.deepEqual(result.attempts.map(attempt => attempt.provider), ['tavily', 'brave']);
  assert.match(result.attempts[0].error, /authentication/);
  assert.match(result.attempts[1].error, /HTTP 500/);
  assert.ok(!JSON.stringify(result).includes(apiKey));
  // The first healthy provider wins and later entries are never contacted.
  calls.length = 0;
  const healthy = { ...settings, providers: [settings.providers[2], settings.providers[0]] };
  assert.equal((await searchWeb(healthy, { query: 'x' })).provider, 'serper');
  assert.deepEqual(calls, ['/serper']);
  // Every provider failing surfaces each reason without leaking credentials.
  await assert.rejects(searchWeb({ ...settings, providers: settings.providers.slice(0, 2) }, { query: 'x' }), error => {
    assert.match(error.message, /every configured provider/);
    assert.match(error.message, /tavily: .*authentication/);
    assert.match(error.message, /brave: .*HTTP 500/);
    assert.ok(!error.message.includes(apiKey));
    return true;
  });
  // A provider-specific query limit only skips that provider.
  const words = { query: 'a '.repeat(76) };
  const braveFirst = await searchWeb({ ...settings, providers: [settings.providers[1], settings.providers[2]] }, words);
  assert.equal(braveFirst.provider, 'serper');
  assert.match(braveFirst.attempts[0].error, /75 words/);
});

test('search shares one time budget across the fallback chain', async () => {
  let clock = 0;
  const fetchImpl = async () => { clock += 5000; return new Response('{}', { status: 500 }); };
  await assert.rejects(searchWeb(chain('tavily', 'brave', 'serper', 'exa'), { query: 'x' },
    { fetchImpl, budgetMs: 9000, now: () => clock }), error => {
    assert.match(error.message, /tavily: .*HTTP 500/);
    assert.match(error.message, /brave: .*HTTP 500/);
    assert.match(error.message, /budget exhausted/);
    assert.ok(!error.message.includes('exa'));
    return true;
  });
});

test('search isolates upstream errors and rejects redirects, malformed JSON and oversized streams', async t => {
  let redirected = false;
  const endpoint = await serve(t, (req, res) => {
    if (req.url === '/target') redirected = true;
    if (req.url === '/large') { res.end(JSON.stringify({ results: [], secret: 'x'.repeat(1024 * 1024) })); return; }
    if (req.url === '/invalid') { res.end(apiKey); return; }
    if (req.url === '/format') { res.end('{}'); return; }
    res.writeHead(Number(req.url.slice(1)), { Location: '/target' }); res.end(apiKey);
  });
  for (const [path, expected] of [['401', /authentication/], ['403', /authentication/], ['429', /quota/], ['500', /HTTP 500/],
    ['302', /redirect rejected/], ['large', /1 MiB/], ['invalid', /invalid JSON/], ['format', /unexpected result/]]) {
    await assert.rejects(searchWeb(config('tavily', `${endpoint}/${path}`), { query: 'x' }), error => {
      assert.match(error.message, expected); assert.ok(!error.message.includes(apiKey)); return true;
    });
  }
  assert.equal(redirected, false);
});

test('search accepts empty result sets and honors saved count', async () => {
  for (const [provider, value] of [['brave', { type: 'search' }], ['serper', { searchParameters: { q: 'x' } }],
    ['tavily', { results: [] }], ['exa', { results: [] }]]) {
    const result = await searchWeb(config(provider), { query: 'x' }, { fetchImpl: async (url, options) => {
      if (provider === 'brave') assert.equal(url.searchParams.get('count'), '3');
      if (provider === 'tavily') assert.equal(JSON.parse(options.body).max_results, 3);
      return new Response(JSON.stringify(value));
    } });
    assert.deepEqual(result.results, []);
  }
});

test('search times out and strips network exception details', async () => {
  await assert.rejects(searchWeb(config('tavily'), { query: 'x' }, { fetchImpl: async () => { throw new TypeError(apiKey); } }), /network request failed/);
  await assert.rejects(searchWeb(config('tavily'), { query: 'x' }, { timeoutMs: 10,
    fetchImpl: async (url, { signal }) => new Promise((resolve, reject) => signal.addEventListener('abort', () => reject(signal.reason))) }), /timed out/);
});

test('authenticated search broker supports live changes without exposing keys to health, events or CLI', async t => {
  const endpoint = await serve(t, (req, res) => res.end(JSON.stringify({ results: [{ title: 'broker fixture', url: 'https://example.test', content: 'search-ok' }] })));
  const bridge = await startBridge({ token, port: 0, command: process.execPath,
    args: [fileURLToPath(new URL('./fake-codex.mjs', import.meta.url))] });
  t.after(() => bridge.close());
  const url = `http://127.0.0.1:${bridge.port}`;
  const request = (path, body, headers = {}) => fetch(`${url}${path}`, { method: body ? 'POST' : 'GET',
    headers: { Authorization: `Bearer ${token}`, ...headers }, body: body ? JSON.stringify(body) : undefined });
  assert.equal((await request('/search', { query: 'x' }, { Authorization: '' })).status, 401);
  assert.equal((await request('/search/config', config('tavily', endpoint), { Origin: 'https://example.test' })).status, 401);
  assert.equal((await request('/search/config', config('unknown', endpoint))).status, 400);
  assert.match(await (await request('/search', { query: 'x' })).text(), /disabled/);
  const initialSession = (await (await request('/health')).json()).session;
  assert.equal((await request('/search/config', config('tavily', endpoint))).status, 200);
  const home = await mkdtemp(join(tmpdir(), 'codex-search-test-'));
  t.after(() => {
    assert.equal(dirname(home), tmpdir());
    assert.ok(basename(home).startsWith('codex-search-test-'));
    return rm(home, { recursive: true, force: true });
  });
  const tokenFile = join(home, 'token'); await writeFile(tokenFile, token);
  const environment = { CODEX_ANDROID_SEARCH_ENDPOINT: url, CODEX_ANDROID_SEARCH_TOKEN_FILE: tokenFile };
  const result = await callSearchTool({ query: 'x' }, environment);
  assert.equal(result.results[0].snippet, 'search-ok');
  const health = await (await request('/health')).json();
  assert.equal(health.session, initialSession);
  assert.equal(health.searchRevision, 'search-fixture');
  assert.ok(!JSON.stringify(health).includes(apiKey));
  assert.ok(!(await (await request('/events?after=0')).text()).includes(apiKey));
  for (const provider of [{}, { id: 'android_' + 'c'.repeat(24), baseUrl: 'https://example.test', model: 'fixture', apiKey: 'model-key' }]) {
    const options = providerOptions({ ...provider, search: config('tavily', endpoint) }, {});
    assert.ok(!JSON.stringify(options.args).includes(apiKey));
    assert.ok(!JSON.stringify(options.env).includes(apiKey));
    assert.ok(!options.args.some(arg => arg.includes('mcp_servers')));
    assert.ok(options.args.includes('web_search="disabled"'));
  }
  await request('/search/config', { enabled: false, revision: 'disabled-again' });
  await assert.rejects(callSearchTool({ query: 'x' }, environment), /disabled/);
  await assert.rejects(callSearchTool({ query: 'x', apiKey }, environment), /Expected/);
  await assert.rejects(callSearchTool({ query: 'x' }, { ...environment, CODEX_ANDROID_SEARCH_ENDPOINT: 'https://remote.example' }), /loopback/);
});

test('search broker bounds concurrent provider requests', async t => {
  const releases = [];
  const endpoint = await serve(t, (req, res) => releases.push(() => res.end('{"results":[]}')));
  const bridge = await startBridge({ token, port: 0, command: process.execPath,
    args: [fileURLToPath(new URL('./fake-codex.mjs', import.meta.url))], searchConfig: config('tavily', endpoint) });
  t.after(() => bridge.close());
  const request = () => fetch(`http://127.0.0.1:${bridge.port}/search`, { method: 'POST',
    headers: { Authorization: `Bearer ${token}` }, body: '{"query":"x"}' });
  const first = [request(), request(), request()];
  for (let attempt = 0; releases.length < 3 && attempt < 100; attempt++) await new Promise(resolve => setTimeout(resolve, 10));
  assert.equal(releases.length, 3);
  assert.equal((await request()).status, 429);
  for (const release of releases) release();
  for (const response of await Promise.all(first)) assert.equal(response.status, 200);
});
