package com.abdellahgo.manhwalens.ocr

import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Give long comic strips more vertical resolution within a bounded decoded pixel budget. */
internal fun importSize(width: Int, height: Int): Pair<Int, Int> {
    val longer = maxOf(width, height)
    val shorter = minOf(width, height)
    val isStrip = longer >= shorter * 2.5
    val limit = if (isStrip) 9600 else 3200
    val sideScale = limit.toDouble() / longer
    val areaScale = if (isStrip) sqrt(5_000_000.0 / (width.toDouble() * height)) else 1.0
    val scale = minOf(1.0, sideScale, areaScale)
    return (width * scale).roundToInt().coerceAtLeast(1) to
        (height * scale).roundToInt().coerceAtLeast(1)
}
