package dev.codex.android

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import org.json.JSONException
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Draft credentials stay local to this request; no CLI startup or provider switch is required. */
internal object ProviderModelCatalog {
    private const val MAX_BYTES = 2L * 1024 * 1024
    // Fixed gateway compatibility identity; keep runtime/provider.mjs in sync.
    private const val DESKTOP_USER_AGENT = "Codex Desktop/0.174.0-alpha.17 (Windows 10.0.28000; x86_64) unknown (Codex Desktop; 26.1201.41126)"
    private val client = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()

    suspend fun fetch(baseUrl: String, apiKey: String): List<ModelOption> {
        val addresses = modelUrls(baseUrl)
        require(apiKey.isNotEmpty() && apiKey.all { it.code in 33..126 }) { "请检查 API key 格式，使用服务商提供的原始密钥" }
        return try { fetchUrl(addresses.first(), apiKey) }
        catch (e: CatalogException) {
            if (!e.tryAlternatePath) throw e
            currentCoroutineContext().ensureActive()
            fetchUrl(addresses.last(), apiKey)
        }
    }

    // Keep the configured origin and path prefix; toggle only the final /v1 segment.
    internal fun modelUrls(baseUrl: String): List<String> {
        val address = ProviderConfig.validateBaseUrl(baseUrl)
        val alternate = if (address.endsWith("/v1")) address.removeSuffix("/v1") else "$address/v1"
        return listOf("$address/models", "$alternate/models")
    }

    private suspend fun fetchUrl(url: String, apiKey: String): List<ModelOption> {
        currentCoroutineContext().ensureActive()
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer $apiKey").header("Accept", "application/json")
            .header("User-Agent", DESKTOP_USER_AGENT).header("originator", "Codex Desktop").build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(IOException("模型列表连接失败，请检查地址、网络后重试"))
                }
                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        try {
                            if (!it.isSuccessful) throw CatalogException(when (it.code) {
                                401, 403 -> "认证失败（HTTP ${it.code}），请检查 API key 和访问权限"
                                404, 405 -> "服务未提供模型列表（HTTP ${it.code}），可手动填写模型 ID"
                                in 300..399 -> "模型接口发生重定向，请填写最终 API 地址"
                                else -> "模型列表请求失败（HTTP ${it.code}），请稍后重试"
                            }, tryAlternatePath = it.code == 404 || it.code == 405)
                            if (it.body.contentLength() > MAX_BYTES || it.body.source().request(MAX_BYTES + 1)) {
                                throw CatalogException("模型列表过大，可手动填写模型 ID")
                            }
                            val models = parse(it.body.string())
                            if (continuation.isActive) continuation.resume(models)
                        } catch (e: Exception) {
                            // Never include the response body, request URL or HTTP exception in UI errors.
                            val failure = if (e is CatalogException) e else IOException("服务未返回有效模型列表，可手动填写模型 ID")
                            if (continuation.isActive) continuation.resumeWithException(failure)
                        }
                    }
                }
            })
        }
    }

    internal fun parse(body: String): List<ModelOption> {
        val data = try { JSONObject(body).optJSONArray("data") }
        catch (_: JSONException) { throw CatalogException("服务未返回有效模型列表，可手动填写模型 ID", tryAlternatePath = true) }
            ?: throw CatalogException("服务未返回模型列表，可手动填写模型 ID", tryAlternatePath = true)
        val models = linkedMapOf<String, ModelOption>()
        for (index in 0 until data.length()) {
            val item = data.optJSONObject(index) ?: continue
            val rawId = item.opt("id") as? String ?: continue
            val id = runCatching { ModelSelection.validId(rawId) }.getOrNull() ?: continue
            if (id != rawId || id in models) continue
            models[id] = ModelOption.fromJson(item).copy(id = id)
            if (models.size == 2000) break
        }
        return models.values.toList()
    }

    private class CatalogException(message: String, val tryAlternatePath: Boolean = false) : IOException(message)
}
