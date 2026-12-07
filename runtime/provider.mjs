import { toolOptions } from './tool-options.mjs';

// Fixed gateway compatibility identity; keep ProviderModelCatalog.kt in sync.
const desktopUserAgent = 'Codex Desktop/0.174.0-alpha.17 (Windows 10.0.28000; x86_64) unknown (Codex Desktop; 26.1201.41126)';

/** Build CLI overrides without modifying config.toml or official account credentials. */
export function providerOptions(config = {}, environment = process.env) {
  const env = { ...environment };
  delete env.CODEX_ANDROID_API_KEY;
  const providerRevision = typeof config.revision === 'string' ? config.revision : 'legacy';
  if (!config.id) return { args: [...toolOptions(), '-c', 'model_provider="openai"', 'app-server'], env, providerRevision };
  let url;
  try { url = new URL(config.baseUrl); } catch { throw new Error('Invalid provider URL'); }
  if (!/^android_[a-f0-9]{24}$/.test(config.id) || !['http:', 'https:'].includes(url.protocol) ||
      url.username || url.password || url.search || url.hash || typeof config.model !== 'string' ||
      !config.model.trim() || /[\s\x00-\x1f\x7f]/.test(config.model) ||
      typeof config.apiKey !== 'string' || !config.apiKey || /[\s\x00-\x1f\x7f]/.test(config.apiKey)) {
    throw new Error('Invalid provider settings');
  }
  // JSON string escaping is also valid for these TOML basic string values.
  const quote = JSON.stringify;
  const provider = `{ name = "Custom API", base_url = ${quote(config.baseUrl)}, wire_api = "responses", ` +
    'env_key = "CODEX_ANDROID_API_KEY", requires_openai_auth = false, supports_websockets = false, ' +
    `http_headers = { "User-Agent" = ${quote(desktopUserAgent)}, originator = "Codex Desktop" } }`;
  env.CODEX_ANDROID_API_KEY = config.apiKey;
  const models = config.models ?? [];
  if (!Array.isArray(models) || models.length > 2000 || models.some(model => !model || typeof model.id !== 'string' ||
      !model.id || model.id.length > 256 || /[\s\x00-\x1f\x7f]/.test(model.id) ||
      [model.contextWindow, model.maxOutputTokens].some(value => value != null && (!Number.isSafeInteger(value) || value <= 0 || value > 1_000_000_000)) ||
      (model.contextWindow != null && model.maxOutputTokens != null && model.maxOutputTokens > model.contextWindow))) {
    throw new Error('Invalid model settings');
  }
  return { args: [...toolOptions(), '-c', `model_provider=${quote(config.id)}`, '-c', `model=${quote(config.model)}`,
    '-c', `model_providers.${config.id}=${provider}`, 'app-server'], env, providerRevision,
    customProvider: { id: config.id, baseUrl: config.baseUrl, model: config.model, models } };
}
