package com.abdellahgo.manhwalens.cloud

import android.content.Context
import com.abdellahgo.manhwalens.learning.ArabicTranslation
import com.abdellahgo.manhwalens.learning.TranslationPhase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class HybridTranslation(context: Context, private val api: ProviderApi) : AutoCloseable {
    private val local = ArabicTranslation(context)
    private val gate = Mutex()
    private val p = Provider.DEEPL
    private val settings = api.settings

    fun cached(text: String): String? {
        if (!settings.caching) return null
        return if (settings.useRemote(p)) {
            if (settings.enabled(p)) CloudSettings.cache.get("DeepL:$text") else null
        } else local.cached(text)?.let { "ML Kit\n$it" }
    }

    suspend fun translate(text: String, status: (TranslationPhase) -> Unit): String? = gate.withLock {
        cached(text)?.let { return@withLock it }
        var label = "ML Kit"
        if (settings.useRemote(p)) {
            status(TranslationPhase.TRANSLATING)
            try {
                val value = "DeepL\n" + api.translate(text)
                if (settings.caching) CloudSettings.cache.put("DeepL:$text",value)
                return@withLock value
            } catch (e: CloudError) {
                if (!settings.fallback) return@withLock "DeepL · " + e.reason
                label = "ML Kit · fallback (" + e.reason + ")"
            }
        }
        local.translate(text,status)?.let { "$label\n$it" }
    }

    override fun close() {
        local.close()
        CloudSettings.clearCache()
    }
}
