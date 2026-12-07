package dev.codex.android

import java.math.BigDecimal

internal object ModelConfiguration {
    val modalities = listOf("text", "image", "audio")
    const val MAX_TOKENS = 1_000_000_000L

    fun parseTokens(value: String): Long? {
        val text = value.trim()
        if (text.isEmpty()) return null
        val match = Regex("^(\\d+(?:\\.\\d+)?)\\s*([kKmM]?)$").matchEntire(text)
        requireNotNull(match) { "请输入正整数或 K / M，例如 256K" }
        val multiplier = when (match.groupValues[2].lowercase()) { "k" -> 1_000; "m" -> 1_000_000; else -> 1 }
        val tokens = runCatching { BigDecimal(match.groupValues[1]).multiply(BigDecimal(multiplier)).longValueExact() }.getOrNull()
        require(tokens != null && tokens in 1..MAX_TOKENS) { "Token 数须为 1–1,000,000,000 的整数" }
        return tokens
    }

    fun tokenText(value: Long?): String = when {
        value == null -> ""
        value % 1_000_000 == 0L -> "${value / 1_000_000}M"
        value % 1_000 == 0L -> "${value / 1_000}K"
        else -> value.toString()
    }

    fun validate(model: ModelOption): ModelOption {
        require(model.contextWindow == null || model.contextWindow in 1..MAX_TOKENS) { "请输入有效的上下文窗口" }
        require(model.maxOutputTokens == null || model.maxOutputTokens in 1..MAX_TOKENS) { "请输入有效的最大输出" }
        require(model.contextWindow == null || model.maxOutputTokens == null || model.maxOutputTokens <= model.contextWindow) {
            "最大输出应小于或等于上下文窗口"
        }
        if (model.configured) {
            require(!model.efforts.isNullOrEmpty()) { "请至少选择一个思考等级" }
            require(model.efforts.all { it in ModelSelection.configurableEfforts }) { "请选择现有的思考等级" }
            require(model.inputModalities?.contains("text") == true && model.inputModalities.all { it in modalities }) { "请保留文本输入能力" }
        }
        return model
    }
}
