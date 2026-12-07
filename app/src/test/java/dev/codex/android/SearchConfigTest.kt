package dev.codex.android

import org.junit.Assert.*
import org.junit.Test

class SearchConfigTest {
    @Test fun supportsFourProvidersAndValidatesFullEndpoints() {
        assertEquals(4, SearchProvider.entries.size)
        for (provider in SearchProvider.entries) {
            assertEquals(provider, SearchProvider.fromId(provider.id))
            assertEquals(provider.endpoint, SearchConfig.validate(SearchConfig(provider, endpoint = "")).endpoint)
        }
        assertEquals("http://127.0.0.1:1234/search", SearchConfig.validate(SearchConfig(endpoint = "http://127.0.0.1:1234/search")).endpoint)
        for (endpoint in listOf("http://example.test/search", "file:///root/key", "https://user:key@example.test/search",
            "https://example.test/search?key=secret", "https://example.test/#secret", "https://example.test:99999/search", "https://exa mple.test/search")) {
            assertThrows(IllegalArgumentException::class.java) { SearchConfig.validate(SearchConfig(endpoint = endpoint)) }
        }
        for (count in listOf(0, 11)) assertThrows(IllegalArgumentException::class.java) { SearchConfig.validate(SearchConfig(maxResults = count)) }
        assertThrows(IllegalArgumentException::class.java) { SearchProvider.fromId("unknown") }
    }

    @Test fun credentialsStayWithTheirProviderAndEndpoint() {
        val saved = SearchConfig(enabled = true, hasKey = true)
        assertEquals("fixture", SearchConfig.resolveKey(saved, saved, "") { "fixture" })
        assertEquals("replacement", SearchConfig.resolveKey(saved, saved.copy(endpoint = "https://proxy.test/search"), "replacement") { error("unexpected") })
        assertThrows(IllegalArgumentException::class.java) { SearchConfig.resolveKey(saved, saved.copy(endpoint = "https://proxy.test/search"), "") { "fixture" } }
        assertThrows(IllegalArgumentException::class.java) { SearchConfig.resolveKey(saved, SearchConfig(SearchProvider.EXA, true), "") { "fixture" } }
        assertThrows(IllegalArgumentException::class.java) { SearchConfig.resolveKey(SearchConfig(), SearchConfig(enabled = true), "") { error("unexpected") } }
        for (key in listOf("has space", "key\u0000secret", "key\nsecret")) {
            assertThrows(IllegalArgumentException::class.java) { SearchConfig.resolveKey(SearchConfig(), saved, key) { error("unexpected") } }
        }
        assertEquals("", SearchConfig.resolveKey(SearchConfig(), SearchConfig(), "") { error("unexpected") })
    }
}
