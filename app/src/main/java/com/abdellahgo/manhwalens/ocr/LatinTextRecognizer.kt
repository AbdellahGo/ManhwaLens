package com.abdellahgo.manhwalens.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LatinTextRecognizer : AutoCloseable {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private var running = false
    private var closed = false

    /** Input pixels must be upright. Cancellation waits for ML Kit to release the input. */
    suspend fun recognize(
        bitmap: Bitmap,
        sourceWidth: Int = bitmap.width,
        sourceHeight: Int = bitmap.height,
    ): OcrResult = recognitionLock.withLock {
        currentCoroutineContext().ensureActive()
        beginRecognition()
        val startedAt = SystemClock.elapsedRealtime()
        val inputWidth = maxOf(bitmap.width, MIN_INPUT_SIDE)
        val inputHeight = maxOf(bitmap.height, MIN_INPUT_SIDE)
        val offsetX = (inputWidth - bitmap.width) / 2
        val offsetY = (inputHeight - bitmap.height) / 2
        val needsPadding = inputWidth != bitmap.width || inputHeight != bitmap.height
        var padded: Bitmap? = null
        val recognized = try {
            val input = if (needsPadding) {
                Bitmap.createBitmap(inputWidth, inputHeight, Bitmap.Config.ARGB_8888).also { target ->
                    padded = target
                    // Keep the selected text at native size and avoid including pixels from nearby bubbles.
                    target.eraseColor(bitmap.getPixel(0, 0))
                    val destination = Rect(offsetX, offsetY, offsetX + bitmap.width, offsetY + bitmap.height)
                    Canvas(target).drawBitmap(bitmap, null, destination, null)
                }
            } else {
                bitmap
            }
            suspendCoroutine<Text> { continuation ->
                recognizer.process(InputImage.fromBitmap(input, 0)).addOnCompleteListener { task ->
                    when {
                        task.isSuccessful -> continuation.resume(task.result)
                        task.isCanceled -> continuation.resumeWithException(CancellationException())
                        else -> continuation.resumeWithException(
                            task.exception ?: IllegalStateException("ML Kit recognition failed")
                        )
                    }
                }
            }
        } finally {
            padded?.recycle()
            finishRecognition()
        }
        currentCoroutineContext().ensureActive()

        fun Rect.toSourceBounds(): PixelBounds? {
            if (!needsPadding) return PixelBounds(left, top, right, bottom)
            val x1 = (left - offsetX).coerceIn(0, bitmap.width)
            val y1 = (top - offsetY).coerceIn(0, bitmap.height)
            val x2 = (right - offsetX).coerceIn(0, bitmap.width)
            val y2 = (bottom - offsetY).coerceIn(0, bitmap.height)
            return if (x1 < x2 && y1 < y2) PixelBounds(x1, y1, x2, y2) else null
        }

        OcrResult(
            text = recognized.text,
            blocks = recognized.textBlocks.map { block ->
                OcrBlock(
                    text = block.text,
                    bounds = block.boundingBox?.toSourceBounds(),
                    lines = block.lines.map { line ->
                        OcrLine(
                            text = line.text,
                            bounds = line.boundingBox?.toSourceBounds(),
                            elements = line.elements.map { element ->
                                OcrElement(
                                    element.text,
                                    element.boundingBox?.toSourceBounds(),
                                    element.confidence,
                                )
                            },
                            confidence = line.confidence,
                        )
                    },
                )
            },
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            durationMillis = SystemClock.elapsedRealtime() - startedAt,
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
        )
    }

    @Synchronized
    private fun beginRecognition() {
        check(!closed) { "Recognizer is closed" }
        running = true
    }

    @Synchronized
    private fun finishRecognition() {
        running = false
        if (closed) recognizer.close()
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        if (!running) recognizer.close()
    }

    private companion object {
        const val MIN_INPUT_SIDE = 32
        val recognitionLock = Mutex()
    }
}
