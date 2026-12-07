export const searchProviders = Object.freeze({
  tavily: 'https://api.tavily.com/search',
  brave: 'https://api.search.brave.com/res/v1/web/search',
  serper: 'https://google.serper.dev/search',
  exa: 'https://api.exa.ai/search',
});

function validateProvider(entry) {
  if (!entry || typeof entry !== 'object' || Array.isArray(entry) || !Object.hasOwn(searchProviders, entry.provider)) {
    throw new Error('Invalid search provider');
  }
  let endpoint;
  try { endpoint = new URL(entry.endpoint || searchProviders[entry.provider]); }
  catch { throw new Error('Invalid search endpoint'); }
  if ((endpoint.protocol !== 'https:' && !(endpoint.protocol === 'http:' && ['127.0.0.1', 'localhost', '[::1]'].includes(endpoint.hostname))) ||
      endpoint.username || endpoint.password || endpoint.search || endpoint.hash || !endpoint.hostname ||
      endpoint.port === '0' ||
      /[\s\x00-\x1f\x7f]/.test(entry.endpoint ?? '') || endpoint.href.length > 2048 ||
      typeof entry.apiKey !== 'string' || !entry.apiKey || entry.apiKey.length > 4096 || /[\s\x00-\x1f\x7f]/.test(entry.apiKey) ||
      !Number.isInteger(entry.maxResults ?? 5) || (entry.maxResults ?? 5) < 1 || (entry.maxResults ?? 5) > 10) {
    throw new Error('Invalid search settings');
  }
  return { provider: entry.provider, endpoint: endpoint.href, apiKey: entry.apiKey, maxResults: entry.maxResults ?? 5 };
}

/** Settings carry the providers in priority order; the first one that answers a query wins. */
export function validateSearchConfig(config = {}) {
  if (!config || typeof config !== 'object' || Array.isArray(config)) throw new Error('Invalid search settings');
  const revision = typeof config.revision === 'string' && config.revision.length <= 100 ? config.revision : 'disabled';
  if (config.enabled === false || config.enabled === undefined) return { enabled: false, revision };
  if (config.enabled !== true || !Array.isArray(config.providers) || config.providers.length < 1 ||
      config.providers.length > Object.keys(searchProviders).length) {
    throw new Error('Invalid search settings');
  }
  const providers = [];
  for (const entry of config.providers) {
    const settings = validateProvider(entry);
    if (providers.some(existing => existing.provider === settings.provider)) throw new Error('Invalid search settings');
    providers.push(settings);
  }
  return { enabled: true, providers, revision };
}

export function validateSearchArguments(args) {
  if (!args || typeof args !== 'object' || Array.isArray(args) || Object.keys(args).some(key => !['query', 'max_results'].includes(key)) ||
      typeof args.query !== 'string' || !args.query.trim() || args.query.length > 600 || /[\x00-\x08\x0b-\x1f\x7f]/.test(args.query) ||
      (args.max_results !== undefined && (!Number.isInteger(args.max_results) || args.max_results < 1 || args.max_results > 10))) {
    throw new Error('Expected a search query (1–600 characters) and optional max_results (1–10)');
  }
  return { query: args.query.trim(), max_results: args.max_results };
}

