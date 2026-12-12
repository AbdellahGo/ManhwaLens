package com.abdellahgo.manhwalens.learning

import androidx.test.platform.app.InstrumentationRegistry
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import android.util.Log
import android.content.Intent
import com.abdellahgo.manhwalens.cloud.*
import com.abdellahgo.manhwalens.ocr.PageRecognizer
import com.abdellahgo.manhwalens.scanner.ScannerService
import org.json.JSONObject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.junit.Assume.assumeTrue

class ReadingSpeechTest {
    @Test fun clipIdentity() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("clips") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = FrenchSpeech(context)
        val ready = CompletableDeferred<Int>()
        val engine = withContext(Dispatchers.Main) {
            owner.prepareSession(SystemClock.elapsedRealtime())
            TextToSpeech(context,{ ready.complete(it) },FrenchSpeech.SIWIS)
        }
        try {
            check(withTimeout(15000) { ready.await() } == TextToSpeech.SUCCESS)
            check(engine.setLanguage(java.util.Locale.FRANCE) >= 0)
            check(engine.voice.name == FrenchSpeech.SIWIS_VOICE)
            suspend fun audio(text: String, rate: Float): ByteArray {
                val wav = File.createTempFile("clip",".wav",context.cacheDir)
                try {
                    val done = CompletableDeferred<Boolean>()
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String) = Unit
                        override fun onDone(id: String) { done.complete(true) }
                        @Deprecated("TTS callback")
                        override fun onError(id: String) { done.complete(false) }
                    })
                    check(engine.setSpeechRate(rate) == TextToSpeech.SUCCESS)
                    check(engine.synthesizeToFile(text,null,wav,"clip") == TextToSpeech.SUCCESS)
                    check(withTimeout(25000) { done.await() })
                    return wav.readBytes().also { check(it.size > 44) }
                } finally { wav.delete() }
            }
            val first = audio("Bonjour",0.85f)
            check(first.contentEquals(audio("Bonjour",0.85f)))
            check(!first.contentEquals(audio("Bonjour",1f)))
            check(!first.contentEquals(audio("Demain",0.85f)))
        } finally {
            engine.shutdown()
            withContext(Dispatchers.Main) { owner.close() }
        }
    }

    @Test fun session() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("readingSpeech") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val paired = args.getString("paired") == "true"
        val scanner = Intent(context,ScannerService::class.java).setAction(ScannerService.ACTION_ENABLE)
        val client = FrenchSpeech(context)
        try {
            if (paired) {
                val settings = CloudSettings(context)
                for (p in Provider.entries) Log.i("ReadingTest","$p configured="+settings.configured(p)+" mode="+settings.mode(p))
                context.startForegroundService(scanner)
                withTimeout(8000) { ScannerService.enabled.first { it } }
                withContext(Dispatchers.Main) { client.loadVoices() }
            } else withContext(Dispatchers.Main) { client.prepareSession(SystemClock.elapsedRealtime()) }
            val voice = withTimeout(12000) { client.voices.first { !it.loading } }
            check(voice.selected == FrenchSpeech.SIWIS_VOICE)
            delay(7000)
            suspend fun play(label: String, text: String) {
                Log.i("ReadingTest", label)
                withContext(Dispatchers.Main) { client.speak(text) }
                withTimeout(30000) { client.playback.first { it == FrenchSpeech.Playback.IDLE } }
                delay(300)
            }
            play("word","solide")
            play("repeat","solide")
            play("short","Il est solide.")
            play("short-repeat","Il est solide.")
            play("long","Impossible de briser ça avec une force normale.")
            withContext(Dispatchers.Main) {
                client.speak("Il faut que je sois plus fort.")
                client.speak("solide")
            }
            withTimeout(15000) { client.playback.first { it == FrenchSpeech.Playback.IDLE } }
            if (paired) {
                val cfg = CloudSettings(context,"reading-fixture")
                try {
                    cfg.store(Provider.OCR,"fixture")
                    cfg.toggle(Provider.OCR.name,true)
                    var calls = 0
                    val mock = ProviderApi(cfg) { _,_,_ ->
                        if (++calls == 4) throw httpFailure(503)
                        JSONObject("""{"OCRExitCode":1,"ParsedResults":[{"FileParseExitCode":1,
                        "ParsedText":"Bonjour","TextOverlay":{"Lines":[{"LineText":"Bonjour","Words":[
                        {"Left":20,"Top":20,"Width":200,"Height":60,"WordText":"Bonjour"}]}]}}]}""")
                    }
                    val bitmap = testBitmap()
                    repeat(3) { check(mock.scan(bitmap,null) { error("unexpected fallback") }.text == "Bonjour") }
                    play("after-mocked-scans","Bonjour")
                    PageRecognizer(context).use { local ->
                        val result = mock.scan(bitmap,null) { local.recognize(bitmap) }
                        check(result.engine.contains("fallback") && result.text.isNotBlank())
                        play("after-local",result.text)
                    }
                } finally { cfg.prefs.edit().clear().apply() }
            }
            if (args.getString("idle") == "true") {
                for ((i,seconds) in listOf(31,61,181).withIndex()) {
                    delay(seconds * 1000L)
                    play("idle-$seconds", listOf("bonjour","salut","demain")[i])
                }
            }
        } finally {
            withContext(Dispatchers.Main) { client.close() }
            if (paired) context.stopService(scanner)
        }
    }
}
