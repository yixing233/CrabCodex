package dev.codex.android

import org.junit.Assert.*
import org.junit.Test

class PerformanceMetricsTest {
    @Test fun speedUsesFirstTokenToFinishAndFallsBackToStreamedCharacters() {
        val metrics = TurnMetrics(startedAt = 1_000L, firstTokenAt = 1_800L, finishedAt = 11_800L, outputTokens = 500)
        assertEquals(50.0, outputSpeed(metrics, 0L), 0.01)
        assertEquals(800L, metrics.firstTokenMs)
        // Before usage arrives the streamed character estimate keeps the number live.
        val streaming = metrics.copy(outputTokens = 0, streamedChars = 400, finishedAt = 0L)
        assertEquals(10.0, outputSpeed(streaming, 11_800L), 0.01)
        assertEquals(-1.0, outputSpeed(TurnMetrics(), 5_000L), 0.0)
    }

    @Test fun cacheHitAndContextRatioStayBounded() {
        val metrics = TurnMetrics(inputTokens = 1_000, cachedInputTokens = 750, contextTokens = 90_000, contextWindow = 272_000,
            totalInputTokens = 4_000, totalCachedInputTokens = 3_000)
        // Conversation totals win over the latest request once the CLI has reported them.
        assertEquals(0.75, metrics.cacheHit, 0.0001)
        assertEquals(0.75, TurnMetrics(inputTokens = 1_000, cachedInputTokens = 750).cacheHit, 0.0001)
        assertEquals(0.33f, metrics.contextRatio, 0.01f)
        assertEquals(-1.0, TurnMetrics().cacheHit, 0.0)
        assertEquals(0f, TurnMetrics(contextTokens = 10, contextWindow = 0).contextRatio, 0f)
        assertEquals(1f, TurnMetrics(contextTokens = 400, contextWindow = 100).contextRatio, 0f)
        assertFalse(TurnMetrics().hasData)
        assertTrue(metrics.hasData)
    }

    @Test fun contextSplitsIntoSystemToolsAndMessages() {
        val metrics = TurnMetrics(contextTokens = 20_000, toolSpecBytes = 8_000)
        assertEquals(2_000L, metrics.toolTokens)
        assertEquals(15_000L, metrics.systemTokens(3_000L))
        // The split never goes negative when the estimate exceeds the reported total.
        assertEquals(0L, metrics.systemTokens(50_000L))
        val items = listOf(ChatItem("a", "agentMessage", "Codex", "x".repeat(400), "completed"))
        assertEquals(101L, messageTokenEstimate(items))
    }

    @Test fun tokenAndDurationLabelsStayShort() {
        assertEquals("512", formatTokens(512))
        assertEquals("1.5k", formatTokens(1_500))
        assertEquals("19k", formatTokens(18_912))
        assertEquals("272k", formatTokens(272_000))
        assertEquals("1.2M", formatTokens(1_200_000))
        assertEquals("0.8 秒", formatDuration(800))
        assertEquals("12 秒", formatDuration(12_000))
        assertEquals("43 分 27 秒", formatDuration(2_607_000))
    }
}
