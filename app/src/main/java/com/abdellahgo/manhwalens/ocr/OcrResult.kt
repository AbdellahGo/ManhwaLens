package com.abdellahgo.manhwalens.ocr

/** Coordinates use the upright OCR bitmap's pixel space, with an origin at its top left. */
data class PixelBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2f
}

data class OcrElement(val text: String, val bounds: PixelBounds?, val confidence: Float?)

data class OcrLine(
    val text: String,
    val bounds: PixelBounds?,
    val elements: List<OcrElement> = emptyList(),
    val confidence: Float? = null,
)

data class OcrBlock(val text: String, val bounds: PixelBounds?, val lines: List<OcrLine>)

data class OcrResult(
    val text: String,
    val blocks: List<OcrBlock>,
    val imageWidth: Int,
    val imageHeight: Int,
    val durationMillis: Long,
    val sourceWidth: Int = imageWidth,
    val sourceHeight: Int = imageHeight,
    val engine: String = "ML Kit",
)
