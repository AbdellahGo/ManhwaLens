package com.abdellahgo.manhwalens.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.Log
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmartDetectionCharacterizationTest {
    @Test
    fun recordsDetectionOnOriginalMixedBrowserFixture() = runBlocking {
        val bitmap = Bitmap.createBitmap(900, 990, Bitmap.Config.ARGB_8888)
        ComicFixtureActivity.drawSmart(Canvas(bitmap))
        val regions = listOf(
            RectF(0f, 130f, 420f, 286f), RectF(425f, 130f, 900f, 303f),
            RectF(200f, 315f, 435f, 402f), RectF(555f, 665f, 780f, 747f),
            RectF(55f, 620f, 289f, 708f), RectF(0f, 762f, 375f, 857f),
        )
        val results = LatinTextRecognizer().use { it.recognize(bitmap) }
        val groups = groupDialogues(results)
        val timingStart = SystemClock.elapsedRealtimeNanos()
        val cards = classifyDialogues(groups, bitmap.width, bitmap.height, pixel = bitmap::getPixel)
        val filterMillis = (SystemClock.elapsedRealtimeNanos() - timingStart) / 1_000_000.0
        assertEquals(groups, cards.map { it.dialogue })
        fun assignments(group: Dialogue) = group.lines.mapNotNull { it.bounds }.map { box ->
            regions.indexOfFirst { it.contains(box.centerX, (box.top + box.bottom) / 2f) }
        }.distinct()
        val ids = groups.map(::assignments)
        val merges = ids.count { assignment -> assignment.count { it >= 0 } > 1 ||
            (assignment.any { it >= 0 } && -1 in assignment) }
        val splits = ids.flatten().filter { it >= 0 }.groupingBy { it }.eachCount().values.sumOf { it - 1 }
        for ((mode, shown) in listOf("M1" to groups, "M1.1" to cards.filter { it.kind == TextKind.DIALOGUE }.map { it.dialogue })) {
            val matched = shown.flatMap(::assignments).filter { it >= 0 }.toSet()
            val falsePositives = shown.count { assignments(it).all { id -> id < 0 } }
            val trueCards = shown.size - falsePositives
            Log.i(TAG, "$mode labels=${regions.size} shown=${shown.size} trueCards=$trueCards TP=${matched.size} " +
                "FP=$falsePositives FN=${regions.size - matched.size} merges=$merges splits=$splits " +
                "ocrMs=${results.durationMillis} filterMs=$filterMillis")
        }
        cards.forEach { Log.i(TAG, "synthetic ${it.kind}: ${it.dialogue.text.replace('\n', '|')}") }
    }

    @Test
    fun benchmarksCropVariantsWithoutCorrectingTheOcrText() = runBlocking {
        val supplied = InstrumentationRegistry.getArguments().getString("quoteBase64")
        val expected = supplied?.let { Base64.decode(it, Base64.DEFAULT).toString(Charsets.UTF_8) }
            ?: "HÉ, JE T'AIME, MILO !\nT'ES PRÊT POUR L'ÎLE ?"
        val lines = expected.lines()
        val sizes = listOf(14f, 17f, 19f, 21f, 24f, 28f)
        val fonts = listOf("serif", "sans-serif-condensed", "cursive", "serif", "sans-serif", "serif")
        val totals = linkedMapOf<String, IntArray>()
        LatinTextRecognizer().use { recognizer ->
            for ((index, size) in sizes.withIndex()) {
                val bitmap = Bitmap.createBitmap(405, 102, Bitmap.Config.ARGB_8888)
                val background = listOf(Color.WHITE, 0xFFEACD9D.toInt(), 0xFF654464.toInt())[index % 3]
                bitmap.eraseColor(background)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (index % 3 == 2) 0xFFD8B8DD.toInt() else 0xFF605455.toInt()
                    textSize = size
                    typeface = Typeface.create(fonts[index], Typeface.BOLD_ITALIC)
                    textScaleX = if (index % 2 == 0) 0.81f else 0.94f
                }
                val canvas = Canvas(bitmap)
                lines.forEachIndexed { row, line -> canvas.drawText(line, 12f, 34f + row * 37f, paint) }
                val gray = contrast(bitmap, adaptive = false)
                val variants = listOf(
                    "native" to bitmap, "upscale2x" to upscale(bitmap), "contrast" to gray,
                    "contrast2x" to enhanceOcrCrop(bitmap), "adaptive" to contrast(bitmap, adaptive = true),
                )
                for ((name, image) in variants) {
                    val ocr = recognizer.recognize(image)
                    val charEdits = distance(expected.toList(), ocr.text.toList())
                    val wordEdits = distance(words(expected), words(ocr.text))
                    val sum = totals.getOrPut(name) { IntArray(3) }
                    sum[0] += charEdits
                    sum[1] += wordEdits
                    sum[2] += ocr.durationMillis.toInt()
                    Log.i(TAG, "quote#$index $name chars=$charEdits words=$wordEdits ocrMs=${ocr.durationMillis}")
                }
            }
        }
        for ((name, results) in totals) {
            Log.i(TAG, "quote total $name edits=${results[0]}/${expected.length * sizes.size} " +
                "wordEdits=${results[1]}/${words(expected).size * sizes.size} OCRtotalMs=${results[2]}")
        }
    }

    private fun upscale(bitmap: Bitmap) =
        Bitmap.createScaledBitmap(bitmap, bitmap.width * 2, bitmap.height * 2, true)

    private fun contrast(bitmap: Bitmap, adaptive: Boolean): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val data = IntArray(w * h)
        bitmap.getPixels(data, 0, w, 0, 0, w, h)
        val gray = data.map { (Color.red(it) * 3 + Color.green(it) * 6 + Color.blue(it)) / 10 }
        val low = gray.min()
        val span = (gray.max() - low).coerceAtLeast(1)
        for (i in data.indices) {
            val level = if (adaptive) {
                val x = i % w
                val y = i / w
                var sum = 0
                var count = 0
                for (row in maxOf(0, y - 5)..minOf(h - 1, y + 5)) {
                    for (col in maxOf(0, x - 5)..minOf(w - 1, x + 5)) {
                        sum += gray[row * w + col]
                        count++
                    }
                }
                if (gray[i] < sum / count - 8) 0 else 255
            } else {
                (gray[i] - low) * 255 / span
            }
            data[i] = Color.rgb(level, level, level)
        }
        return Bitmap.createBitmap(data, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun words(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun <T> distance(expected: List<T>, actual: List<T>): Int {
        var costs = IntArray(actual.size + 1) { it }
        expected.forEachIndexed { row, token ->
            val next = IntArray(actual.size + 1).apply { this[0] = row + 1 }
            actual.forEachIndexed { col, other ->
                next[col + 1] = minOf(costs[col + 1] + 1, next[col] + 1, costs[col] + if (token == other) 0 else 1)
            }
            costs = next
        }
        return costs.last()
    }

    companion object {
        private const val TAG = "ManhwaM11"
    }
}
