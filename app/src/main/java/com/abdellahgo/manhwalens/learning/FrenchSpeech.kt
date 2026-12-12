package com.abdellahgo.manhwalens.learning

import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import android.widget.Toast
import com.abdellahgo.manhwalens.R
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class FrenchVoice(val id: String, val locale: String)

internal data class SpeechVoices(
    val loading: Boolean = false,
    val engine: String? = null,
    val options: List<FrenchVoice> = emptyList(),
    val selected: String? = null,
    val error: Int? = null,
)

internal class FrenchSpeech(private val context: Context) : AutoCloseable {
    private val settings = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private var engine: TextToSpeech? = null
    private var voice: Voice? = null
    private var engineId: String? = null
    private var requested: String? = null
    private var failedCompanion = false
    private var connection = 0

    // Only opt into our own signed build, never a package using the same display name.
    private fun companionAvailable() = !failedCompanion &&
        context.packageManager.checkSignatures(context.packageName, SIWIS) ==
            android.content.pm.PackageManager.SIGNATURE_MATCH
    private var eligible: List<Voice> = emptyList()
    private var pending: String? = null
    private var utterance: String? = null
    private var sequence = 0L
    private var closed = false
    private val voiceState = MutableStateFlow(SpeechVoices())
    val voices = voiceState.asStateFlow()

    var rate: SpeechRate = SpeechRate.stored(settings.getString("rate", null))
        private set

