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

class SiwisService : TextToSpeechService() {
    private val lock = Any()
    private val timer = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
    private var idle: ScheduledFuture<*>? = null
    private var synth: OfflineTts? = null
    @Volatile private var stopped = false
    private var closed = false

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

    private fun load(): OfflineTts {
        piperPhonemizeInitialize(applicationContext)
        val vits = OfflineTtsVitsModelConfig(model = "fr_FR-siwis-medium.onnx", tokens = "tokens.txt")
        val model = OfflineTtsModelConfig(vits = vits, numThreads = 2)
        return OfflineTts(assets, OfflineTtsConfig(model = model))
    }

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
                val result = checkNotNull(piperPhonemizeText(request.charSequenceText.toString(), "fr"))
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
                    }
                    count += cursor
                    if (stopped || failed) 0 else 1
                }
                if (!stopped) {
                    check(!failed && count > 0)
                    callback.done()
                    Log.i("Siwis", "init=${ready-start} firstPCM=$first total=${SystemClock.elapsedRealtime()-start} samples=$count")
                }
            } catch (failure: Exception) {
                Log.w("Siwis", failure.javaClass.simpleName)
                if (!stopped) callback.error()
            } catch (_: LinkageError) {
                if (!stopped) callback.error()
            } finally {
                if (!closed) idle = timer.schedule({ synchronized(lock) { release() } }, 30, TimeUnit.SECONDS)
            }
        }
    }

    private fun release() {
        synth?.release()
        synth = null
    }

    override fun onDestroy() {
        stopped = true
        super.onDestroy()
        timer.execute {
            synchronized(lock) {
                closed = true
                idle?.cancel(false)
                release()
            }
        }
        timer.shutdown()
    }
}
