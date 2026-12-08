package com.abdellahgo.manhwalens.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import java.nio.ByteBuffer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** Main-thread owner of a single projection token and virtual display. */
internal class ProjectionFrames(
    private val context: Context,
    private val projection: MediaProjection,
    private val stopped: () -> Unit,
) : AutoCloseable {
    private val handler = Handler(Looper.getMainLooper())
    private var display: VirtualDisplay? = null
    private var projectedSize: FrameSize? = null
    private var pending: PendingFrame? = null
    private var visible = true
    private var closed = false

    private val callback = object : MediaProjection.Callback() {
        override fun onStop() {
            release(stopProjection = false)
            stopped()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width <= 0 || height <= 0) return
            projectedSize = FrameSize(width, height)
            onConfigurationChanged()
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
        }
    }

    init {
        projection.registerCallback(callback, handler)
    }

    fun onConfigurationChanged() {
        val request = pending ?: return
        if (request.size != frameSize()) request.frame.complete(null)
    }

    suspend fun takeFrame(): Bitmap? {
        check(!closed && pending == null)
        return withTimeoutOrNull(3_500) {
            var frame: Bitmap? = null
            while (frame == null) {
                frame = readFrame(frameSize())
            }
            frame
        }
    }

    private suspend fun readFrame(size: FrameSize): Bitmap? {
        val dpi = context.resources.configuration.densityDpi
        val reader = ImageReader.newInstance(size.width, size.height, PixelFormat.RGBA_8888, 2)
        val request = PendingFrame(size)
        pending = request
        try {
            // A new reader starts with an empty queue, after the overlay has been removed.
            reader.setOnImageAvailableListener({ source ->
                if (!request.frame.isCompleted) {
                    try {
                        source.acquireLatestImage()?.use { image ->
                            if (!visible) throw CaptureNotVisible()
                            request.frame.complete(image.toBitmap())
                        }
                    } catch (error: Exception) {
                        request.frame.completeExceptionally(error)
                    }
                }
            }, handler)
            val existing = display
            if (existing == null) {
                display = checkNotNull(
                    projection.createVirtualDisplay(
                        "Manhwa Lens capture", size.width, size.height, dpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler,
                    )
                )
            } else {
                existing.resize(size.width, size.height, dpi)
                existing.surface = reader.surface
            }
            val bitmap = request.frame.await()
            return bitmap.takeIf { size == frameSize() }
        } finally {
            pending = null
            try {
                display?.surface = null
            } finally {
                reader.setOnImageAvailableListener(null, null)
                reader.close()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun frameSize(): FrameSize {
        projectedSize?.let { return it }
        val metrics = DisplayMetrics()
        val manager = context.getSystemService(DisplayManager::class.java)
        checkNotNull(manager.getDisplay(Display.DEFAULT_DISPLAY)).getRealMetrics(metrics)
        return FrameSize(metrics.widthPixels, metrics.heightPixels)
    }

    override fun close() = release(stopProjection = true)

    private fun release(stopProjection: Boolean) {
        if (closed) return
        closed = true
        pending?.frame?.cancel()
        display?.release()
        display = null
        projection.unregisterCallback(callback)
        if (stopProjection) projection.stop()
    }
}

internal class CaptureNotVisible : IllegalStateException()

private data class FrameSize(val width: Int, val height: Int)

private class PendingFrame(val size: FrameSize) {
    val frame = CompletableDeferred<Bitmap?>()
}

private fun Image.toBitmap(): Bitmap {
    val plane = planes.single()
    val rowBytes = width * 4
    check(plane.pixelStride == 4 && plane.rowStride >= rowBytes)
    val pixels = plane.buffer.duplicate()
    val start = pixels.position()
    val limit = pixels.limit()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    if (plane.rowStride == rowBytes) {
        bitmap.copyPixelsFromBuffer(pixels)
    } else {
        val packed = ByteBuffer.allocate(rowBytes * height)
        for (row in 0 until height) {
            val offset = start + row * plane.rowStride
            pixels.limit(limit).position(offset).limit(offset + rowBytes)
            packed.put(pixels)
        }
        packed.flip()
        bitmap.copyPixelsFromBuffer(packed)
    }
    return bitmap
}
