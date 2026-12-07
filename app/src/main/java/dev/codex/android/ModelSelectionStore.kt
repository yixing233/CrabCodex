package dev.codex.android

import android.content.Context
import org.json.JSONArray

class ModelSelectionStore(context: Context) {
    private val prefs = context.getSharedPreferences("model_selection", Context.MODE_PRIVATE)
    private fun key(provider: String, model: String) = "$provider/effort/$model"
    fun model(provider: String, fallback: String = ""): String = prefs.getString("$provider/model", fallback).orEmpty()
    fun effort(provider: String, model: String) = prefs.getString(key(provider, model), "").orEmpty()
    fun recent(provider: String): List<String> = try {
        val items = JSONArray(prefs.getString("$provider/recent", "[]"))
        (0 until items.length()).map { items.getString(it) }
    } catch (_: Exception) { emptyList() }
    fun save(provider: String, model: String, effort: String) {
        if (model.isBlank()) return
        val recent = (listOf(model) + recent(provider)).distinct().take(12)
        prefs.edit().putString("$provider/model", model).putString(key(provider, model), effort)
            .putString("$provider/recent", JSONArray(recent).toString()).apply()
    }
}