    enum class Playback { IDLE, PREPARING, PLAYING }
    val playback = MutableStateFlow(Playback.IDLE)
    private var tapped = 0L
    private var bound = false
    private val session = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit
        override fun onServiceDisconnected(name: ComponentName) = Unit
    }

    fun prepareSession(activated: Long) {
        if (closed) return
        if (!bound && companionAvailable()) {
            val intent = Intent().setClassName(SIWIS, "$SIWIS.ReadingService").putExtra("activated",activated)
            bound = runCatching { context.bindService(intent,session,Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        }
        loadVoices()
    }

    fun cycleRate() {
        rate = rate.next()
        settings.edit().putString("rate", rate.name).apply()
        trace("speech rate ${rate.value}")
    }

    fun speak(text: String) {
        if (closed || text.isBlank()) return
        if (text.length > TextToSpeech.getMaxSpeechInputLength()) {
            show(R.string.speech_too_long)
            return
        }
        tapped = SystemClock.elapsedRealtime()
        refreshEngine()
        playback.value = Playback.PREPARING
        if (voice != null) {
            play(text)
            return
        }
        pending = text
        if (engine == null) show(R.string.speech_preparing)
        loadVoices()
    }

    fun loadVoices() {
        if (closed) return
        refreshEngine()
        if (engine != null) return
        voiceState.value = SpeechVoices(loading = true)
        requested = SIWIS.takeIf { companionAvailable() }
        val ticket = ++connection
        engine = TextToSpeech(context.applicationContext, { status ->
            handler.post { if (ticket == connection) initialized(status) }
        }, requested)
    }

    fun selectVoice(id: String) {
        val client = engine ?: return
        val choice = eligible.firstOrNull { it.name == id } ?: return
        if (!applyVoice(client, choice)) {
            show(R.string.speech_error)
            return
        }
        stop()
        engineId?.let { settings.edit().putString("voice:$it", id).apply() }
        voiceState.value = voiceState.value.copy(selected = id)
    }

    private fun refreshEngine() {
        val client = engine ?: return
        if (engineId != null && (requested ?: client.defaultEngine) != engineId) {
            stop()
            client.shutdown()
            engine = null
            engineId = null
            voice = null
            eligible = emptyList()
        }
    }

    private fun initialized(status: Int) {
        if (closed) return
        val client = engine ?: return
        if (status != TextToSpeech.SUCCESS) {
            unavailable(R.string.speech_no_engine)
            return
        }
        val france = client.setLanguage(Locale.FRANCE)
        if (france < TextToSpeech.LANG_AVAILABLE) {
            val french = client.setLanguage(Locale.FRENCH)
            trace("speech language status fr-FR=$france fr=$french")
        }
        // Some offline engines only resolve French by voice ID. Playback still requires the
        // explicitly selected French voice to be reported back by the engine.
        if (requested == SIWIS && client.voices.orEmpty().none { it.name == SIWIS_VOICE }) {
            unavailable(R.string.speech_no_french_voice)
            return
        }
        engineId = requested ?: client.defaultEngine
        eligible = client.voices.orEmpty()
            .filter { (requested != SIWIS || it.name == SIWIS_VOICE) &&
                it.locale.language == Locale.FRENCH.language && !it.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            .sortedWith(compareByDescending<Voice> { it.locale.country == Locale.FRANCE.country }
                .thenByDescending { it.quality }.thenBy { it.latency })
        val preferred = savedVoice()
        val selected = (listOfNotNull(preferred) + eligible.filterNot { it == preferred })
            .firstOrNull { applyVoice(client, it) }
        if (selected == null) {
            unavailable(R.string.speech_no_french_voice)
            return
        }
        val label = client.engines.firstOrNull { it.name == engineId }?.label ?: engineId
        voiceState.value = SpeechVoices(engine = label, selected = selected.name,
            options = eligible.map { FrenchVoice(it.name, it.locale.toLanguageTag()) })
        trace("speech ready engine=$engineId voice=${selected.name} locale=${selected.locale.toLanguageTag()} " +
            "quality=${selected.quality} offline=true")
        client.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {
                val now = SystemClock.elapsedRealtime()
                handler.post {
                    if (utterance == id) {
                        playback.value = Playback.PLAYING
                        trace("playbackCallbackMs="+(now-tapped))
                    }
                }
            }
            override fun onDone(id: String) { handler.post { if (utterance == id) { utterance = null; playback.value = Playback.IDLE } }; trace("speech done") }
            @Deprecated("Required by Android's listener")
            override fun onError(id: String) { handler.post { playbackFailed(id) } }
            override fun onError(id: String, code: Int) { handler.post { playbackFailed(id) } }
        })
        val text = pending
        pending = null
        if (text != null) play(text)
    }

    private fun play(text: String) {
        val client = engine ?: return
        savedVoice()?.takeIf { it != voice }?.let {
            if (!applyVoice(client, it)) {
                playback.value = Playback.IDLE
                show(R.string.speech_error)
                return
            }
        }
        val current = client.voice
        if (current?.locale?.language != Locale.FRENCH.language || current.isNetworkConnectionRequired) {
            playback.value = Playback.IDLE
            show(R.string.speech_no_french_voice)
            return
        }
        val id = "lens-${++sequence}"
        utterance = id
        if (client.setSpeechRate(rate.value) != TextToSpeech.SUCCESS ||
            client.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS
        ) {
            playbackFailed(id)
        } else {
            trace("speech accepted rate=${rate.value}")
        }
    }

    private fun savedVoice(): Voice? {
        val saved = engineId?.let { settings.getString("voice:$it", null) }
        return eligible.firstOrNull { it.name == saved }
    }

    private fun applyVoice(client: TextToSpeech, selected: Voice): Boolean {
        if (client.setVoice(selected) != TextToSpeech.SUCCESS || client.voice?.name != selected.name) return false
        voice = selected
        return true
    }

    private fun playbackFailed(id: String) {
        if (closed || utterance != id) return
        utterance = null
        playback.value = Playback.IDLE
        trace("speech playback error")
        show(R.string.speech_error)
    }

    fun stop() {
        pending = null
        utterance = null
        playback.value = Playback.IDLE
        engine?.stop()
        trace("speech stopped")
    }

    private fun unavailable(message: Int) {
        if (requested == SIWIS) {
            failedCompanion = true
            requested = null
            engine?.shutdown()
            engine = null
            voice = null
            engineId = null
            trace("SIWIS unavailable, retrying Android French voice")
            loadVoices()
            return
        }
        playback.value = Playback.IDLE
        pending = null
        engine?.shutdown()
        engine = null
        engineId = null
        voice = null
        eligible = emptyList()
        voiceState.value = SpeechVoices(error = message)
        trace("speech unavailable")
        show(message)
    }

    private fun show(message: Int) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    private fun trace(event: String) {
        if (debug) Log.i("ManhwaStudy", event)
    }

    companion object {
        const val SIWIS = "org.siwis.local"
        const val SIWIS_VOICE = "fr-FR-siwis-medium"
    }

    override fun close() {
        closed = true
        stop()
        if (bound) { context.unbindService(session); bound = false }
        engine?.shutdown()
        engine = null
        voice = null
    }
}
