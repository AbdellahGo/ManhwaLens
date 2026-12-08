package com.abdellahgo.manhwalens.ocr

import android.graphics.Bitmap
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
        val recognized = try {
            suspendCoroutine<Text> { continuation ->
                recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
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
            finishRecognition()
        }
        currentCoroutineContext().ensureActive()

        OcrResult(
            text = recognized.text,
            blocks = recognized.textBlocks.map { block ->
                OcrBlock(
                    text = block.text,
                    bounds = block.boundingBox?.toPixelBounds(),
                    lines = block.lines.map { line ->
                        OcrLine(
                            text = line.text,
                            bounds = line.boundingBox?.toPixelBounds(),
                            elements = line.elements.map { element ->
                                OcrElement(
                                    element.text,
                                    element.boundingBox?.toPixelBounds(),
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
        val recognitionLock = Mutex()
    }
}

private fun Rect.toPixelBounds() = PixelBounds(left, top, right, bottom)
