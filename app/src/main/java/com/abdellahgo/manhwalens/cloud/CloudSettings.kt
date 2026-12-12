package com.abdellahgo.manhwalens.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.LruCache
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.sync.Mutex

internal enum class Provider(val title: String) {
    DEEPL("DeepL"), OCR("OCR.space 2");
    val lock = Mutex()
}

internal enum class Mode { AUTO, CLOUD, LOCAL }

internal class CloudSettings(context: Context, private val name: String = "hybrid") {
    val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    fun enabled(p: Provider) = prefs.getBoolean(p.name, false)
    fun mode(p: Provider) = Mode.valueOf(prefs.getString("$p.mode", null) ?: Mode.AUTO.name)
    fun configured(p: Provider) = prefs.contains("$p.key")
    val fallback get() = prefs.getBoolean("fallback", true)
    val caching get() = prefs.getBoolean("cache", true)
    fun useRemote(p: Provider) = mode(p) != Mode.LOCAL && (enabled(p) || mode(p) == Mode.CLOUD)
    fun toggle(key: String, on: Boolean) {
        prefs.edit().putBoolean(key, on).apply()
        if (key == "cache" || key == Provider.DEEPL.name) clearCache()
    }

    private fun secret(p: Provider, create: Boolean): SecretKey {
        val alias = "$name.$p"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey ?: run {
            check(create)
            KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
        }
    }

    fun key(p: Provider): String {
        val value = prefs.getString("$p.key", null) ?: throw CloudError("Add a key in API Management")
        return try {
            val bytes = Base64.decode(value, Base64.NO_WRAP)
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, secret(p, false), GCMParameterSpec(128, bytes, 0, 12))
                doFinal(bytes, 12, bytes.size - 12).decodeToString()
            }
        } catch (_: Exception) { throw CloudError("Re-enter the API key") }
    }

    fun store(p: Provider, key: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret(p, true))
        check(cipher.iv.size == 12)
        val encrypted = Base64.encodeToString(cipher.iv + cipher.doFinal(key.toByteArray()), Base64.NO_WRAP)
        prefs.edit().putString("$p.key", encrypted).apply()
        if (p == Provider.DEEPL) clearCache()
    }

    fun remove(p: Provider) {
        val edit = prefs.edit().remove("$p.key").remove("$p.status").remove(p.name).remove("$p.mode")
        if (p == Provider.DEEPL) {
            clearCache()
            edit.remove("used").remove("limit").remove("remaining").remove("pending")
        }
        edit.apply()
    }

    fun ocrUsage(reserve: Boolean): String {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val history = prefs.getString("requests", null).orEmpty().split(',')
            .mapNotNull { it.toLongOrNull() }.filter { now - it < 31 * day }
        val today = history.count { now - it < day }
        if (reserve) {
            if (today >= 500 || history.size >= 25000) throw CloudError("Local OCR request limit")
            prefs.edit().putString("requests", (history + now).joinToString(",")).apply()
        }
        return "Device estimate · $today/500 in 24 h · " + history.size +
            "/25000 in 31 days. Daily limit shared per IP. Engine 3 unavailable."
    }

    companion object {
        val cache = LruCache<String, String>(80)
        fun clearCache() = cache.evictAll()
    }
}
