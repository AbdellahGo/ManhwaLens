package com.abdellahgo.manhwalens.learning

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import android.util.LruCache
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

internal enum class TranslationPhase { WAITING, FRENCH_MODEL, ARABIC_MODEL, TRANSLATING, OFFLINE, MODEL_FAILED, FAILED }

/** The only network operation is an explicitly requested ML Kit model download. */
internal class ArabicTranslation(context: Context) : AutoCloseable {
    private val lock = Mutex()
    private val cache = LruCache<String, String>(80)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val modelManager = RemoteModelManager.getInstance()
    private var translator: Translator? = null
    private var closed = false

    fun cached(text: String): String? = cache.get(text)

    suspend fun translate(text: String, status: (TranslationPhase) -> Unit): String? {
        if (text.isBlank() || closed) return null
        status(TranslationPhase.WAITING)
        return lock.withLock {
            if (closed) return@withLock null
            cached(text)?.let {
                trace("translation cached")
                return@withLock it
            }
            val modelsReady = try {
                ensureModels(status)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                trace("model error ${(failure as? MlKitException)?.errorCode ?: failure.javaClass.simpleName}")
                status(if (hasInternet()) TranslationPhase.MODEL_FAILED else TranslationPhase.OFFLINE)
                false
            }
            if (!modelsReady) return@withLock null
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
                cache.put(text, output)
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

    private suspend fun ensureModels(status: (TranslationPhase) -> Unit): Boolean {
        for ((language, progress) in models) {
            val model = TranslateRemoteModel.Builder(language).build()
            if (modelManager.isModelDownloaded(model).awaitResult()) continue
            if (!hasInternet()) {
                status(TranslationPhase.OFFLINE)
                trace("model missing while offline")
                return false
            }
            status(progress)
            trace("model downloading $language")
            val finished = withTimeoutOrNull(180_000) {
                modelManager.download(model, DownloadConditions.Builder().build()).awaitResult()
                true
            } ?: false
            if (!finished) {
                status(TranslationPhase.MODEL_FAILED)
                return false
            }
            trace("model ready $language")
        }
        return true
    }

    private fun hasInternet(): Boolean {
        val network = connectivity.activeNetwork ?: return false
        return connectivity.getNetworkCapabilities(network)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun trace(event: String) {
        if (debug) Log.i("ManhwaStudy", event)
    }

    override fun close() {
        closed = true
        translator?.close()
        translator = null
        cache.evictAll()
    }

    private companion object {
        val models = listOf(
            TranslateLanguage.FRENCH to TranslationPhase.FRENCH_MODEL,
            TranslateLanguage.ARABIC to TranslationPhase.ARABIC_MODEL,
        )
    }
}

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        when {
            task.isSuccessful -> continuation.resume(task.result)
            task.isCanceled -> continuation.cancel()
            else -> continuation.resumeWithException(checkNotNull(task.exception))
        }
    }
}
