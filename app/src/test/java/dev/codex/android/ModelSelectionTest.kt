package dev.codex.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ModelSelectionTest {
    @Test fun parsesAllCatalogEffortsAndDefaultWithoutHardcodedModelNames() {
        val model = ModelOption.fromJson(JSONObject("""{"model":"test/model","displayName":"Test Model","isDefault":true,
            "defaultReasoningEffort":"high","supportedReasoningEfforts":[{"reasoningEffort":"low"},{"reasoningEffort":"high"},{"reasoningEffort":"ultra"},{"reasoningEffort":"future"}]}"""))
        assertTrue(model.isDefault)
        assertEquals(listOf("low", "high", "ultra", "future"), ModelSelection.efforts(model))
        assertEquals("high", ModelSelection.effort(model, ""))
        assertEquals("low", ModelSelection.effort(model, "low"))
        assertEquals("high", ModelSelection.effort(model, "medium"))
    }
    @Test fun distinguishesUnknownCapabilitiesFromNonReasoningModel() {
        assertEquals("medium", ModelSelection.effort(ModelOption("custom"), ""))
        assertFalse(ModelSelection.efforts(ModelOption("custom")).contains("ultra"))
        assertEquals(listOf("none"), ModelSelection.efforts(ModelOption("plain", efforts = emptyList())))
        val custom = ModelSelection.customModel(ModelOption("custom", efforts = listOf("low", "ultra")), null)
        assertEquals(listOf("low"), custom.efforts)
    }
    @Test fun keepsRecentChoicesDistinctAndProviderCatalogCapabilities() {
        val known = ModelOption("known", "Known", listOf("low", "high"), "low")
        val list = ModelSelection.options(listOf(known), listOf("old", "known"), "known")
        assertEquals(listOf("known", "old"), list.map { it.id })
        assertEquals(known, list.first())
        assertEquals(known, ModelSelection.options(emptyList(), emptyList(), "known", listOf(known)).first())
    }
    @Test fun everyTurnCarriesConcreteModelAndEffortIncludingNone() {
        for (effort in listOf("high", "medium", "none")) {
            val params = ModelSelection.turnSettings("vendor/model", effort)
            assertEquals("vendor/model", params.getString("model"))
            assertEquals(effort, params.getString("effort"))
        }
    }
    @Test fun validatesManualModelIds() {
        assertEquals("vendor/model", ModelSelection.validId(" vendor/model "))
        for (id in listOf("", "bad model", "bad\nmodel", "x".repeat(257))) {
            assertThrows(IllegalArgumentException::class.java) { ModelSelection.validId(id) }
        }
    }
}
