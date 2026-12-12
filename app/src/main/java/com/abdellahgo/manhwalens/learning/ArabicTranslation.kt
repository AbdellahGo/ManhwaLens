package com.abdellahgo.manhwalens.learning

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import com.abdellahgo.manhwalens.cloud.CloudSettings
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.withLock

internal enum class TranslationPhase { WAITING, FRENCH_MODEL, ARABIC_MODEL, TRANSLATING, OFFLINE, MODEL_FAILED, FAILED }

/** The only network operation is an explicitly requested ML Kit model download. */
internal class ArabicTranslation(context: Context) : AutoCloseable {
    private val lock = com.abdellahgo.manhwalens.ocr.inferenceGate
    private val settings = CloudSettings(context)
    private val appContext = context.applicationContext
    private val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private var translator: Translator? = null
    private var closed = false

    fun cached(text: String): String? = if (settings.caching) CloudSettings.cache.get("local:$text") else null

    suspend fun translate(text: String, status: (TranslationPhase) -> Unit): String? {
        if (text.isBlank() || closed) return null
        status(TranslationPhase.WAITING)
        cached(text)?.let { return it }
        // Model checks/downloads must never stall OCR.
        if (!prepareModels(status)) return null
        return lock.withLock {
            if (closed) return@withLock null
            cached(text)?.let {
                trace("translation cached")
                return@withLock it
            }
            try {
                status(TranslationPhase.TRANSLATING)
                val client = translator ?: Translation.getClient(
                    TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.FRENCH)
                        .setTargetLanguage(TranslateLanguage.ARABIC).build()
                ).also { translator = it }
                val output = client.translate(text).awaitResult()
                if (output.isBlank()) {
                    status(TranslationPhase.FAILED)
                    return@withLock null
                }
                if (settings.caching) CloudSettings.cache.put("local:$text", output)
                trace("translation complete")
                output
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                trace("translation error ${(failure as? MlKitException)?.errorCode ?: failure.javaClass.simpleName}")
                status(TranslationPhase.FAILED)
                null
            }
        }
    }

    private suspend fun prepareModels(status: (TranslationPhase) -> Unit): Boolean = coroutineScope {
        val phases = launch(start = CoroutineStart.UNDISPATCHED) {
            TranslationModels.state.collect {
                when (it) {
                    ModelState.DOWNLOADING_FRENCH -> status(TranslationPhase.FRENCH_MODEL)
                    ModelState.DOWNLOADING_ARABIC -> status(TranslationPhase.ARABIC_MODEL)
                    else -> Unit
                }
            }
        }
        try {
            TranslationModels.prepare(appContext).also { ready ->
                if (!ready) {
                    status(if (TranslationModels.state.value == ModelState.OFFLINE) TranslationPhase.OFFLINE
                        else TranslationPhase.MODEL_FAILED)
                }
            }
        } finally {
            phases.cancel()
        }
    }

    private fun trace(event: String) {
        if (debug) Log.i("ManhwaStudy", event)
    }

    override fun close() {
        closed = true
        translator?.close()
        translator = null
        CloudSettings.clearCache()
    }

}

internal suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        when {
            task.isSuccessful -> continuation.resume(task.result)
            task.isCanceled -> continuation.resumeWithException(IllegalStateException("ML Kit task canceled"))
            else -> continuation.resumeWithException(checkNotNull(task.exception))
        }
    }
}
