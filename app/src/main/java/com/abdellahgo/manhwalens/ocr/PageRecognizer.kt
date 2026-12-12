package com.abdellahgo.manhwalens.ocr

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.util.OpenCVUtils
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.ceil
import kotlin.math.floor

internal val inferenceGate = Mutex()

/** Serialize imports and projection. Never free native sessions while a blocking run owns them. */
internal class PageRecognizer(
    context: Context,
    private val detectorLimit: Int? = null,
    private val fixedTiny: Boolean? = null,
) : AutoCloseable {
    private val app = context.applicationContext
    private var tiny = fixedTiny ?: fastMode(app)
    val modelName get() = if (tiny) FAST else PRIMARY
    private val fallback = lazy { LatinTextRecognizer() }
    private var paddle: PaddleOCR? = null
    private var idle: Job? = null
    @Volatile private var closed = false

    suspend fun recognize(
        bitmap: Bitmap,
        sourceWidth: Int = bitmap.width,
        sourceHeight: Int = bitmap.height,
        allowFallback: Boolean = true,
    ): OcrResult = inferenceGate.withLock {
        check(!closed)
        idle?.cancel()
        val useTiny = fixedTiny ?: fastMode(app)
        if (useTiny != tiny) {
            releaseSession()
            tiny = useTiny
        }
        val start = SystemClock.elapsedRealtime()
        try {
            val result = try {
                recognizePage(bitmap, sourceWidth, sourceHeight)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                if (!allowFallback) {
                    releaseSession()
                    throw IllegalStateException("Selected PaddleOCR engine unavailable")
                }
                backup(bitmap, sourceWidth, sourceHeight, failure)
            } catch (failure: LinkageError) {
                if (!allowFallback) {
                    releaseSession()
                    throw IllegalStateException("Selected PaddleOCR engine unavailable")
                }
                backup(bitmap, sourceWidth, sourceHeight, failure)
            }
            currentCoroutineContext().ensureActive()
            status.value = "Last OCR · " + result.engine
            result.copy(durationMillis = SystemClock.elapsedRealtime() - start)
        } finally {
            if (paddle != null && !closed) {
                idle = cleanup.launch {
                    delay(30_000)
                    inferenceGate.withLock { releaseSession() }
                }
            }
        }
    }

    private suspend fun recognizePage(bitmap: Bitmap, w: Int, h: Int): OcrResult {
        if (paddle == null) withContext(NonCancellable + Dispatchers.IO) {
            check(OpenCVUtils.init(app))
            val side = detectorLimit ?: if (tiny) 1600 else 2400
            val path = if (tiny) "models/v6" else "models/v6small"
            paddle = PaddleOCR.create(app, PaddleOCRConfig(
                detThresh = 0.2f, detBoxThresh = if (tiny) 0.4f else 0.45f, detUnclipRatio = 1.4f,
                detMaxSideLimit = side,
            ), EngineConfig(reuseArena = side <= 1600), "$path/det.onnx", "$path/rec.onnx", "$path/rec.yml")
            Log.i("ManhwaScan", "Paddle model load=${paddle?.coldLoadTimeMs}ms")
        }
        currentCoroutineContext().ensureActive()
        val run = checkNotNull(paddle).recognize(bitmap)
        val blocks = run.results.map { line ->
            val points = line.box.points
            val box = PixelBounds(
                floor(points.minOf { it.x }).toInt().coerceIn(0, bitmap.width),
                floor(points.minOf { it.y }).toInt().coerceIn(0, bitmap.height),
                ceil(points.maxOf { it.x }).toInt().coerceIn(0, bitmap.width),
                ceil(points.maxOf { it.y }).toInt().coerceIn(0, bitmap.height),
            )
            OcrBlock(line.text, box, listOf(OcrLine(line.text, box, confidence = line.confidence)))
        }
        return OcrResult(blocks.joinToString("\n") { it.text }, blocks, bitmap.width, bitmap.height,
            run.totalTimeMs, w, h, modelName)
    }

    private suspend fun backup(bitmap: Bitmap, w: Int, h: Int, failure: Throwable): OcrResult {
        Log.w("ManhwaScan", "Paddle unavailable: ${failure.javaClass.simpleName}")
        releaseSession()
        return fallback.value.recognize(bitmap, w, h).copy(engine = "ML Kit fallback")
    }

    private suspend fun releaseSession() {
        val session = paddle ?: return
        paddle = null
        withContext(NonCancellable) { session.release() }
    }

    override fun close() {
        closed = true
        cleanup.launch {
            inferenceGate.withLock {
                idle?.cancel()
                releaseSession()
                if (fallback.isInitialized()) fallback.value.close()
            }
        }
    }

    companion object {
        const val PRIMARY = "PP-OCRv6 Small"
        const val FAST = "PP-OCRv6 Tiny"
        fun fastMode(context: Context) = context.getSharedPreferences("ocr", Context.MODE_PRIVATE)
            .getBoolean("fast", false)

        fun selectFast(context: Context, enabled: Boolean) {
            context.getSharedPreferences("ocr", Context.MODE_PRIVATE).edit().putBoolean("fast", enabled).apply()
        }

        private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val status = MutableStateFlow("ML Kit fallback available")
        val diagnostic = status.asStateFlow()
    }
}
