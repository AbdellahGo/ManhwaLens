package com.abdellahgo.manhwalens.ocr

import com.gameocr.app.ocr.BubbleClusterer
import kotlin.math.abs

data class Dialogue(val lines: List<OcrLine>, val bounds: PixelBounds?) {
    val rawText: String get() = lines.joinToString("\n") { it.text }
    val text: String get() = rawText
}

/** Links plausible consecutive lines and leaves a line alone when its neighbors are ambiguous. */
fun groupDialogues(result: OcrResult): List<Dialogue> {
    val located = mutableListOf<LocatedLine>()
    val unlocated = mutableListOf<Dialogue>()
    result.blocks.forEachIndexed { blockIndex, block ->
        val lines = block.lines.ifEmpty { listOf(OcrLine(block.text, block.bounds)) }
        for (line in lines) {
            if (line.text.isBlank()) continue
            val bounds = line.bounds
            if (bounds != null && bounds.width > 0 && bounds.height > 0) {
                located.add(LocatedLine(line, bounds, blockIndex))
            } else {
                unlocated.add(Dialogue(listOf(line), null))
            }
        }
    }
    if (located.isEmpty() && unlocated.isEmpty() && result.text.isNotBlank()) {
        return listOf(Dialogue(listOf(OcrLine(result.text, null)), null))
    }

    // OCR.space word unions have less vertical padding than the Paddle line boxes.
    // Use the same clusterer with the spacing evaluated by CloudReplayTest.
    // The fallback recognizer still supplies block membership, so keep its block-aware path.
    val cloud = result.engine.startsWith("OCR.space")
    if (cloud || result.engine.startsWith("PP-OCRv6")) {
        val rectangles = located.map { (_, b) -> BubbleClusterer.IntRect(b.left, b.top, b.right, b.bottom) }
        val median = rectangles.map { it.height }.sorted().getOrNull(rectangles.size / 2) ?: 0
        val clusters = BubbleClusterer.cluster(rectangles, result.imageWidth, result.imageHeight, gap = if (cloud) median * 3 / 4 else median / 3) { a, b ->
            // Reject lateral bridges and large font changes in stacked Latin lines.
            val overlap = minOf(a.right, b.right) - maxOf(a.left, b.left)
            overlap * 2 >= minOf(a.width, b.width) &&
                maxOf(a.height, b.height) * 3 <= minOf(a.height, b.height) * (if (cloud) 5 else 4) &&
                minOf(a.bottom, b.bottom) - maxOf(a.top, b.top) < minOf(a.height, b.height) / 2
        }
        return readingOrder(clusters.map { bubble ->
            val box = bubble.contentRect
            val lines = bubble.memberIndices.map { located[it] }.sortedBy { it.bounds.top }
            Dialogue(lines.map { it.line }, PixelBounds(box.left, box.top, box.right, box.bottom))
        }) + unlocated
    }

    located.sortBy { it.bounds.top }
    val next = Array(located.size) { Candidate() }
    val previous = Array(located.size) { Candidate() }
    val tallest = located.maxOfOrNull { it.bounds.height } ?: 0
    for (upper in located.indices) {
        for (lower in upper + 1 until located.size) {
            val first = located[upper]
            val second = located[lower]
            if (second.bounds.top - first.bounds.bottom > tallest) break
            val score = linkScore(first, second) ?: continue
            next[upper].consider(lower, score)
            previous[lower].consider(upper, score)
        }
    }

    val groups = mutableListOf<Dialogue>()
    val consumed = BooleanArray(located.size)
    for (start in located.indices) {
        if (consumed[start]) continue
        val lines = mutableListOf<OcrLine>()
        var index = start
        var bounds = located[start].bounds
        while (true) {
            val current = located[index]
            consumed[index] = true
            lines.add(current.line)
            bounds = PixelBounds(
                minOf(bounds.left, current.bounds.left),
                minOf(bounds.top, current.bounds.top),
                maxOf(bounds.right, current.bounds.right),
                maxOf(bounds.bottom, current.bounds.bottom),
            )
            val following = next[index].uniqueIndex
            if (following < 0 || consumed[following] || previous[following].uniqueIndex != index) break
            index = following
        }
        groups.add(Dialogue(lines, bounds))
    }
    return readingOrder(groups) + unlocated
}

private data class LocatedLine(val line: OcrLine, val bounds: PixelBounds, val block: Int)

private class Candidate {
    private var index = -1
    private var best = Float.POSITIVE_INFINITY
    private var second = Float.POSITIVE_INFINITY

    val uniqueIndex: Int get() = if (second - best >= 0.16f) index else -1

    fun consider(candidate: Int, score: Float) {
        if (score < best) {
            index = candidate
            second = best
            best = score
        } else if (score < second) {
            second = score
        }
    }
}

private fun linkScore(upper: LocatedLine, lower: LocatedLine): Float? {
    val a = upper.bounds
    val b = lower.bounds
    val height = minOf(a.height, b.height).toFloat()
    if (height < maxOf(a.height, b.height) * 0.63f) return null
    val gap = (b.top - a.bottom) / height
    val sameBlock = upper.block == lower.block
    if (gap < -0.22f || gap > if (sameBlock) 0.64f else 0.40f) return null

    val overlap = (minOf(a.right, b.right) - maxOf(a.left, b.left)).toFloat() /
        minOf(a.width, b.width)
    if (overlap < 0.62f) return null

    // Both ragged-left and centered lettering are common in French bubbles.
    val left = abs(a.left - b.left) / height
    val center = abs(a.centerX - b.centerX) / height
    val alignment = minOf(left, center)
    if (alignment > if (sameBlock) 0.95f else 0.65f) return null
    return abs(gap - 0.19f) + alignment * 0.42f + (1f - overlap) * 0.4f +
        if (sameBlock) 0f else 0.20f
}

private fun readingOrder(groups: List<Dialogue>): List<Dialogue> = buildList {
    val sorted = groups.sortedBy { checkNotNull(it.bounds).top }
    var start = 0
    while (start < sorted.size) {
        val anchor = checkNotNull(sorted[start].bounds)
        val firstLineHeight = sorted[start].lines.first().bounds?.height ?: anchor.height
        var end = start + 1
        while (end < sorted.size) {
            val next = checkNotNull(sorted[end].bounds)
            if (next.top - anchor.top > firstLineHeight * 0.60f) break
            end++
        }
        addAll(sorted.subList(start, end).sortedBy { checkNotNull(it.bounds).left })
        start = end
    }
}
