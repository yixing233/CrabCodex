package dev.codex.android

import org.junit.Assert.*
import org.junit.Test

class ProviderConfigTest {
    @Test fun normalizesBaseUrlAndKeepsModelAlias() {
        val config = ProviderConfig.validate(" https://gateway.example/v1/ ", " vendor/model ")
        assertEquals("https://gateway.example/v1", config.baseUrl)
        assertEquals("vendor/model", config.model)
        assertEquals("gateway.example", config.label)
        assertEquals(config.id, ProviderConfig.validate(config.baseUrl, "another-model").id)
        assertNotEquals(config.id, ProviderConfig.validate("https://second.example/v1", config.model).id)
        assertEquals("openai", config.copy(enabled = false).id)
    }
    @Test fun rejectsAmbiguousEndpointsAndInvalidModels() {
        for (url in listOf("", "gateway.example", "file:///tmp/key", "https://user:secret@gateway.example/v1",
            "https://gateway.example/v1?key=secret", "https://gateway.example/v1#fragment",
            "https://gateway.example/v1/responses", "https://gateway.example/v1/chat/completions",
            "https://gateway.example:70000/v1")) {
            assertThrows(url, IllegalArgumentException::class.java) { ProviderConfig.validate(url, "model") }
        }
        for (model in listOf("", "bad\nmodel", "bad model")) {
            assertThrows(IllegalArgumentException::class.java) { ProviderConfig.validate("https://gateway.example/v1", model) }
        }
    }
    @Test fun retainsKeyOnlyForSameDestination() {
        val previous = ProviderConfig.validate("https://first.example/v1", "model")
        val second = ProviderConfig.validate("https://second.example/v1", "model")
        assertEquals("saved-key", ProviderConfig.resolveKey(previous, previous.copy(model = "new"), "") { "saved-key" })
        assertThrows(IllegalArgumentException::class.java) { ProviderConfig.resolveKey(previous, second, "") { error("must not decrypt") } }
        assertEquals("replacement", ProviderConfig.resolveKey(previous, second, " replacement ") { error("must not decrypt") })
        assertThrows(IllegalArgumentException::class.java) { ProviderConfig.resolveKey(ProviderConfig(), second, "") { "" } }
        assertThrows(IllegalArgumentException::class.java) { ProviderConfig.resolveKey(previous, second, "key\r\nheader") { "" } }
    }

    @Test fun separatesSameEndpointProfilesButPreservesLegacyHistory() {
        val legacy = ProviderConfig.validate("https://gateway.example/v1", "model")
        val first = legacy.copy(profileId = "first", historyScope = "first", name = "工作")
        val second = legacy.copy(profileId = "second", historyScope = "second")
        assertNotEquals(first.id, second.id)
        assertNotEquals(legacy.id, first.id)
        assertEquals(legacy.id, legacy.copy(profileId = "migrated").id)
        assertEquals(first.id, first.copy(name = "改名", model = "other-model").id)
        assertEquals("工作", first.label)
        assertEquals("openai", first.copy(enabled = false).id)
    }

    @Test fun validatesNamesAndUsesTheSameModelLimitsAsThePicker() {
        assertEquals("工作", ProviderConfig.validateName("  工作  "))
        assertEquals("", ProviderConfig.validateName("  "))
        for (name in listOf("x".repeat(61), "bad\nname", "bad\u0000name")) {
            assertThrows(IllegalArgumentException::class.java) { ProviderConfig.validateName(name) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProviderConfig.validate("https://gateway.example/v1", "x".repeat(257))
        }
    }
}
