package dev.codex.android

import org.junit.Assert.*
import org.junit.Test

class ApprovalModeTest {
    @Test fun exposesTheThreeRuntimePresetsAndFallsBackToAsking() {
        assertEquals(listOf("每次询问", "自动审查", "完全访问"), ApprovalMode.entries.map { it.label })
        for (mode in ApprovalMode.entries) assertEquals(mode, ApprovalMode.fromId(mode.id))
        assertEquals(ApprovalMode.ASK, ApprovalMode.fromId(null))
        assertEquals(ApprovalMode.ASK, ApprovalMode.fromId("root"))
        assertEquals(ApprovalMode.ASK, ApprovalMode.fromId(""))
    }
}
