// SPDX-License-Identifier: GPL-3.0-or-later
// Independent Android engine. Uses the Sherpa-ONNX v2.0.4 Android Piper example (Apache-2.0).
package org.siwis.local

import android.media.AudioFormat
import android.os.SystemClock
import android.speech.tts.*
import android.util.Log
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText
import com.k2fsa.sherpa.onnx.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.util.LruCache
import java.io.ByteArrayOutputStream

private data class Key(val text: String, val rate: Int, val voice: String, val version: String = "3aa81dc9")
private data class Clip(val pcm: ByteArray, val created: Long)
private const val MAX_CLIP = 512 * 1024
private val cache = object : LruCache<Key, Clip>(3 * 1024 * 1024) {
    override fun sizeOf(key: Key, value: Clip) = value.pcm.size + key.text.length * 2
}
private val lock = Any()
private val timer = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
private var idle: ScheduledFuture<*>? = null
private var synth: OfflineTts? = null
@Volatile private var owner: ReadingService? = null

private fun Context.load(): OfflineTts {
        piperPhonemizeInitialize(applicationContext)
        val vits = OfflineTtsVitsModelConfig(model = "fr_FR-siwis-medium.onnx", tokens = "tokens.txt")
        val model = OfflineTtsModelConfig(vits = vits, numThreads = 2)
        return OfflineTts(assets, OfflineTtsConfig(model = model))
    }


private fun release() {
    cache.evictAll()
    if (synth == null) return
    synth?.release()
    synth = null
    Log.i("Siwis", "model and cache released")
}

private fun Service.trim(level: Int) {
    if (level !in 10..15 && level < 40) return
    val info = android.app.ActivityManager.MemoryInfo()
    getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(info)
    val unload = level == 15 || info.lowMemory || owner == null
    Log.i("Siwis","trim=$level low=${info.lowMemory} unload=$unload")
    timer.execute { synchronized(lock) {
        if (unload && (level == 15 || info.lowMemory || owner == null)) release()
        else if (level == 10) cache.evictAll()
    } }
}

// An explicit signature-protected binding keeps the model warm independently of Activity lifetime.
class ReadingService : Service() {
    override fun onBind(intent: Intent): Binder {
        owner = this
        val activated = intent.getLongExtra("activated",SystemClock.elapsedRealtime())
        timer.execute {
            synchronized(lock) {
                if (owner !== this) return@synchronized
                idle?.cancel(false)
                val start = SystemClock.elapsedRealtime()
                try {
                    if (synth == null) synth = load()
                    check(checkNotNull(synth).sampleRate() > 0)
                    val now = SystemClock.elapsedRealtime()
                    Log.i("Siwis", "nativeReady init="+(now-start)+" activation="+(now-activated))
                } catch (_: Exception) { Log.w("Siwis","Preload unavailable") }
                catch (_: LinkageError) { Log.w("Siwis","Runtime unavailable") }
            }
        }
        return Binder()
    }

    override fun onTrimMemory(level: Int) = trim(level)
    override fun onDestroy() {
        if (owner === this) owner = null
        timer.execute { synchronized(lock) { if (owner == null) release() } }
        super.onDestroy()
    }
}

class SiwisService : TextToSpeechService() {
    @Volatile private var stopped = false
    @Volatile private var closed = false

    private val french = Voice("fr-FR-siwis-medium", java.util.Locale.FRANCE,
        Voice.QUALITY_HIGH, Voice.LATENCY_NORMAL, false, emptySet())
    override fun onGetVoices() = listOf(french)
    override fun onGetDefaultVoiceNameFor(lang: String, country: String, variant: String) =
        if (onIsLanguageAvailable(lang, country, variant) >= 0) french.name else null
    override fun onIsValidVoiceName(name: String) =
        if (name == french.name) TextToSpeech.SUCCESS else TextToSpeech.ERROR
    override fun onLoadVoice(name: String) = onIsValidVoiceName(name)

    override fun onGetLanguage() = arrayOf("fra", "FRA", "")
    override fun onIsLanguageAvailable(lang: String, country: String, variant: String) = when {
        lang != "fra" && lang != "fr" -> TextToSpeech.LANG_NOT_SUPPORTED
        country == "FRA" || country == "FR" -> TextToSpeech.LANG_COUNTRY_AVAILABLE
        else -> TextToSpeech.LANG_AVAILABLE
    }

