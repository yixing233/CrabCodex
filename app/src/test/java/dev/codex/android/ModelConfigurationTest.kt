package dev.codex.android

import org.junit.Assert.*
import org.junit.Test

class ModelConfigurationTest {
    @Test fun tokenUnitsRoundTripWithoutRounding() {
        assertNull(ModelConfiguration.parseTokens("  "))
        assertEquals(256000L, ModelConfiguration.parseTokens("256K"))
        assertEquals(64000L, ModelConfiguration.parseTokens("64 k"))
        assertEquals(1500000L, ModelConfiguration.parseTokens("1.5M"))
        for (value in listOf(1L, 1024L, 64000L, 256123L, 1000000L, 1500000L, ModelConfiguration.MAX_TOKENS)) {
            assertEquals(value, ModelConfiguration.parseTokens(ModelConfiguration.tokenText(value)))
        }
        for (invalid in listOf("0", "-1", "NaN", "1e6", "0.1", "2G", "1,000", "1000000001", "9999999999999999999999M")) {
            assertThrows(IllegalArgumentException::class.java) { ModelConfiguration.parseTokens(invalid) }
        }
    }

    @Test fun configurationsSurviveSerializationAndOverrideCatalogDefaults() {
        val model = ModelOption("same-model", efforts = listOf("low", "ultra"), defaultEffort = "ultra",
            contextWindow = 256000, maxOutputTokens = 64000, inputModalities = listOf("text", "image"), configured = true)
        assertEquals(model, ModelOption.decode(ModelOption.encode(listOf(model))).single())
        assertEquals(model, ModelSelection.customModel(model, ModelOption(model.id, efforts = listOf("medium"))))
        assertEquals("ultra", ModelSelection.effort(model, "high"))
        assertEquals(listOf("low", "ultra"), ModelSelection.efforts(model))
        assertEquals(model, ProviderConfig.validateModels(listOf(model)).single())
    }

    @Test fun legacyModelsKeepAutomaticCapabilities() {
        val legacy = ModelOption.decode("""[{"id":"legacy"}]""").single()
        assertNull(legacy.contextWindow)
        assertNull(legacy.maxOutputTokens)
        assertNull(legacy.inputModalities)
        assertFalse(legacy.configured)
        val known = ModelOption("legacy", efforts = listOf("high"), inputModalities = listOf("text", "image"))
        assertEquals(known.efforts, ModelSelection.customModel(legacy, known).efforts)
        assertEquals(known.inputModalities, ModelSelection.customModel(legacy, known).inputModalities)
    }

    @Test fun invalidConfigurationsAreRejectedBeforeSaving() {
        val model = ModelOption("model", efforts = listOf("medium"), inputModalities = listOf("text"), configured = true)
        for (invalid in listOf(model.copy(contextWindow = 0), model.copy(maxOutputTokens = -1),
            model.copy(contextWindow = 1000, maxOutputTokens = 2000), model.copy(efforts = emptyList()),
            model.copy(efforts = listOf("future")), model.copy(inputModalities = listOf("image")))) {
            assertThrows(IllegalArgumentException::class.java) { ProviderConfig.validateModels(listOf(invalid)) }
        }
    }

    @Test fun contextDisplayUsesConfiguredWindowUntilRuntimeReportsEffectiveWindow() {
        val state = CodexState(model = "model", models = listOf(ModelOption("model", contextWindow = 256000)),
            metrics = TurnMetrics(contextTokens = 128000))
        assertEquals(256000L, state.displayMetrics.contextWindow)
        assertEquals(0.5f, state.displayMetrics.contextRatio)
        assertEquals(243200L, state.copy(metrics = state.metrics.copy(contextWindow = 243200)).displayMetrics.contextWindow)
        assertEquals(0L, state.copy(model = "unconfigured").displayMetrics.contextWindow)
    }
}
