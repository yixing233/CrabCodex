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

class ProviderStore(context: Context) {
    private val prefs = context.getSharedPreferences("provider", Context.MODE_PRIVATE)
    // Keystore alias is persisted data: renaming it would orphan secrets encrypted by earlier releases.
    private val alias = "codex_android_provider_v1"

    init { synchronized(lock) { migrate() } }

    /** Copy ciphertext without decrypting it or changing the active runtime revision. */
    private fun migrate() {
        if (prefs.getInt("schema", 0) >= 2) return
        val entries = JSONArray()
        var active = ""
        if (prefs.contains("secret")) {
            val id = UUID.randomUUID().toString()
            val config = ProviderConfig.validate(prefs.getString("baseUrl", "").orEmpty(), prefs.getString("model", "").orEmpty())
            entries.put(json("profileId" to id, "name" to config.label, "baseUrl" to config.baseUrl,
                "model" to config.model, "secret" to prefs.getString("secret", ""), "historyScope" to ""))
            if (prefs.getBoolean("enabled", false)) active = id
        }
        check(prefs.edit().putInt("schema", 2).putString("profiles", entries.toString()).putString("active", active)
            .remove("enabled").remove("baseUrl").remove("model").remove("secret").commit()) { "供应商配置迁移失败，请重试" }
    }

    private fun entries(): List<JSONObject> = JSONArray(prefs.getString("profiles", "[]")).objects()
    private fun config(entry: JSONObject) = ProviderConfig(true, entry.getString("baseUrl"), entry.getString("model"),
        entry.string("secret").isNotEmpty(), entry.getString("profileId"), entry.string("name"), entry.string("historyScope"),
        entry.optJSONArray("models")?.let { ModelOption.decode(it.toString()) }.orEmpty())

    fun list(): List<ProviderConfig> = synchronized(lock) { entries().map(::config) }
    fun read(): ProviderConfig = synchronized(lock) {
        entries().find { it.string("profileId") == prefs.getString("active", "") }?.let(::config) ?: ProviderConfig()
    }
    fun revision(): String = synchronized(lock) { prefs.getString("revision", "official").orEmpty() }

    /** Read the edited profile's credential without activating or saving it. */
    fun catalogKey(profileId: String?, baseUrl: String, enteredKey: String): String = synchronized(lock) {
        val address = ProviderConfig.validateBaseUrl(baseUrl)
        val entry = profileId?.let { id -> entries().find { it.string("profileId") == id }
            ?: error("供应商已被删除，请重新添加") }
        val previous = entry?.let(::config) ?: ProviderConfig()
        ProviderConfig.resolveKey(previous, previous.copy(baseUrl = address), enteredKey) {
            decrypt(entry!!.getString("secret"))
        }
    }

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
        } catch (_: Exception) { error("密钥读取失败，请重新输入 API key") }
    }
    fun save(profileId: String?, name: String, baseUrl: String, model: String, enteredKey: String): ProviderConfig =
        save(profileId, name, baseUrl, listOf(ModelOption(model)), enteredKey, model)

    fun save(profileId: String?, name: String, baseUrl: String, models: List<ModelOption>, enteredKey: String,
        preferredModel: String = ""): ProviderConfig = synchronized(lock) {
        val entries = entries().toMutableList()
        val previous = profileId?.let { id -> entries.find { it.string("profileId") == id }
            ?: error("供应商已被删除，请重新添加") }
        val id = profileId ?: UUID.randomUUID().toString()
        val catalog = ProviderConfig.validateModels(models)
        val selected = preferredModel.takeIf { selected -> catalog.any { it.id == selected } }
            ?: previous?.string("model")?.takeIf { selected -> catalog.any { it.id == selected } }
            ?: catalog.first().id
        val next = ProviderConfig.validate(baseUrl, selected).copy(profileId = id, name = ProviderConfig.validateName(name),
            historyScope = previous?.string("historyScope") ?: id, models = catalog)
        val secret = ProviderConfig.resolveKey(previous?.let(::config) ?: ProviderConfig(), next, enteredKey) {
            decrypt(previous!!.getString("secret"))
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = Base64.encodeToString(cipher.iv + cipher.doFinal(secret.toByteArray()), Base64.NO_WRAP)
        val entry = json("profileId" to id, "name" to next.name, "baseUrl" to next.baseUrl,
            "model" to next.model, "models" to JSONArray(ModelOption.encode(catalog)), "secret" to encrypted, "historyScope" to next.historyScope)
        val index = entries.indexOfFirst { it.string("profileId") == id }
        if (index < 0) entries.add(entry) else entries[index] = entry
        check(prefs.edit().putString("profiles", JSONArray(entries).toString()).putString("active", id)
            .putString("revision", UUID.randomUUID().toString()).commit()) { "供应商保存失败，请重试" }
        next
    }

    /** Catalog changes do not restart the CLI or alter the credential revision. */
    fun cacheModels(profileId: String, models: List<ModelOption>, expectedRevision: String): Boolean = synchronized(lock) {
        if (revision() != expectedRevision) return@synchronized false
        val catalog = ProviderConfig.validateModels(models)
        val entries = entries()
        val entry = entries.find { it.string("profileId") == profileId } ?: return@synchronized false
        entry.put("models", JSONArray(ModelOption.encode(catalog)))
        if (catalog.none { it.id == entry.string("model") }) entry.put("model", catalog.first().id)
        check(prefs.edit().putString("profiles", JSONArray(entries).toString()).commit()) { "模型列表保存失败，请重试" }
        true
    }

    /** Null selects the official account; inactive configurations are retained. */
    fun select(profileId: String?): ProviderConfig = synchronized(lock) {
        val next = if (profileId == null) ProviderConfig() else
            entries().find { it.string("profileId") == profileId }?.let(::config) ?: error("供应商已被删除")
        if (read().profileId != next.profileId) {
            check(prefs.edit().putString("active", next.profileId).putString("revision", UUID.randomUUID().toString()).commit()) {
                "供应商切换失败，请重试"
            }
        }
        next
    }

    fun delete(profileId: String): ProviderConfig = synchronized(lock) {
        val entries = entries()
        require(entries.any { it.string("profileId") == profileId }) { "供应商已被删除" }
        val editor = prefs.edit().putString("profiles", JSONArray(entries.filterNot { it.string("profileId") == profileId }).toString())
        if (read().profileId == profileId) editor.putString("active", "").putString("revision", UUID.randomUUID().toString())
        check(editor.commit()) { "供应商删除失败，请重试" }
        // The Keystore key is shared by remaining profiles; remove only this profile's ciphertext.
        read()
    }
    /** Sent once over a private pipe, never in process arguments or the filesystem. */
    fun bootstrap(): JSONObject = synchronized(lock) {
        val config = read()
        if (!config.enabled) return@synchronized json("revision" to revision())
        ProviderConfig.validate(config.baseUrl, config.model)
        val entry = entries().first { it.string("profileId") == config.profileId }
        json("id" to config.id, "baseUrl" to config.baseUrl, "model" to config.model,
            "apiKey" to decrypt(entry.getString("secret")), "revision" to revision(),
            "models" to JSONArray(config.availableModels.map { model -> json("id" to model.id,
                "contextWindow" to model.contextWindow, "maxOutputTokens" to model.maxOutputTokens) }))
    }

    companion object { private val lock = Any() }
}
