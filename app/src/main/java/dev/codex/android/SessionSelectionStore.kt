package dev.codex.android

import android.content.Context

/** Bind the selected session to the configuration that created/resumed it. */
class SessionSelectionStore(context: Context) {
    private val prefs = context.getSharedPreferences("runtime", Context.MODE_PRIVATE)

    fun read(revision: String): String? {
        val thread = prefs.getString("thread", "").orEmpty().ifBlank { return null }
        // One-time upgrade of the previous unscoped selection, before any provider edits.
        if (!prefs.contains("threadRevision")) save(thread, revision)
        return thread.takeIf { prefs.getString("threadRevision", "") == revision }
    }

    fun save(thread: String, revision: String) {
        check(prefs.edit().putString("thread", thread).putString("threadRevision", revision).commit()) {
            "会话选择保存失败，请重试"
        }
    }

    fun clear() {
        check(prefs.edit().remove("thread").remove("threadRevision").commit()) { "会话选择清除失败，请重试" }
    }
}
