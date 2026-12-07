package dev.codex.android

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test

class SearchStoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = context.getSharedPreferences("web_search", Context.MODE_PRIVATE)

    @Before @After fun reset() {
        check(context.packageName == "dev.codex.android.preview")
        check(prefs.edit().clear().commit())
    }

    private fun chain(store: SearchStore = SearchStore(context)) =
        store.bootstrap().optJSONArray("providers")?.objects().orEmpty()

    @Test fun encryptsEachProviderAndKeepsModelAndSessionSelectionIndependent() {
        val store = SearchStore(context)
        val modelRevision = ProviderStore(context).revision()
        val originalSession = SessionSelectionStore(context).read(modelRevision)
        for (provider in SearchProvider.entries) {
            store.save(SearchConfig(provider, true), "fixture-${provider.id}")
            assertEquals("fixture-${provider.id}", chain().first { it.getString("provider") == provider.id }.getString("apiKey"))
            assertFalse(prefs.all.toString().contains("fixture-${provider.id}"))
        }
        assertEquals(4, store.list().count { it.hasKey })
        for (provider in SearchProvider.entries) {
            store.save(store.list().first { it.provider == provider }.copy(enabled = true, maxResults = 7), "")
            assertEquals(7, store.list().first { it.provider == provider }.maxResults)
            assertEquals(4, chain().size)
        }
        assertEquals(modelRevision, ProviderStore(context).revision())
        assertEquals(originalSession, SessionSelectionStore(context).read(modelRevision))
    }

    @Test fun orderDecidesPriorityAndDeletionKeepsTheRestOfTheChain() {
        val store = SearchStore(context)
        store.save(SearchConfig(SearchProvider.TAVILY, true), "fixture-tavily")
        store.save(SearchConfig(SearchProvider.EXA, true), "fixture-exa")
        assertEquals(listOf("tavily", "exa"), chain(store).map { it.getString("provider") })
        val revision = store.revision()
        assertThrows(IllegalArgumentException::class.java) { store.move(SearchProvider.TAVILY, -1) }
        assertEquals(revision, store.revision())
        assertEquals(listOf(SearchProvider.EXA, SearchProvider.TAVILY, SearchProvider.BRAVE, SearchProvider.SERPER),
            store.move(SearchProvider.EXA, -3).map { it.provider })
        assertNotEquals(revision, store.revision())
        assertEquals(listOf("exa", "tavily"), chain().map { it.getString("provider") })
        assertEquals(SearchProvider.EXA, store.read().provider)
        // Disabling the first provider promotes the next one without touching credentials.
        store.save(store.list().first { it.provider == SearchProvider.EXA }.copy(enabled = false), "")
        assertEquals(listOf("tavily"), chain().map { it.getString("provider") })
        assertEquals(SearchProvider.TAVILY, store.read().provider)
        assertEquals(2, store.list().count { it.hasKey })
        store.delete(SearchProvider.TAVILY)
        assertTrue(chain().isEmpty())
        assertFalse(store.read().enabled)
        assertEquals(1, store.list().count { it.hasKey })
        store.delete(SearchProvider.EXA)
        assertFalse(store.list().any { it.hasKey })
    }

    @Test fun savingOneProviderNeverDisablesTheOthersAndInvalidEditsAreAtomic() {
        val store = SearchStore(context)
        store.save(SearchConfig(SearchProvider.TAVILY, true), "fixture-tavily")
        val revision = store.revision()
        val edited = store.save(SearchConfig(SearchProvider.SERPER, false, maxResults = 9), "fixture-serper")
        assertEquals(SearchProvider.TAVILY, edited.provider)
        assertTrue(edited.enabled)
        assertEquals(9, store.list().first { it.provider == SearchProvider.SERPER }.maxResults)
        assertFalse(store.list().first { it.provider == SearchProvider.SERPER }.enabled)
        assertEquals(listOf("tavily"), chain(store).map { it.getString("provider") })
        assertNotEquals(revision, store.revision())
        val before = store.revision()
        assertThrows(IllegalArgumentException::class.java) { store.save(store.read().copy(endpoint = "https://proxy.test/search"), "") }
        assertEquals(before, store.revision())
        // Enabling a second provider keeps both in the chain, ordered by the saved list.
        store.save(SearchConfig(SearchProvider.SERPER, true), "")
        assertEquals(listOf("tavily", "serper"), chain(store).map { it.getString("provider") })
        assertEquals("fixture-serper", chain(store)[1].getString("apiKey"))
        assertFalse(prefs.all.toString().contains("fixture-serper"))
    }

    @Test fun migratesTheLegacySingleActiveProviderIntoTheOrderedList() {
        prefs.edit().clear().putBoolean("enabled", true).putString("active", "brave")
            .putString("brave", """{"endpoint":"https://api.search.brave.com/res/v1/web/search","maxResults":4,"secret":"legacy"}""")
            .putString("revision", "legacy-revision").commit()
        val store = SearchStore(context)
        assertEquals(listOf(SearchProvider.TAVILY, SearchProvider.BRAVE, SearchProvider.SERPER, SearchProvider.EXA), store.list().map { it.provider })
        assertTrue(store.list().first { it.provider == SearchProvider.BRAVE }.enabled)
        assertEquals("legacy-revision", store.revision())
        assertFalse(prefs.contains("active"))
        assertFalse(prefs.contains("enabled"))
    }
}
