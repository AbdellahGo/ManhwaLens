package com.abdellahgo.manhwalens.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LearningReaderCharacterizationTest {
    @Test
    fun recordsFilteringGroupingAndOrderAgainstReaderLabels() = runBlocking {
        val bitmap = Bitmap.createBitmap(900, 1160, Bitmap.Config.ARGB_8888)
        ComicFixtureActivity.drawLearning(Canvas(bitmap))
        val expected = listOf(
            RectF(60f, 210f, 850f, 365f), RectF(110f, 460f, 380f, 567f),
            RectF(550f, 440f, 880f, 548f), RectF(30f, 655f, 780f, 745f),
            RectF(565f, 780f, 830f, 895f), RectF(0f, 910f, 740f, 985f),
        )
        val result = LatinTextRecognizer().use { it.recognize(bitmap) }
        val groups = groupDialogues(result)
        val cards = classifyDialogues(groups, bitmap.width, bitmap.height, pixel = bitmap::getPixel)
        assertEquals(groups, cards.map { it.dialogue })
        fun ids(group: Dialogue) = group.lines.mapNotNull { it.bounds }.map { box ->
            expected.indexOfFirst { it.contains(box.centerX, (box.top + box.bottom) / 2f) }
        }.distinct()
        val raw = groups.map(::ids)
        val visible = cards.filter { it.kind == TextKind.DIALOGUE }.map { ids(it.dialogue) }
        val sorted = visible.flatten().filter { it >= 0 }.distinct()
        val merges = raw.count { it.size > 1 }
        val splits = raw.flatten().filter { it >= 0 }.groupingBy { it }.eachCount().values.sumOf { it - 1 }
        val order = sorted.withIndex().sumOf { (index, item) -> sorted.drop(index + 1).count { it < item } }
        val falsePositives = visible.count { it.none { label -> label >= 0 } }
        Log.i("ManhwaM2Fixture",
            "labels=${expected.size} raw=${raw.size} visible=${visible.size} tp=${sorted.size} fp=$falsePositives " +
                "fn=${expected.size - sorted.size} merges=$merges splits=$splits order=$order ocrMs=${result.durationMillis}")
        cards.forEach { Log.i("ManhwaM2Fixture", "${it.kind} ${ids(it.dialogue)} ${it.dialogue.text.replace('\n', '|')}") }
    }
}
