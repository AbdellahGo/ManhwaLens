package com.abdellahgo.manhwalens.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OcrCharacterizationTest {
    @Test
    fun recordsFrenchRecognitionAndGroupingMeasurements() = runBlocking {
        LatinTextRecognizer().use { recognizer ->
            val fixtures = listOf(
                ComicFixture("single", listOf(Bubble(RectF(80f, 65f, 720f, 195f), listOf("Ça va, aujourd’hui ?"), 52f))),
                liveFixture,
                ComicFixture(
                    "adjacent",
                    listOf(
                        Bubble(RectF(20f, 105f, 443f, 232f), listOf("J'arrive !"), 46f),
                        Bubble(RectF(453f, 114f, 876f, 240f), listOf("D'accord."), 46f, 0xFFE9D8F7.toInt()),
                    )
                ),
                ComicFixture(
                    "small_styled_clipped",
                    listOf(
                        Bubble(RectF(23f, 50f, 878f, 200f), listOf("Extraordinairement utile."), 45f,
                            font = Typeface.create("serif", Typeface.BOLD_ITALIC)),
                        Bubble(RectF(325f, 255f, 830f, 390f), listOf("Aperçu minuscule."), 14f),
                        Bubble(RectF(-158f, 490f, 343f, 617f), listOf("Ne pars pas !"), 63f),
                    )
                ),
            )
            for (fixture in fixtures) {
                val bitmap = fixture.bitmap()
                measure(fixture, recognizer.recognize(bitmap))
            }

            val legacy = Bitmap.createBitmap(900, 320, Bitmap.Config.ARGB_8888)
            legacy.eraseColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 64f
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            }
            val legacyCanvas = Canvas(legacy)
            legacyCanvas.drawText("Bonjour à tous !", 60f, 130f, paint)
            legacyCanvas.drawText("C'est déjà l'été.", 60f, 225f, paint)
            val apostrophes = ComicFixture("apostrophe_heavy", listOf(
                Bubble(RectF(0f, 60f, 900f, 151f), listOf("Bonjour à tous !"), 64f),
                Bubble(RectF(0f, 151f, 900f, 270f), listOf("C'est déjà l'été."), 64f),
            ), height = 320)
            measure(apostrophes, recognizer.recognize(legacy))

            val long = ComicFixture(
                "long_adaptive",
                List(8) { index ->
                    val top = index * 780f + 50
                    Bubble(RectF(75f, top, 560f, top + 110f), listOf("Déjà l'été, épisode ${index + 1}."), 22f)
                },
                width = 640, height = 6400,
            )
            val original = long.bitmap()
            val (width, height) = importSize(original.width, original.height)
            val adaptive = Bitmap.createScaledBitmap(original, width, height, true)
            measure(long, recognizer.recognize(adaptive, original.width, original.height))
            val scaled = Bitmap.createScaledBitmap(original, 320, 3200, true)
            val scaledResult = recognizer.recognize(scaled, original.width, original.height)
            assertEquals(6400, scaledResult.sourceHeight)
            measure(long.copy(name = "long_3200"), scaledResult)
        }
    }

    private fun measure(fixture: ComicFixture, result: OcrResult) {
        val groups = groupDialogues(result)
        val assignments = groups.map { group ->
            group.lines.mapNotNull { it.bounds }.map { bounds ->
                val x = bounds.centerX * fixture.width / result.imageWidth
                val y = (bounds.top + bounds.bottom) * fixture.height / (2f * result.imageHeight)
                fixture.bubbles.indexOfFirst { it.area.contains(x, y) }
            }.filter { it >= 0 }.distinct()
        }
        val merges = assignments.count { it.size > 1 }
        val counts = assignments.flatten().groupingBy { it }.eachCount()
        val splits = counts.values.sumOf { (it - 1).coerceAtLeast(0) }
        val order = assignments.flatten().distinct()
        val inversions = order.indices.sumOf { i -> order.drop(i + 1).count { it < order[i] } }
        val missed = fixture.bubbles.size - order.size
        val expected = fixture.bubbles.flatMap { it.lines }.joinToString("\n")
        val actual = groups.joinToString("\n") { it.text }
        val charEdits = editDistance(expected.toList(), actual.toList())
        val expectedWords = words(expected)
        val wordEdits = editDistance(expectedWords, words(actual))
        Log.i(
            "ManhwaM1",
            "${fixture.name} size=${result.imageWidth}x${result.imageHeight} " +
                "bubbles=${fixture.bubbles.size} cards=${groups.size} missed=$missed " +
                "merges=$merges splits=$splits order=$inversions " +
                "charEdits=$charEdits/${expected.length} wordEdits=$wordEdits/${expectedWords.size} " +
                "ocrMs=${result.durationMillis}",
        )
        if (fixture.name == "apostrophe_heavy") {
            Log.i("ManhwaM1", "apostrophe_heavy raw=${result.text.replace("\n", " | ")}")
        }
    }

    private fun words(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun <T> editDistance(expected: List<T>, actual: List<T>): Int {
        var costs = IntArray(actual.size + 1) { it }
        expected.forEachIndexed { index, token ->
            val next = IntArray(actual.size + 1)
            next[0] = index + 1
            actual.forEachIndexed { otherIndex, other ->
                next[otherIndex + 1] = minOf(
                    costs[otherIndex + 1] + 1,
                    next[otherIndex] + 1,
                    costs[otherIndex] + if (token == other) 0 else 1,
                )
            }
            costs = next
        }
        return costs.last()
    }
}
