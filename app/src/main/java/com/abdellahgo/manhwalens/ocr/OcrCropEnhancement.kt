package com.abdellahgo.manhwalens.ocr

import android.graphics.Bitmap
import android.graphics.Color

internal const val MAX_ENHANCEMENT_PIXELS = 500_000L

/** Optional comparison for small crops. The caller retains the unmodified image and result. */
internal fun enhanceOcrCrop(bitmap: Bitmap): Bitmap {
    val width = bitmap.width
    val height = bitmap.height
    require(width.toLong() * height <= MAX_ENHANCEMENT_PIXELS)
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    var low = 255
    var high = 0
    for (i in pixels.indices) {
        val color = pixels[i]
        val gray = (Color.red(color) * 3 + Color.green(color) * 6 + Color.blue(color)) / 10
        pixels[i] = gray
        low = minOf(low, gray)
        high = maxOf(high, gray)
    }
    val span = (high - low).coerceAtLeast(1)
    for (i in pixels.indices) {
        val gray = (pixels[i] - low) * 255 / span
        pixels[i] = Color.rgb(gray, gray, gray)
    }
    val contrast = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    return Bitmap.createScaledBitmap(contrast, width * 2, height * 2, true)
}
