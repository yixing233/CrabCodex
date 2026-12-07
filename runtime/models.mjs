/** Fetch only the configured provider's catalog. Never follow redirects with its key. */
export async function listProviderModels(provider, apiKey) {
  if (!provider) throw new Error('Custom provider is not configured');
  let response;
  try {
    response = await fetch(provider.baseUrl.replace(/\/+$/, '') + '/models', {
      headers: { Authorization: `Bearer ${apiKey}` }, redirect: 'error', signal: AbortSignal.timeout(15000),
    });
  } catch { throw new Error('模型列表连接失败，可手动输入模型 ID'); }
  if (!response.ok) {
    await response.body?.cancel();
    throw new Error(`模型列表请求失败（HTTP ${response.status}），可手动输入模型 ID`);
  }
  let body = '';
  const decoder = new TextDecoder();
  let size = 0;
  for await (const chunk of response.body) {
    size += chunk.length;
    if (size > 2 * 1024 * 1024) throw new Error('模型列表过大，请手动输入模型 ID');
    body += decoder.decode(chunk, { stream: true });
  }
  body += decoder.decode();
  let parsed;
  try { parsed = JSON.parse(body); } catch { throw new Error('服务未返回有效模型列表，可手动输入模型 ID'); }
  if (!Array.isArray(parsed.data)) throw new Error('服务未返回模型列表，可手动输入模型 ID');
  const seen = new Set();
  return { data: parsed.data.flatMap(item => {
    if (!item || typeof item.id !== 'string' || !item.id || /[\s\x00-\x1f\x7f]/.test(item.id) || item.id.length > 256 || seen.has(item.id)) return [];
    seen.add(item.id);
    const model = { model: item.id, displayName: item.id };
    // These extensions are optional; absence means capability unknown, not unsupported.
    if (Array.isArray(item.supportedReasoningEfforts)) {
      model.supportedReasoningEfforts = item.supportedReasoningEfforts.filter(x =>
        x && typeof x.reasoningEffort === 'string' && /^[a-z0-9_-]{1,32}$/.test(x.reasoningEffort))
        .map(x => ({ reasoningEffort: x.reasoningEffort }));
      if (typeof item.defaultReasoningEffort === 'string') model.defaultReasoningEffort = item.defaultReasoningEffort;
    }
    return [model];
  }).slice(0, 2000) };
}
