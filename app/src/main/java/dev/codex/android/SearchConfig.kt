package dev.codex.android

import java.net.URI

enum class SearchProvider(val id: String, val label: String, val endpoint: String) {
    TAVILY("tavily", "Tavily", "https://api.tavily.com/search"),
    BRAVE("brave", "Brave Search", "https://api.search.brave.com/res/v1/web/search"),
    SERPER("serper", "Serper · Google", "https://google.serper.dev/search"),
    EXA("exa", "Exa", "https://api.exa.ai/search");

    companion object {
        fun fromId(id: String): SearchProvider = requireNotNull(entries.find { it.id == id }) { "请选择支持的搜索供应商" }
    }
}

data class SearchConfig(
    val provider: SearchProvider = SearchProvider.TAVILY,
    val enabled: Boolean = false,
    val endpoint: String = provider.endpoint,
    val maxResults: Int = 5,
    val hasKey: Boolean = false,
) {
    companion object {
        fun validate(config: SearchConfig): SearchConfig {
            val address = config.endpoint.trim().ifEmpty { config.provider.endpoint }
            require(address.length <= 2048 && address.none { it.isWhitespace() || it.code < 32 || it.code == 127 }) { "搜索 API 地址格式不正确" }
            val url = try { URI(address) } catch (_: Exception) { throw IllegalArgumentException("搜索 API 地址格式不正确") }
            val local = url.host in listOf("127.0.0.1", "localhost", "[::1]")
            require((url.scheme == "https" || url.scheme == "http" && local) && !url.host.isNullOrBlank() &&
                url.rawUserInfo == null && url.rawQuery == null && url.rawFragment == null &&
                (url.port == -1 || url.port in 1..65535)) { "搜索 API 使用 HTTPS 完整端点，本机代理可使用 HTTP；地址不含凭据、查询参数或片段" }
            require(config.maxResults in 1..10) { "搜索结果数量应为 1–10" }
            return config.copy(endpoint = url.toASCIIString())
        }

        fun resolveKey(previous: SearchConfig, next: SearchConfig, enteredKey: String, saved: () -> String): String {
            val key = enteredKey.trim()
            if (key.isNotEmpty()) {
                require(key.length <= 4096 && key.none { it.isWhitespace() || it.code < 32 || it.code == 127 }) { "API key 含有空白或控制字符" }
                return key
            }
            if (previous.hasKey) {
                require(previous.provider == next.provider && previous.endpoint == next.endpoint) { "搜索地址变更后，请重新输入 API key" }
                return saved()
            }
            require(!next.enabled) { "启用联网搜索前，请填写 API key" }
            return ""
        }
    }
}
