import http from 'node:http';
import https from 'node:https';
import { timingSafeEqual } from 'node:crypto';

export async function startProviderProxy(provider, apiKey) {
  const limits = new Map(provider.models.filter(model => model.maxOutputTokens != null).map(model => [model.id, model.maxOutputTokens]));
  const expected = Buffer.from(`Bearer ${apiKey}`);
  const upstreamRequests = new Set();
  const excludedHeaders = new Set(['host', 'connection', 'keep-alive', 'transfer-encoding', 'content-length', 'authorization', 'upgrade', 'proxy-authorization', 'proxy-authenticate', 'te', 'trailer']);
  const server = http.createServer(async (req, res) => {
    const fail = (status, message) => {
      if (res.destroyed || res.writableEnded) return;
      if (res.headersSent) { res.destroy(); return; }
      res.writeHead(status, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ error: { message } }));
    };
    const supplied = Buffer.from(req.headers.authorization ?? '');
    if (req.headers.origin || supplied.length !== expected.length || !timingSafeEqual(supplied, expected)) {
      fail(401, 'Authentication required'); return;
    }
    if (req.method !== 'POST' || !['/responses', '/responses/compact'].includes(req.url)) {
      fail(404, 'Unknown provider endpoint'); return;
    }
    try {
      if (req.headers['content-encoding'] && req.headers['content-encoding'] !== 'identity') {
        fail(415, 'Unsupported request encoding'); return;
      }
      const chunks = [];
      let size = 0;
      for await (const chunk of req) {
        size += chunk.length;
        if (size > 32 * 1024 * 1024) { fail(413, 'Provider request too large'); return; }
        chunks.push(chunk);
      }
      let data;
      try { data = JSON.parse(Buffer.concat(chunks).toString('utf8')); }
      catch { fail(400, 'Invalid provider request'); return; }
      if (!data || typeof data !== 'object' || Array.isArray(data)) { fail(400, 'Invalid provider request'); return; }
      const limit = limits.get(data.model);
      if (req.url === '/responses' && limit != null) {
        data.max_output_tokens = Number.isSafeInteger(data.max_output_tokens) && data.max_output_tokens > 0
          ? Math.min(data.max_output_tokens, limit) : limit;
      }
      const body = Buffer.from(JSON.stringify(data));
      const target = new URL(provider.baseUrl.replace(/\/+$/, '') + req.url);
      const connectionHeaders = new Set((req.headers.connection ?? '').toLowerCase().split(',').map(value => value.trim()));
      const headers = Object.fromEntries(Object.entries(req.headers).filter(([name]) => !excludedHeaders.has(name) && !connectionHeaders.has(name)));
      Object.assign(headers, { authorization: `Bearer ${apiKey}`, 'content-type': 'application/json', 'content-length': body.length });
      const upstream = (target.protocol === 'https:' ? https : http).request(target, { method: 'POST', headers }, response => {
        if (response.statusCode >= 300 && response.statusCode < 400) {
          response.resume(); fail(502, 'Provider redirect rejected'); return;
        }
        const hopHeaders = new Set((response.headers.connection ?? '').toLowerCase().split(',').map(value => value.trim()));
        const responseHeaders = Object.fromEntries(Object.entries(response.headers).filter(([name]) => !excludedHeaders.has(name) && !hopHeaders.has(name)));
        res.writeHead(response.statusCode, responseHeaders);
        response.on('error', () => res.destroy());
        response.pipe(res);
      });
      upstreamRequests.add(upstream);
      upstream.on('close', () => upstreamRequests.delete(upstream));
      upstream.on('error', () => fail(502, 'Provider connection failed'));
      upstream.setTimeout(300_000, () => upstream.destroy());
      res.once('close', () => upstream.destroy());
      upstream.end(body);
    } catch { fail(502, 'Provider request failed'); }
  });
  await new Promise((resolve, reject) => { server.once('error', reject); server.listen(0, '127.0.0.1', resolve); });
  return {
    baseUrl: `http://127.0.0.1:${server.address().port}`,
    close: async () => {
      for (const request of upstreamRequests) request.destroy();
      server.closeAllConnections();
      await new Promise(resolve => server.close(resolve));
    },
  };
}
