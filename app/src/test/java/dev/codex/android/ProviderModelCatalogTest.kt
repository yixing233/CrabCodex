package dev.codex.android

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

class ProviderModelCatalogTest {
    @Test(timeout = 10000) fun sendsDesktopHeadersAndCredentialsOnBothCatalogRoutes() = runBlocking {
        val calls = CopyOnWriteArrayList<Pair<String, Map<String, List<String>>>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.use {
                calls.add(it.requestURI.path to it.requestHeaders.entries.associate { header -> header.key.lowercase() to header.value.toList() })
                val status = if (it.requestURI.path == "/proxy/models") 404 else 200
                val body = (if (status == 404) "{}" else """{"data":[{"id":"fixture/model"}]}""").toByteArray()
                it.responseHeaders.set("Content-Type", "application/json")
                it.sendResponseHeaders(status, body.size.toLong())
                it.responseBody.write(body)
            }
        }
        server.start()
        try {
            val models = ProviderModelCatalog.fetch("http://127.0.0.1:${server.address.port}/proxy", "fixture-key")
            assertEquals(listOf("fixture/model"), models.map { it.id })
            assertEquals(listOf("/proxy/models", "/proxy/v1/models"), calls.map { it.first })
            for ((_, headers) in calls) {
                assertEquals(listOf("Codex Desktop/0.174.0-alpha.17 (Windows 10.0.28000; x86_64) unknown (Codex Desktop; 26.1201.41126)"), headers["user-agent"])
                assertEquals(listOf("Codex Desktop"), headers["originator"])
                assertEquals(listOf("Bearer fixture-key"), headers["authorization"])
                assertEquals(listOf("application/json"), headers["accept"])
            }
        } finally { server.stop(0) }
    }

    @Test fun buildsVersionedAlternatesWithoutChangingOriginOrPathPrefix() {
        val origin = "https://gateway.example:8443"
        assertEquals(listOf("$origin/models", "$origin/v1/models"), ProviderModelCatalog.modelUrls(" $origin/ "))
        assertEquals(listOf("$origin/v1/models", "$origin/models"), ProviderModelCatalog.modelUrls("$origin/v1/"))
        assertEquals(listOf("$origin/proxy/openai/models", "$origin/proxy/openai/v1/models"),
            ProviderModelCatalog.modelUrls("$origin/proxy/openai"))
        assertEquals(listOf("$origin/proxy/openai/v1/models", "$origin/proxy/openai/models"),
            ProviderModelCatalog.modelUrls("$origin/proxy/openai/v1/"))
        assertEquals(listOf("$origin/v10/models", "$origin/v10/v1/models"), ProviderModelCatalog.modelUrls("$origin/v10"))
        assertThrows(IllegalArgumentException::class.java) { ProviderModelCatalog.modelUrls("$origin?key=private") }
    }

    @Test fun parsesProviderIdsAndDeduplicatesWithoutInventingModels() {
        val models = ProviderModelCatalog.parse("""{"data":[null,{}, {"id":12}, {"id":"bad id"},
            {"id":" padded "}, {"id":"vendor/fast","displayName":"Fast"}, {"id":"vendor/fast"},
            {"id":"vendor/reason","supportedReasoningEfforts":[{"reasoningEffort":"high"}],"defaultReasoningEffort":"high"}]}""")
        assertEquals(listOf("vendor/fast", "vendor/reason"), models.map { it.id })
        assertEquals("Fast", models.first().title)
        assertNull(models.first().efforts)
        assertEquals(listOf("high"), models.last().efforts)
        assertEquals("high", models.last().defaultEffort)
    }

    @Test fun distinguishesEmptyCatalogFromInvalidResponsesAndCapsResults() {
        assertTrue(ProviderModelCatalog.parse("""{"data":[]}""").isEmpty())
        assertThrows(Exception::class.java) { ProviderModelCatalog.parse("""{"error":"private detail"}""") }
        assertThrows(Exception::class.java) { ProviderModelCatalog.parse("<html>gateway error</html>") }
        val entries = (1..2100).joinToString(",") { """{"id":"model-$it"}""" }
        assertEquals(2000, ProviderModelCatalog.parse("""{"data":[$entries]}""").size)
    }

    @Test fun validatesTheAddressBeforeAnyModelIsSelected() {
        assertEquals("https://gateway.example/v1", ProviderConfig.validateBaseUrl(" https://gateway.example/v1/ "))
        assertThrows(IllegalArgumentException::class.java) { ProviderConfig.validateBaseUrl("https://gateway.example/v1/responses") }
        assertThrows(IllegalArgumentException::class.java) { ProviderConfig.validateBaseUrl("https://user:key@gateway.example/v1") }
    }

    @Test fun malformedCredentialsDoNotEnterHttpHeaderErrors() = runBlocking {
        for (key in listOf("", "private secret", "private-密钥", "private\r\nheader")) {
            val error = runCatching { ProviderModelCatalog.fetch("https://gateway.example/v1", key) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertEquals("请检查 API key 格式，使用服务商提供的原始密钥", error?.message)
        }
    }

    @Test fun modelListsRoundTripCapabilitiesAndSupportLegacyDefaults() {
        val catalog = listOf(ModelOption("a", "A", listOf("low", "high"), "high"), ModelOption("b"))
        assertEquals(catalog, ModelOption.decode(ModelOption.encode(catalog)))
        assertEquals(catalog, ProviderConfig.validateModels(catalog + catalog.first()))
        assertEquals(listOf(ModelOption("legacy")), ProviderConfig(model = "legacy").availableModels)
        assertThrows(IllegalArgumentException::class.java) { ProviderConfig.validateModels(emptyList()) }
    }
}
