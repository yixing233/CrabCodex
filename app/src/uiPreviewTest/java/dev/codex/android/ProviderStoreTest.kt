package dev.codex.android

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test

/** Uses the separate preview package, never the user's production credentials. */
class ProviderStoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = context.getSharedPreferences("provider", Context.MODE_PRIVATE)

    @Before @After fun reset() = resetProviderFixtures(context)

    @Test fun encryptsReloadsAndRetainsEachKey() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作", "https://gateway.example/v1/", "vendor/model", "first-fixture-key")
        val second = store.save(null, "备用", first.baseUrl, "vendor/second", "second-fixture-key")
        assertNotEquals(first.id, second.id)
        assertEquals(2, ProviderStore(context).list().size)
        val raw = prefs.getString("profiles", "")!!
        assertFalse(raw.contains("first-fixture-key"))
        assertFalse(raw.contains("second-fixture-key"))
        assertEquals("second-fixture-key", ProviderStore(context).bootstrap().getString("apiKey"))
        store.select(first.profileId)
        assertEquals("first-fixture-key", store.bootstrap().getString("apiKey"))
        val edited = store.save(first.profileId, "工作新名称", first.baseUrl, "another/model", "")
        assertEquals(first.id, edited.id)
        assertEquals(first.profileId, edited.profileId)
        assertEquals("工作新名称", edited.label)
        assertEquals("another/model", store.bootstrap().getString("model"))
        assertEquals("first-fixture-key", store.bootstrap().getString("apiKey"))
        store.select(second.profileId)
        assertEquals("second-fixture-key", store.bootstrap().getString("apiKey"))
    }

    @Test fun rejectsInvalidEditsWithoutMutatingTheActiveProfile() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作", "https://gateway.example/v1", "model", "fixture-key")
        val revision = store.revision()
        assertThrows(IllegalArgumentException::class.java) {
            store.save(first.profileId, "工作", "https://new.example/v1", "model", "")
        }
        assertThrows(IllegalArgumentException::class.java) { store.save(null, "新建", first.baseUrl, "model", "") }
        assertThrows(IllegalStateException::class.java) { store.save("missing", "失效", first.baseUrl, "model", "key") }
        assertThrows(IllegalStateException::class.java) { store.select("missing") }
        assertEquals(first, store.read())
        assertEquals(revision, store.revision())
        val moved = store.save(first.profileId, "工作", "https://new.example/v1", "model", "replacement-key")
        assertNotEquals(first.id, moved.id)
        assertEquals(first.profileId, moved.profileId)
        assertEquals("replacement-key", store.bootstrap().getString("apiKey"))
    }

    @Test fun officialSwitchAndDeletionPreserveOtherProfilesAndTheirKeys() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作", "https://gateway.example/v1", "model", "first-key")
        val second = store.save(null, "备用", first.baseUrl, "model", "second-key")
        val revision = store.revision()
        store.select(second.profileId)
        assertEquals(revision, store.revision())
        store.delete(first.profileId)
        assertEquals(revision, store.revision())
        assertEquals(second, store.read())
        assertEquals("second-key", store.bootstrap().getString("apiKey"))
        store.select(null)
        assertNotEquals(revision, store.revision())
        assertFalse(store.bootstrap().has("apiKey"))
        assertFalse(store.bootstrap().has("id"))
        assertEquals(1, store.list().size)
        store.select(second.profileId)
        val activeRevision = store.revision()
        store.delete(second.profileId)
        assertFalse(store.read().enabled)
        assertTrue(store.list().isEmpty())
        assertNotEquals(activeRevision, store.revision())
        assertFalse(prefs.getString("profiles", "")!!.contains("secret"))
    }

    @Test fun migratesLegacyCiphertextAndKeepsHistoryAndModelPreferences() {
        for (enabled in listOf(true, false)) {
            reset()
            val store = ProviderStore(context)
            val original = store.save(null, "旧配置", "https://gateway.example/v1", "old-model", "legacy-key")
            val ciphertext = JSONArray(prefs.getString("profiles", "[]")).getJSONObject(0).getString("secret")
            val legacy = ProviderConfig.validate(original.baseUrl, original.model)
            val selections = ModelSelectionStore(context)
            selections.save(legacy.id, "last-used-model", "ultra")
            prefs.edit().clear().putBoolean("enabled", enabled).putString("baseUrl", legacy.baseUrl)
                .putString("model", legacy.model).putString("secret", ciphertext).putString("revision", "legacy-revision").commit()
            val migrated = ProviderStore(context)
            val config = migrated.list().single()
            assertEquals(legacy.id, config.id)
            assertEquals("legacy-revision", migrated.revision())
            assertEquals(enabled, migrated.read().enabled)
            assertFalse(prefs.contains("secret"))
            assertEquals(ciphertext, JSONArray(prefs.getString("profiles", "[]")).getJSONObject(0).getString("secret"))
            assertEquals("last-used-model", selections.model(config.id))
            assertEquals("ultra", selections.effort(config.id, "last-used-model"))
            migrated.select(config.profileId)
            assertEquals("legacy-key", migrated.bootstrap().getString("apiKey"))
            assertEquals(config.profileId, ProviderStore(context).list().single().profileId)
        }
    }

    @Test fun modelAndEffortPreferencesStaySeparateForProfilesAtTheSameUrl() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作", "https://gateway.example/v1", "model", "first-key")
        val second = store.save(null, "备用", first.baseUrl, "model", "second-key")
        ModelSelectionStore(context).apply {
            save(first.id, "model-a", "ultra")
            save(first.id, "model-b", "low")
            save(second.id, "model-a", "high")
        }
        val selections = ModelSelectionStore(context)
        store.select(first.profileId)
        assertEquals("model-b", selections.model(store.read().id))
        assertEquals("ultra", selections.effort(store.read().id, "model-a"))
        store.select(second.profileId)
        assertEquals("model-a", selections.model(store.read().id))
        assertEquals("high", selections.effort(store.read().id, "model-a"))
    }

    @Test fun sessionSelectionSurvivesUpgradeButNotAnInterruptedProviderSwitch() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作", "https://gateway.example/v1", "model", "first-key")
        val runtime = context.getSharedPreferences("runtime", Context.MODE_PRIVATE)
        runtime.edit().putString("thread", "legacy-thread").commit()
        val sessions = SessionSelectionStore(context)
        assertEquals("legacy-thread", sessions.read(store.revision()))
        assertEquals("legacy-thread", SessionSelectionStore(context).read(store.revision()))
        // Simulates process death after the profile commit but before the UI clears its session.
        store.save(null, "备用", first.baseUrl, "model", "second-key")
        assertNull(SessionSelectionStore(context).read(store.revision()))
        sessions.save("new-thread", store.revision())
        assertEquals("new-thread", SessionSelectionStore(context).read(store.revision()))
        store.select(first.profileId)
        assertNull(sessions.read(store.revision()))
        sessions.clear()
        assertNull(sessions.read(store.revision()))
    }
}

internal fun resetProviderFixtures(context: Context) {
    check(context.packageName in setOf("dev.codex.android.preview", "dev.codex.android.settings.preview"))
    for (name in listOf("provider", "model_selection", "runtime")) {
        check(context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit())
    }
}
