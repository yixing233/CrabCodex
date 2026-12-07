package dev.codex.android

/** Runtime permission presets applied by the bridge to every thread and turn. */
enum class ApprovalMode(val id: String, val label: String) {
    ASK("ask", "每次询问"),
    AUTO("auto", "自动审查"),
    FULL("full", "完全访问");

    companion object {
        fun fromId(id: String?): ApprovalMode = entries.find { it.id == id } ?: ASK
    }
}
