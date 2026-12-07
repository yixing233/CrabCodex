package dev.codex.android

import org.json.JSONObject
import org.json.JSONArray

data class ModelOption(val id: String, val title: String = id,
    val efforts: List<String>? = null, val defaultEffort: String = "", val isDefault: Boolean = false,
    val contextWindow: Long? = null, val maxOutputTokens: Long? = null,
    val inputModalities: List<String>? = null, val configured: Boolean = false) {
    companion object {
        fun encode(models: List<ModelOption>): String = JSONArray(models.map { model ->
            json("id" to model.id, "displayName" to model.title, "defaultReasoningEffort" to model.defaultEffort,
                "isDefault" to model.isDefault, "contextWindow" to model.contextWindow,
                "maxOutputTokens" to model.maxOutputTokens, "configured" to model.configured).apply {
                model.efforts?.let { put("supportedReasoningEfforts", JSONArray(it.map { effort -> json("reasoningEffort" to effort) })) }
                model.inputModalities?.let { put("inputModalities", JSONArray(it)) }
            }
        }).toString()
        fun decode(value: String): List<ModelOption> = JSONArray(value).objects().map(::fromJson)
        fun fromJson(value: JSONObject) = ModelOption(value.string("model").ifBlank { value.string("id") },
            value.string("displayName").ifBlank { value.string("model").ifBlank { value.string("id") } },
            value.optJSONArray("supportedReasoningEfforts")?.objects()?.map { it.string("reasoningEffort") }
                ?.filter(String::isNotBlank)?.distinct(), value.string("defaultReasoningEffort"), value.optBoolean("isDefault"),
            value.optLong("contextWindow").takeIf { it > 0 }, value.optLong("maxOutputTokens").takeIf { it > 0 },
            value.optJSONArray("inputModalities")?.let { array ->
                (0 until array.length()).map { array.optString(it) }.filter { it in ModelConfiguration.modalities }.distinct()
            }, value.optBoolean("configured"))
    }
}

object ModelSelection {
    val customEfforts = listOf("none", "minimal", "low", "medium", "high", "xhigh", "max")
    val configurableEfforts = customEfforts + "ultra"
    fun label(effort: String): String = when (effort) {
        "none" -> "关闭"; "minimal" -> "极低"; "low" -> "低"; "medium" -> "中"
        "high" -> "高"; "xhigh" -> "很高"; "max" -> "最高"; "ultra" -> "Ultra"
        else -> effort
    }
    fun validId(value: String): String = value.trim().also {
        require(it.isNotEmpty() && it.length <= 256 && it.none { c -> c.isWhitespace() || c.isISOControl() }) { "请输入有效的模型 ID" }
    }
    fun efforts(model: ModelOption?): List<String> = model?.efforts?.ifEmpty { listOf("none") } ?: customEfforts
    // Always send a concrete effort: null in turn/start inherits the previous turn's effort.
    fun effort(model: ModelOption?, saved: String): String {
        val allowed = efforts(model)
        return saved.takeIf { it in allowed } ?: model?.defaultEffort?.takeIf { it in allowed }
            ?: "medium".takeIf { it in allowed } ?: allowed.first()
    }
    fun options(catalog: List<ModelOption>, recent: List<String>, selected: String, capabilities: List<ModelOption> = emptyList()): List<ModelOption> {
        val byId = (capabilities + catalog).associateBy { it.id }
        return (listOf(selected).filter(String::isNotBlank) + recent + catalog.map { it.id }).distinct()
            .map { byId[it] ?: ModelOption(it) }
    }
    fun customModel(model: ModelOption, cli: ModelOption?): ModelOption {
        if (model.configured) return model
        val allowed = cli?.efforts ?: customEfforts
        val levels = model.efforts?.filter { it in allowed } ?: cli?.efforts
        return model.copy(efforts = levels, defaultEffort = model.defaultEffort.ifBlank { cli?.defaultEffort.orEmpty() },
            inputModalities = model.inputModalities ?: cli?.inputModalities)
    }
    fun turnSettings(model: String, effort: String) = json("model" to model.ifBlank { null }, "effort" to effort)
}
