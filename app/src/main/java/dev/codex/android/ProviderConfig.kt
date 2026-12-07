package dev.codex.android

import java.net.URI
import java.security.MessageDigest

/** Public settings only. Credentials never enter Compose/ViewModel state. */
data class ProviderConfig(
    val enabled: Boolean = false,
    val baseUrl: String = "",
    val model: String = "",
    val hasKey: Boolean = false,
    val profileId: String = "",
    val name: String = "",
    // Empty only for legacy settings, preserving their existing history and model preferences.
    val historyScope: String = "",
    val models: List<ModelOption> = emptyList(),
) {
    // Legacy profiles had one default model. Retain it when opening their first catalog.
    val availableModels: List<ModelOption> get() = models.ifEmpty { if (model.isBlank()) emptyList() else listOf(ModelOption(model)) }
    val id: String get() = if (!enabled) "openai" else "android_" +
        MessageDigest.getInstance("SHA-256").digest((if (historyScope.isEmpty()) baseUrl else "$historyScope\n$baseUrl").toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
    val label: String get() = if (enabled) name.ifBlank { URI(baseUrl).host } else "官方账户"

    companion object {
        fun validateModels(models: List<ModelOption>): List<ModelOption> {
            require(models.isNotEmpty()) { "请添加至少一个可用模型" }
            require(models.size <= 2000) { "可用模型最多保存 2000 个" }
            return models.map { ModelConfiguration.validate(it.copy(id = ModelSelection.validId(it.id))) }.distinctBy { it.id }
        }
        fun validateName(value: String): String = value.trim().also {
            require(it.length <= 60 && it.none(Char::isISOControl)) { "供应商名称限 60 个字符，不含换行" }
        }
        fun validateBaseUrl(baseUrl: String): String {
            val text = baseUrl.trim().trimEnd('/')
            val uri = try { URI(text) } catch (_: Exception) { throw IllegalArgumentException("请输入有效的 API 地址") }
            require(uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
                (uri.port == -1 || uri.port in 1..65535)) { "API 地址须为 HTTP(S) 地址，不含密钥、查询参数或片段" }
            require(!uri.path.trimEnd('/').endsWith("/responses") && !uri.path.trimEnd('/').endsWith("/chat/completions")) {
                "请填写 Base URL，例如 https://api.example.com/v1"
            }
            return text
        }

        fun validate(baseUrl: String, model: String): ProviderConfig =
            ProviderConfig(true, validateBaseUrl(baseUrl), ModelSelection.validId(model), true)

        fun resolveKey(previous: ProviderConfig, next: ProviderConfig, entered: String, saved: () -> String): String {
            val key = entered.trim()
            if (key.isNotEmpty()) {
                require(key.none { it.isISOControl() || it.isWhitespace() }) { "API key 中含有空格或换行" }
                return key
            }
            require(previous.hasKey && previous.baseUrl == next.baseUrl) {
                if (previous.hasKey) "API 地址已更改，请重新输入 API key" else "请输入 API key"
            }
            return saved().also { check(it.isNotBlank()) { "请重新输入 API key" } }
        }
    }
}