    override fun onLoadLanguage(lang: String, country: String, variant: String) =
        onIsLanguageAvailable(lang, country, variant)

    override fun onStop() { stopped = true }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        synchronized(lock) {
            if (closed) return
            idle?.cancel(false)
            stopped = false
            val start = SystemClock.elapsedRealtime()
            try {
                val engine = synth ?: load().also { synth = it }
                val ready = SystemClock.elapsedRealtime()
                if (stopped) return
                val key = Key(request.charSequenceText.toString(), request.speechRate, french.name)
                val cached = if (owner != null) cache.get(key) else null
                if (cached != null && ready - cached.created < 180_000) {
                    check(callback.start(engine.sampleRate(), AudioFormat.ENCODING_PCM_16BIT, 1) == TextToSpeech.SUCCESS)
                    var offset = 0
                    while (!stopped && offset < cached.pcm.size) {
                        val size = minOf(callback.maxBufferSize, cached.pcm.size - offset)
                        check(callback.audioAvailable(cached.pcm, offset, size) == TextToSpeech.SUCCESS)
                        offset += size
                    }
                    if (!stopped) {
                        callback.done()
                        Log.i("Siwis","hit firstPCM="+(ready-start)+" samples="+offset/2)
                    }
                    return
                }
                var capture = if (owner != null) ByteArrayOutputStream() else null
                val result = checkNotNull(piperPhonemizeText(key.text, "fr"))
                val phones = try {
                    Array(result.numSentences) { result.getPhonemes(it) }
                } finally {
                    result.close()
                }
                check(phones.isNotEmpty())
                val config = GenerationConfig(speed = (request.speechRate / 100f).coerceIn(0.5f, 2f),
                    phonemeCodepoints = phones)
                if (stopped) return
                check(callback.start(engine.sampleRate(), AudioFormat.ENCODING_PCM_16BIT, 1) == TextToSpeech.SUCCESS)
                val buffer = ByteBuffer.allocate(callback.maxBufferSize).order(ByteOrder.LITTLE_ENDIAN)
                var first = -1L
                var count = 0
                var failed = false
                engine.generateWithConfigAndCallback("", config) { samples ->
                    if (first < 0 && samples.isNotEmpty()) first = SystemClock.elapsedRealtime() - start
                    var cursor = 0
                    while (!stopped && !failed && cursor < samples.size) {
                        buffer.clear()
                        while (buffer.remaining() >= 2 && cursor < samples.size) {
                            buffer.putShort((samples[cursor++].coerceIn(-1f, 1f) * 32767).toInt().toShort())
                        }
                        failed = callback.audioAvailable(buffer.array(), 0, buffer.position()) != TextToSpeech.SUCCESS
                        capture?.let {
                            if (it.size() + buffer.position() <= MAX_CLIP) it.write(buffer.array(),0,buffer.position())
                            else capture = null
                        }
                    }
                    count += cursor
                    if (stopped || failed) 0 else 1
                }
                if (!stopped) {
                    check(!failed && count > 0)
                    if (callback.done() == TextToSpeech.SUCCESS && !stopped && owner != null) {
                        capture?.let { cache.put(key,Clip(it.toByteArray(), SystemClock.elapsedRealtime())) }
                    }
                    Log.i("Siwis", "init=${ready-start} firstPCM=$first total=${SystemClock.elapsedRealtime()-start} samples=$count")
                }
            } catch (failure: Exception) {
                Log.w("Siwis", failure.javaClass.simpleName)
                if (!stopped) callback.error()
            } catch (_: LinkageError) {
                if (!stopped) callback.error()
            } finally {
                if (!closed && owner == null) idle = timer.schedule({
                    synchronized(lock) { if (owner == null) release() }
                }, 30, TimeUnit.SECONDS)
            }
        }
    }

    override fun onTrimMemory(level: Int) = trim(level)
    override fun onDestroy() {
        stopped = true
        closed = true
        super.onDestroy()
        timer.execute { synchronized(lock) { if (owner == null) release() } }
    }
}
