package com.abdellahgo.manhwalens.learning

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal enum class ModelState {
    CHECKING, NOT_INSTALLED, DOWNLOADING_FRENCH, DOWNLOADING_ARABIC, READY, OFFLINE, FAILED
}

/** Coordinates ML Kit's persistent downloads across the main activity and scanner. */
internal object TranslationModels {
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val manager by lazy { RemoteModelManager.getInstance() }
    private val french = TranslateRemoteModel.Builder(TranslateLanguage.FRENCH).build()
    private val arabic = TranslateRemoteModel.Builder(TranslateLanguage.ARABIC).build()
    private val pending = mutableMapOf<TranslateRemoteModel, Task<Void>>()
    private var preparation: Deferred<Boolean>? = null
    private val mutableState = MutableStateFlow(ModelState.CHECKING)
    val state = mutableState.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.Main.immediate) {
        val previous = preparation
        if (previous?.isActive == true) return@withContext
        val result = try {
            if (isReady()) ModelState.READY else ModelState.NOT_INSTALLED
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ModelState.FAILED
        }
        if (previous === preparation) {
            val failed = mutableState.value in setOf(ModelState.OFFLINE, ModelState.FAILED)
            if (!failed || result == ModelState.READY) mutableState.value = result
        }
    }

    suspend fun prepare(context: Context): Boolean = withContext(Dispatchers.Main.immediate) {
        val active = preparation?.takeIf { it.isActive } ?: worker.async {
            prepareMissing(context.applicationContext)
        }.also { preparation = it }
        active.await()
    }

    private suspend fun isReady(): Boolean =
        manager.isModelDownloaded(french).awaitResult() && manager.isModelDownloaded(arabic).awaitResult()

    private suspend fun prepareMissing(context: Context): Boolean {
        try {
            for ((model, status) in listOf(
                french to ModelState.DOWNLOADING_FRENCH, arabic to ModelState.DOWNLOADING_ARABIC,
            )) {
                if (manager.isModelDownloaded(model).awaitResult()) {
                    pending.remove(model)
                    continue
                }
                if (!hasInternet(context)) {
                    mutableState.value = ModelState.OFFLINE
                    return false
                }
                mutableState.value = status
                val task = pending[model]?.takeUnless { it.isComplete }
                    ?: manager.download(model, DownloadConditions.Builder().build()).also { pending[model] = it }
                val finished = withTimeoutOrNull(180_000) {
                    task.awaitResult()
                    true
                } ?: false
                if (!finished) {
                    mutableState.value = ModelState.FAILED
                    return false
                }
                pending.remove(model)
            }
            val ready = isReady()
            mutableState.value = if (ready) ModelState.READY else ModelState.FAILED
            return ready
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableState.value = if (hasInternet(context)) ModelState.FAILED else ModelState.OFFLINE
            return false
        }
    }

    private fun hasInternet(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.activeNetwork ?: return false
        return connectivity.getNetworkCapabilities(network)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }
}
