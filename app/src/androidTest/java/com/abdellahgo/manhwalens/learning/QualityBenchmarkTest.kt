package com.abdellahgo.manhwalens.learning

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.abdellahgo.manhwalens.ocr.LatinTextRecognizer
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QualityBenchmarkTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun translateSyntheticCorpus() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("qualityBenchmark") == "true")
        val directory = File(context.filesDir, "m21-quality").apply { mkdirs() }
        val rows = corpus()
        assertTrue(rows.size >= 40)
        withContext(Dispatchers.Main) {
            ArabicTranslation(context).use { translator ->
                val json = JSONObject()
                for ((id, french, _) in rows) {
                    val start = SystemClock.elapsedRealtime()
                    val phases = mutableListOf<String>()
                    val card = StudyCard("OCR test").apply { save(french) }
                    val translated = translator.translate(card.text) { phases.add(it.name) }
                    assertNotNull("$id $phases", translated)
                    json.put(id, JSONObject().put("text", translated)
                        .put("ms", SystemClock.elapsedRealtime() - start).put("phases", phases.joinToString(",")))
                }
                File(directory, "mlkit.json").writeText(json.toString(2))
            }
            val diagnostic = JSONObject()
            LatinTextRecognizer().use { ocr ->
                translator(TranslateLanguage.FRENCH, TranslateLanguage.ENGLISH).use { frenchToEnglish ->
                    translator(TranslateLanguage.ENGLISH, TranslateLanguage.ARABIC).use { englishToArabic ->
                        for ((id, french) in rows.filter { it[0].startsWith("break") || it[0].startsWith("solid") }) {
                            val image = Bitmap.createBitmap(1770, 130, Bitmap.Config.ARGB_8888)
                            val canvas = Canvas(image).apply { drawColor(Color.WHITE) }
                            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 42f; color = Color.BLACK }
                            canvas.drawText(french, 20f, 80f, paint)
                            val raw = try { ocr.recognize(image).text } finally { image.recycle() }
                            val pivot = frenchToEnglish.translate(french).awaitResult()
                            diagnostic.put(id, JSONObject().put("ocr", raw).put("pivot", pivot)
                                .put("pivot_ar", englishToArabic.translate(pivot).awaitResult()))
                        }
                    }
                }
            }
            File(directory, "diagnostic.json").writeText(diagnostic.toString(2))
        }
    }

    @Test
    fun synthesizeSyntheticCorpus() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("qualityBenchmark") == "true")
        val directory = File(context.filesDir, "m21-quality").apply { mkdirs() }
        val initialized = CompletableDeferred<Int>()
        val requestedEngine = InstrumentationRegistry.getArguments().getString("ttsEngine")
        val engine = withContext(Dispatchers.Main) {
            if (requestedEngine == null) TextToSpeech(context) { initialized.complete(it) }
            else TextToSpeech(context, { initialized.complete(it) }, requestedEngine)
        }
        try {
            assertEquals(TextToSpeech.SUCCESS, withTimeout(20_000) { initialized.await() })
            val voices = engine.voices.orEmpty()
                .filter { it.locale.language == "fr" && !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                .sortedWith(compareByDescending<android.speech.tts.Voice> { it.locale.country == "FR" }
                    .thenByDescending { it.quality }.thenBy { it.latency })
            assertTrue("No installed French offline voice", voices.isNotEmpty())
            if (requestedEngine == "dev.ahmedmohamed.hayaitts") {
                assertTrue("Hayai Siwis voice was not selected", voices.first().name.contains("siwis", ignoreCase = true))
            }
            val prefix = if (requestedEngine == null) "" else "external_"
            val metadata = mutableListOf("defaultEngine=${engine.defaultEngine} requestedEngine=$requestedEngine")
            val rows = corpus().filter { it[0] in speechIds }
            for ((variant, voice) in listOf("baseline" to voices.first(), "explicit_fr" to voices.first()).plus(
                voices.drop(1).take(1).map { "alternate_fr" to it },
            )) {
                if (variant != "baseline") {
                    val code = engine.setLanguage(Locale.FRANCE)
                    metadata.add("$variant setLanguage=$code")
                    if (code < TextToSpeech.LANG_AVAILABLE) {
                        metadata.add("$variant setLanguage(fr)=${engine.setLanguage(Locale.FRENCH)}")
                    }
                }
                assertEquals(TextToSpeech.SUCCESS, engine.setVoice(voice))
                assertEquals(voice.name, engine.voice.name)
                assertEquals("fr", engine.voice.locale.language)
                assertEquals(TextToSpeech.SUCCESS, engine.setSpeechRate(0.85f))
                metadata.add("$variant voice=${voice.name} locale=${voice.locale.toLanguageTag()} " +
                    "quality=${voice.quality} latency=${voice.latency} offline=${!voice.isNetworkConnectionRequired}")
                for ((id, text) in rows) {
                    val file = File(directory, "$prefix${variant}_$id.wav")
                    val finished = CompletableDeferred<Boolean>()
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String) = Unit
                        override fun onDone(utteranceId: String) { finished.complete(true) }
                        @Deprecated("Required by Android's listener")
                        override fun onError(utteranceId: String) { finished.complete(false) }
                        override fun onError(utteranceId: String, errorCode: Int) { finished.complete(false) }
                    })
                    assertEquals(TextToSpeech.SUCCESS, engine.synthesizeToFile(text, null, file, id))
                    assertTrue("$variant $id", withTimeout(20_000) { finished.await() })
                    assertTrue("$variant $id produced no PCM", file.length() > 44)
                }
            }
            File(directory, "${prefix}voices.txt").writeText(metadata.joinToString("\n") + "\n")
        } finally {
            engine.shutdown()
        }
    }

    private fun corpus() = instrumentation.context.assets.open("m21-corpus.tsv").bufferedReader().useLines {
        it.filter(String::isNotBlank).map { row -> row.split('\t', limit = 3) }.toList()
    }

    private fun translator(source: String, target: String) = Translation.getClient(
        TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build(),
    )

    private companion object {
        val speechIds = setOf("solid", "solid_upper", "stronger", "arrived", "men_here", "abandon",
            "what", "impossible", "underestimate", "numbers", "acro")
    }
}