async function searchProvider(settings, args, { fetchImpl = fetch, timeoutMs = 15000 } = {}) {
  if (settings.provider === 'brave' && args.query.split(/\s+/).length > 75) throw new Error('Brave search queries must contain at most 75 words');
  const count = args.max_results ?? settings.maxResults;
  const url = new URL(settings.endpoint);
  const headers = { Accept: 'application/json' };
  let payload;
  if (settings.provider === 'brave') {
    headers['X-Subscription-Token'] = settings.apiKey;
    url.searchParams.set('q', args.query);
    url.searchParams.set('count', String(count));
    url.searchParams.set('text_decorations', 'false');
    url.searchParams.set('result_filter', 'web');
  } else {
    headers['Content-Type'] = 'application/json';
    if (settings.provider === 'tavily') {
      headers.Authorization = `Bearer ${settings.apiKey}`;
      payload = { query: args.query, max_results: count, search_depth: 'basic', include_answer: false, include_raw_content: false };
    } else if (settings.provider === 'serper') {
      headers['X-API-KEY'] = settings.apiKey;
      payload = { q: args.query, num: 10 };
    } else {
      headers['x-api-key'] = settings.apiKey;
      payload = { query: args.query, numResults: count, type: 'auto', contents: { highlights: true } };
    }
  }
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const response = await fetchImpl(url, { method: payload ? 'POST' : 'GET', headers, redirect: 'manual', signal: controller.signal,
      body: payload ? JSON.stringify(payload) : undefined });
    if (!response.ok) {
      await response.body?.cancel();
      if ([401, 403].includes(response.status)) throw new Error('Search authentication failed. Check the saved API key and plan.');
      if (response.status === 429) throw new Error('Search rate limit or quota reached. Retry later or check the provider plan.');
      if (response.status >= 300 && response.status < 400) throw new Error('Search redirect rejected. Set the final API endpoint in settings.');
      throw new Error(`Search provider returned HTTP ${response.status}`);
    }
    const chunks = []; let bytes = 0;
    if (response.body) {
      const reader = response.body.getReader();
      try {
        while (true) {
          const { value, done } = await reader.read();
          if (done) break;
          bytes += value.byteLength;
          if (bytes > 1024 * 1024) throw new Error('Search response exceeds 1 MiB');
          chunks.push(value);
        }
      } finally { await reader.cancel(); reader.releaseLock(); }
    }
    let data;
    try { data = JSON.parse(Buffer.concat(chunks).toString('utf8')); }
    catch { throw new Error('Search provider returned invalid JSON'); }
    let entries;
    if (settings.provider === 'brave') entries = data?.web?.results ?? (data?.type === 'search' ? [] : undefined);
    else if (settings.provider === 'serper') entries = data?.organic ?? (data?.searchParameters ? [] : undefined);
    else entries = data?.results;
    if (!Array.isArray(entries)) throw new Error('Search provider returned an unexpected result format');
    let truncated = entries.length > count;
    const clean = (value, limit) => {
      const text = typeof value === 'string' ? value.replaceAll(settings.apiKey, '[redacted]') : '';
      if (text.length > limit) truncated = true;
      return text.slice(0, limit);
    };
    const results = [];
    const seen = new Set();
    for (const entry of entries) {
      if (!entry || typeof entry !== 'object') continue;
      let link;
      try { link = new URL(entry.url ?? entry.link); } catch { continue; }
      if (!['http:', 'https:'].includes(link.protocol) || link.username || link.password || link.href.length > 2048 || seen.has(link.href)) continue;
      seen.add(link.href);
      const snippet = entry.content ?? entry.description ?? entry.snippet ?? (Array.isArray(entry.highlights) ? entry.highlights.filter(value => typeof value === 'string').join('\n') : entry.text);
      const result = { title: clean(entry.title, 500), url: clean(link.href, 2048), snippet: clean(snippet, 2000) };
      const date = entry.publishedDate ?? entry.published_date ?? entry.date;
      if (typeof date === 'string') result.publishedDate = clean(date, 100);
      if (typeof entry.score === 'number' && Number.isFinite(entry.score)) result.score = entry.score;
      results.push(result);
      if (results.length === count) break;
    }
    return { provider: settings.provider, query: args.query, results, truncated };
  } catch (error) {
    if (controller.signal.aborted) throw new Error('Search request timed out');
    if (error instanceof TypeError) throw new Error('Search network request failed');
    throw error;
  } finally { clearTimeout(timer); }
}

/**
 * Runs the configured providers in priority order and returns the first successful answer.
 * Arguments are validated before any request, so a bad query never consumes the budget.
 */
export async function searchWeb(config, arguments_, { fetchImpl = fetch, timeoutMs = 8000, budgetMs = 18000, now = () => Date.now() } = {}) {
  const settings = validateSearchConfig(config);
  const args = validateSearchArguments(arguments_);
  if (!settings.enabled) throw new Error('Web search is disabled. Configure a provider in Settings → Web search.');
  const deadline = now() + budgetMs;
  const attempts = [];
  for (const provider of settings.providers) {
    const remaining = deadline - now();
    if (remaining <= 0) { attempts.push({ provider: provider.provider, error: 'Search time budget exhausted' }); break; }
    try {
      const result = await searchProvider(provider, args, { fetchImpl, timeoutMs: Math.min(timeoutMs, remaining) });
      return { ...result, attempts };
    } catch (error) {
      attempts.push({ provider: provider.provider, error: error.message });
    }
  }
  throw new Error(`Web search failed for every configured provider: ${attempts.map(attempt => `${attempt.provider}: ${attempt.error}`).join('; ')}`);
}
