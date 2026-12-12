package com.abdellahgo.manhwalens.learning

import android.graphics.BitmapFactory
import android.os.Debug
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.test.platform.app.InstrumentationRegistry
import com.abdellahgo.manhwalens.ocr.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Only run explicitly with the matching locally built TTS service and a private page set. */
class CorePipelineTest {
    @Test fun offlineChain() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("core") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.filesDir, "core-results").apply { mkdirs() }
        val clean = linkedMapOf(
            "solid" to "Il est solide.", "upper" to "IL EST SOLIDE.",
            "stronger" to "Il faut que je sois plus fort.", "question" to "Qu'est-ce que tu fais ?",
            "impossible" to "C'est impossible.", "men" to "Les hommes arrivent.",
            "force" to "Impossible de briser ça avec une force normale.", "word" to "solide",
        )
        val input = File(context.filesDir, "ocr-lab/input/full/e06p01.png")
        val report = JSONObject()
        val bitmap = requireNotNull(BitmapFactory.decodeFile(input.path))
        PageRecognizer(context, fixedTiny = false).use { ocr ->
            try {
                val result = ocr.recognize(bitmap)
                assertEquals(PageRecognizer.PRIMARY, result.engine)
                val cards = classifyDialogues(groupDialogues(result), bitmap.width, bitmap.height,
                    pixel = bitmap::getPixel).filter { it.kind == TextKind.DIALOGUE }
                val first = StudyCard(cards.first().dialogue.rawText)
                assertTrue(first.original.contains('\n'))
                assertFalse(first.text.contains('\n'))
                first.speak { clean["real"] = it }
                assertEquals(first.forTranslation { it }, clean["real"])
                report.put("raw", first.original).put("ocrMs", result.durationMillis)
            } finally { bitmap.recycle() }

            TranslationModels.refresh()
            val ready = TranslationModels.state.value == ModelState.READY
            report.put("translationInstalled", ready)
            if (ready) ArabicTranslation(context).use { translator ->
                for ((id, text) in clean) {
                    val start = SystemClock.elapsedRealtime()
                    val translated = requireNotNull(translator.translate(text) {})
                    report.put(id, JSONObject().put("fr", text).put("ar", translated)
                        .put("ms", SystemClock.elapsedRealtime() - start))
                    if (id == "force") {
                        assertFalse("Unexpected California", translated.contains("كاليفورنيا"))
                        assertTrue(translated.contains("كسر") || translated.contains("تحطيم"))
                    }
                }
            }
            withContext(Dispatchers.Main) {
                FrenchSpeech(context).use { speech ->
                    speech.loadVoices()
                    val state = withTimeout(15_000) { speech.voices.first { !it.loading } }
                    assertEquals(FrenchSpeech.SIWIS_VOICE, state.selected)
                }
            }
            val initialized = CompletableDeferred<Int>()
            val engine = withContext(Dispatchers.Main) {
                TextToSpeech(context, { initialized.complete(it) }, FrenchSpeech.SIWIS)
            }
            try {
                assertEquals(TextToSpeech.SUCCESS, withTimeout(15_000) { initialized.await() })
                assertTrue(engine.setLanguage(java.util.Locale.FRANCE) >= 0)
                assertEquals(FrenchSpeech.SIWIS_VOICE, engine.voice.name)
                assertFalse(engine.voice.isNetworkConnectionRequired)
                for ((id, text) in clean) {
                    val done = CompletableDeferred<Boolean>()
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String) = Unit
                        override fun onDone(id: String) { done.complete(true) }
                        @Deprecated("TTS callback")
                        override fun onError(id: String) { done.complete(false) }
                    })
                    val wav = File(directory, "$id.wav")
                    val rate = when (id) { "word" -> 0.70f; "men" -> 1f; else -> 0.85f }
                    assertEquals(TextToSpeech.SUCCESS, engine.setSpeechRate(rate))
                    assertEquals(TextToSpeech.SUCCESS, engine.synthesizeToFile(text, null, wav, id))
                    assertTrue(withTimeout(30_000) { done.await() })
                    assertTrue(wav.length() > 44)
                }
                report.put("appPssAfterKB", Debug.getPss())
                File(directory, "chain.json").writeText(report.toString(2))
            } finally { engine.shutdown() }
        }
    }
}
