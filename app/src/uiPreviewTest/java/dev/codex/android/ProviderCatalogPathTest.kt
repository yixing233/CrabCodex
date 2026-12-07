package dev.codex.android

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch

class ProviderCatalogPathTest {
    private val catalog = """{"data":[{"id":"route/model"}]}"""

    @Test fun usesTheConfiguredRouteForSuccessfulAndEmptyCatalogs() = runBlocking {
        for (suffix in listOf("", "/v1")) for (body in listOf(catalog, """{"data":[]}""")) {
            CatalogServer().use { server ->
                server.replies.add(CatalogReply(body))
                val models = ProviderModelCatalog.fetch(server.baseUrl.removeSuffix("/v1") + suffix, "fixture-key")
                assertEquals(if (body == catalog) listOf("route/model") else emptyList<String>(), models.map { it.id })
                assertEquals(listOf("$suffix/models"), server.requests.map { it.path })
            }
        }
    }

    @Test fun retriesMissingRoutesInBothDirectionsAndPreservesPrefixes() = runBlocking {
        for ((suffix, paths) in listOf(
            "" to listOf("/models", "/v1/models"),
            "/v1" to listOf("/v1/models", "/models"),
            "/proxy/openai" to listOf("/proxy/openai/models", "/proxy/openai/v1/models"),
            "/proxy/openai/v1" to listOf("/proxy/openai/v1/models", "/proxy/openai/models"))) {
            CatalogServer().use { server ->
                server.replies.add(CatalogReply("missing", status = 404))
                server.replies.add(CatalogReply(catalog))
                val models = ProviderModelCatalog.fetch(server.baseUrl.removeSuffix("/v1") + suffix + "/", "fixture-key")
                assertEquals(listOf("route/model"), models.map { it.id })
                assertEquals(paths, server.requests.map { it.path })
                assertTrue(server.requests.all { it.authorization == "Bearer fixture-key" })
            }
        }
    }

    @Test fun retriesMethodMismatchAndNonCatalogLandingPages() = runBlocking {
        for (reply in listOf(CatalogReply("method", status = 405), CatalogReply("<html>home</html>"),
            CatalogReply("""{"message":"home"}"""))) {
            CatalogServer().use { server ->
                server.replies.add(reply)
                server.replies.add(CatalogReply(catalog))
                assertEquals(listOf("route/model"), ProviderModelCatalog.fetch(server.baseUrl, "fixture-key").map { it.id })
                assertEquals(listOf("/v1/models", "/models"), server.requests.map { it.path })
            }
        }
    }

    @Test fun preservesAuthenticationRateLimitAndServerErrorsWithoutRetrying() = runBlocking {
        for (status in listOf(401, 403, 429, 500, 503)) {
            CatalogServer().use { server ->
                server.replies.add(CatalogReply("private fixture-key", status = status))
                server.replies.add(CatalogReply(catalog))
                val error = runCatching { ProviderModelCatalog.fetch(server.baseUrl, "fixture-key") }.exceptionOrNull()
                assertTrue(error?.message.orEmpty().contains("HTTP $status"))
                assertFalse(error?.message.orEmpty().contains("fixture-key"))
                assertEquals(1, server.requests.size)
            }
        }
    }

    @Test fun stopsAfterOneAlternateAndReportsItsError() = runBlocking {
        for (reply in listOf(CatalogReply("private fixture-key", status = 404),
            CatalogReply("private fixture-key", status = 401), CatalogReply("<html>fixture-key</html>"))) {
            CatalogServer().use { server ->
                server.replies.add(CatalogReply("missing", status = 404))
                server.replies.add(reply)
                server.replies.add(CatalogReply(catalog))
                val error = runCatching { ProviderModelCatalog.fetch(server.baseUrl, "fixture-key") }.exceptionOrNull()
                assertNotNull(error)
                assertFalse(error?.message.orEmpty().contains("fixture-key"))
                if (reply.status == 401) assertTrue(error?.message.orEmpty().contains("HTTP 401"))
                assertEquals(listOf("/v1/models", "/models"), server.requests.map { it.path })
            }
        }
    }

    @Test fun cancellationStopsTheLookupBeforeTryingAnotherRoute() = runBlocking {
        CatalogServer().use { server ->
            val gate = CountDownLatch(1)
            server.replies.add(CatalogReply("missing", status = 404, gate = gate))
            server.replies.add(CatalogReply(catalog))
            val lookup = async { ProviderModelCatalog.fetch(server.baseUrl, "fixture-key") }
            try {
                withTimeout(5_000) { while (server.requests.isEmpty()) delay(10) }
                lookup.cancelAndJoin()
                assertTrue(lookup.isCancelled)
                assertEquals(1, server.requests.size)
            } finally { gate.countDown(); lookup.cancelAndJoin() }
        }
    }
}
