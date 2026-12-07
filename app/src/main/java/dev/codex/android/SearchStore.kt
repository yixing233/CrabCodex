package dev.codex.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SearchStore(context: Context) {
    private val prefs = context.getSharedPreferences("web_search", Context.MODE_PRIVATE)
    // Keystore alias is persisted data: renaming it would orphan secrets encrypted by earlier releases.
    private val alias = "codex_android_search_v1"

    init { migrate() }

    private fun entry(provider: SearchProvider): JSONObject = JSONObject(prefs.getString(provider.id, "{}").orEmpty())
    private fun config(provider: SearchProvider): SearchConfig {
        val entry = entry(provider)
        return SearchConfig(provider, entry.optBoolean("enabled", false), entry.optString("endpoint", provider.endpoint),
            entry.optInt("maxResults", 5), entry.optString("secret").isNotEmpty())
    }

    private fun order(): List<SearchProvider> {
        val saved = runCatching { JSONArray(prefs.getString("order", "[]").orEmpty()).objects() }
            .getOrNull().orEmpty().mapNotNull { value -> SearchProvider.entries.find { it.id == value.string("id") } }
        return (saved + SearchProvider.entries).distinct()
    }

    /** Earlier releases kept one global switch and one active provider; carry that choice into the ordered list. */
    private fun migrate() = synchronized(lock) {
        if (prefs.contains("order")) return@synchronized
        val editor = prefs.edit().putString("order", encodeOrder(SearchProvider.entries))
        val active = prefs.getString("active", null)
        if (prefs.getBoolean("enabled", false) && active != null) {
            SearchProvider.entries.find { it.id == active }?.let { provider ->
                editor.putString(provider.id, entry(provider).put("enabled", true).toString())
            }
        }
        editor.remove("enabled").remove("active")
        check(editor.commit()) { "搜索配置迁移失败，请重试" }
    }

    private fun encodeOrder(providers: List<SearchProvider>): String =
        JSONArray(providers.map { json("id" to it.id) }).toString()

    /** Providers in priority order; the first enabled one answers until it fails. */
    fun list(): List<SearchConfig> = synchronized(lock) { order().map(::config) }
    fun read(): SearchConfig = synchronized(lock) { list().firstOrNull { it.enabled } ?: config(order().first()) }
    fun revision(): String = synchronized(lock) { prefs.getString("revision", "disabled").orEmpty() }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private fun decrypt(encrypted: String): String {
        try {
            val data = Base64.decode(encrypted, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
            return cipher.doFinal(data.copyOfRange(12, data.size)).toString(Charsets.UTF_8)
        } catch (_: Exception) { error("搜索密钥读取失败，请重新输入 API key") }
    }

    fun save(settings: SearchConfig, enteredKey: String): SearchConfig = synchronized(lock) {
        val next = SearchConfig.validate(settings)
        val previous = config(next.provider)
        val secret = SearchConfig.resolveKey(previous, next, enteredKey) { "saved" }
        val encrypted = if (enteredKey.trim().isEmpty()) entry(next.provider).optString("secret") else {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            Base64.encodeToString(cipher.iv + cipher.doFinal(secret.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }
        // Every provider keeps its own switch and credentials, so saving one never disturbs the others.
        val stored = json("endpoint" to next.endpoint, "maxResults" to next.maxResults, "secret" to encrypted, "enabled" to next.enabled)
        check(prefs.edit().putString(next.provider.id, stored.toString())
            .putString("revision", UUID.randomUUID().toString()).commit()) { "搜索配置保存失败，请重试" }
        read()
    }

    fun delete(provider: SearchProvider): SearchConfig = synchronized(lock) {
        check(prefs.edit().remove(provider.id).putString("revision", UUID.randomUUID().toString()).commit()) {
            "搜索配置删除失败，请重试"
        }
        read()
    }

    /** Moves one provider earlier or later in the fallback order and persists it immediately. */
    fun move(provider: SearchProvider, delta: Int): List<SearchConfig> = synchronized(lock) {
        val providers = order().toMutableList()
        val index = providers.indexOf(provider)
        val target = index + delta
        require(index >= 0 && target in providers.indices) { "该供应商已在列表边缘" }
        providers.removeAt(index)
        providers.add(target, provider)
        check(prefs.edit().putString("order", encodeOrder(providers))
            .putString("revision", UUID.randomUUID().toString()).commit()) { "搜索顺序保存失败，请重试" }
        list()
    }

    fun bootstrap(): JSONObject = synchronized(lock) {
        val ordered = list().filter { it.enabled }
        if (ordered.isEmpty()) return@synchronized json("enabled" to false, "revision" to revision())
        val providers = JSONArray()
        ordered.forEach { config ->
            SearchConfig.validate(config)
            providers.put(json("provider" to config.provider.id, "endpoint" to config.endpoint, "maxResults" to config.maxResults,
                "apiKey" to decrypt(entry(config.provider).getString("secret"))))
        }
        json("enabled" to true, "providers" to providers, "revision" to revision())
    }

    companion object { private val lock = Any() }
}
