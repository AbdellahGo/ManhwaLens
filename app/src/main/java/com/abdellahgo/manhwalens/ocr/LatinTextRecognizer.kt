package com.abdellahgo.manhwalens.ocr

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** Coordinates use the upright input bitmap's pixel space, with an origin at its top left. */
data class PixelBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

data class OcrLine(val text: String, val bounds: PixelBounds?)

data class OcrBlock(val text: String, val bounds: PixelBounds?, val lines: List<OcrLine>)

data class OcrResult(
    val text: String,
    val blocks: List<OcrBlock>,
    val imageWidth: Int,
    val imageHeight: Int,
    val durationMillis: Long,
)

class LatinTextRecognizer : AutoCloseable {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /** Keep the bitmap valid until processing completes. Input pixels must already be upright. */
    suspend fun recognize(bitmap: Bitmap): OcrResult {
        val input = InputImage.fromBitmap(bitmap, 0)
        val startedAt = SystemClock.elapsedRealtime()
        val recognized = suspendCancellableCoroutine { continuation ->
            recognizer.process(input).addOnCompleteListener { task ->
                when {
                    task.isSuccessful -> continuation.resume(task.result)
                    task.isCanceled -> continuation.cancel()
                    else -> continuation.resumeWithException(
                        task.exception ?: IllegalStateException("ML Kit recognition failed")
                    )
                }
            }
        }
        val duration = SystemClock.elapsedRealtime() - startedAt

        return OcrResult(
            text = recognized.text,
            blocks = recognized.textBlocks.map { block ->
                OcrBlock(
                    text = block.text,
                    bounds = block.boundingBox?.toPixelBounds(),
                    lines = block.lines.map { line ->
                        OcrLine(line.text, line.boundingBox?.toPixelBounds())
                    },
                )
            },
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            durationMillis = duration,
        )
    }

    override fun close() = recognizer.close()
}

private fun Rect.toPixelBounds() = PixelBounds(left, top, right, bottom)
