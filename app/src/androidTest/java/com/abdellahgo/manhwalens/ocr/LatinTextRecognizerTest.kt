package com.abdellahgo.manhwalens.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LatinTextRecognizerTest {
    @Test
    fun recognizesFrenchLinesAndReturnsPixelBounds() {
        val image = whiteBitmap()
        val canvas = Canvas(image)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 64f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        canvas.drawText("Bonjour à tous !", 60f, 130f, paint)
        canvas.drawText("Je lis une histoire.", 60f, 225f, paint)

        val result = recognize(image)
        val lines = result.blocks.flatMap { it.lines }
        assertTrue(result.text, result.text.contains("Bonjour à tous"))
        assertTrue(result.text, result.text.contains("Je lis une histoire"))
        assertTrue(lines.any { it.text.contains("Bonjour à tous") })
        assertTrue(lines.any { it.text.contains("Je lis une histoire") })
        assertTrue(lines.flatMap { it.elements }.any { it.text == "Bonjour" && it.bounds != null })
        assertEquals(image.width, result.imageWidth)
        assertEquals(image.height, result.imageHeight)
        assertTrue(result.durationMillis >= 0)
        for (bounds in lines.map { checkNotNull(it.bounds) }) {
            assertTrue(bounds.left in 0 until bounds.right && bounds.right <= image.width)
            assertTrue(bounds.top in 0 until bounds.bottom && bounds.bottom <= image.height)
        }
    }

    @Test
    fun returnsEmptyResultForBlankImage() {
        val result = recognize(whiteBitmap())
        assertEquals("", result.text)
        assertTrue(result.blocks.isEmpty())
    }

    private fun recognize(bitmap: Bitmap): OcrResult = runBlocking {
        LatinTextRecognizer().use { recognizer ->
            withTimeout(30_000) { recognizer.recognize(bitmap) }
        }
    }

    private fun whiteBitmap(): Bitmap =
        Bitmap.createBitmap(900, 320, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
}
