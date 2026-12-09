package com.abdellahgo.manhwalens.ocr

import kotlin.math.abs

internal enum class TextKind { DIALOGUE, SECONDARY, UNCERTAIN }

internal data class ClassifiedDialogue(val dialogue: Dialogue, val kind: TextKind)

private val address = Regex(
    """^(?:(?:[\p{P}\p{S}]{1,4}|\d{1,3}[%\p{L}]?|\p{L})\s+){0,4}(?:https?://)?(?:[\p{L}\d-]+\.)+(?:fr|com|net|org|io|co|eu|be|ch|ca|info|me|app|tv|to)(?:[/?:#][^\s]*)?(?:\s+[\p{L}\d]{1,2})?$""",
    RegexOption.IGNORE_CASE,
)
private val chapter = Regex(
    """^(?:[\p{L}]\s+)?(?:[ée]p(?:isode)?|chap(?:itre|ter)?|ch)[.\s:#-]*\d{1,5}(?:\s*/\s*\d{1,5})?$""",
    RegexOption.IGNORE_CASE,
)
private val navigation = Regex("""^[#<>‹›«»←→]?\s*\d{1,5}(?:\s*/\s*\d{1,5})?\s*[<>‹›«»←→]?$""")
private val control = Regex("""^(?:menu|search|rechercher|accueil|pr[ée]c[ée]dent|suivant|previous|next|chapitres)$""", RegexOption.IGNORE_CASE)
private val episodeControl = Regex(
    """^[<>‹›←→«»\s]*(?:(?:[ée]pisode|chapitre)\s+(?:pr[ée]c[ée]dent|suivant)|(?:prochain|dernier)\s+[ée]pisode|(?:liste\s+des?|tous\s+les|voir\s+les)\s+[ée]pisodes|(?:previous|next)\s+(?:episode|chapter))[<>‹›←→«»\s]*$""",
    RegexOption.IGNORE_CASE,
)
private val addressSpacing = Regex("""\s*([./])\s*""")
private val domainWatermark = Regex("""^(?:[\p{L}\d-]{2,}\.)+[\p{L}]{2,15}$""")

/** Classification changes presentation only. OCR groups, their order, and their text remain intact. */
internal fun classifyDialogues(
    groups: List<Dialogue>,
    width: Int,
    height: Int,
    readingArea: PixelBounds? = null,
    pixel: ((Int, Int) -> Int)? = null,
): List<ClassifiedDialogue> {
    val heights = groups.flatMap { it.lines }.mapNotNull { it.bounds?.height?.takeIf { h -> h > 0 } }.sorted()
    val reference = heights.getOrNull(heights.size * 2 / 3) ?: 0
    val valid = groups.map { group ->
        group.bounds?.takeIf { it.width > 0 && it.height > 0 && it.left < width && it.top < height &&
            it.right > 0 && it.bottom > 0 }
    }
    val texts = groups.map { it.text.trim().trimEnd('…') }
    val addresses = texts.map { address.matches(it.replace(addressSpacing, "$1")) }
    val chapters = texts.map(chapter::matches)
    val labelRows = valid.mapIndexedNotNull { i, bounds ->
        bounds?.top?.takeIf { addresses[i] || chapters[i] }
    }
    val bars = if (pixel == null) emptyList() else valid.mapIndexedNotNull { i, bounds ->
        bounds?.takeIf { addresses[i] }
            ?.let { toolbarRows(it, width, height, maxOf(reference, it.height), pixel) }
    }

    return groups.mapIndexed { i, group ->
        val bounds = valid[i]
        val text = texts[i]
        val kind = when {
            bounds == null -> TextKind.DIALOGUE
            readingArea != null && !bounds.intersects(readingArea) -> TextKind.SECONDARY
            group.lines.size > 1 || text.none { it.isLetterOrDigit() } -> TextKind.DIALOGUE
            else -> {
                val edge = minOf(bounds.top, height - bounds.bottom) <= reference * 3
                val small = bounds.height < reference * 0.81
                val inToolbar = bars.any { bounds.top >= it.first && bounds.bottom - 1 <= it.last }
                val flat = pixel != null && flatMargins(bounds, width, height, pixel)
                val confidence = group.lines.single().confidence?.takeIf { it in 0f..1f }
                val upperCase = text.any(Char::isLetter) && text.none(Char::isLowerCase)
                when {
                    addresses[i] && (inToolbar || edge || (flat && (small || upperCase || '/' in text))) ->
                        TextKind.SECONDARY
                    flat && small && upperCase && domainWatermark.matches(text.replace(addressSpacing, "$1")) ->
                        TextKind.SECONDARY
                    chapters[i] && (inToolbar || flat && (small || edge)) -> TextKind.SECONDARY
                    navigation.matches(text) && (inToolbar || flat && edge &&
                        small || flat && labelRows.any { abs(bounds.top - it) <= reference }) ->
                        TextKind.SECONDARY
                    control.matches(text) && inToolbar -> TextKind.SECONDARY
                    episodeControl.matches(text) && flat -> TextKind.SECONDARY
                    text.length <= 2 && small && confidence != null && confidence < 0.72f &&
                        (edge || confidence < 0.48f) -> TextKind.UNCERTAIN
                    text.length == 1 && text[0].isLowerCase() && small && flat -> TextKind.UNCERTAIN
                    else -> TextKind.DIALOGUE
                }
            }
        }
        ClassifiedDialogue(group, kind)
    }
}

private fun PixelBounds.intersects(other: PixelBounds) =
    left < other.right && right > other.left && top < other.bottom && bottom > other.top

/**
 * An address near a screen edge is an anchor, not a crop instruction. Look for an
 * edge-connected, near-solid UI band ending at a change across the outer columns.
 */
private fun toolbarRows(
    anchor: PixelBounds, width: Int, height: Int, glyph: Int, pixel: (Int, Int) -> Int,
): IntRange? {
    val fromTop = anchor.top <= height - anchor.bottom
    val edgeDistance = if (fromTop) anchor.top else height - anchor.bottom
    if (edgeDistance > glyph * 3 || !flatMargins(anchor, width, height, pixel)) return null
    val center = (anchor.top + anchor.bottom).div(2).coerceIn(0, height - 1)
    val inner = if (fromTop) anchor.bottom else anchor.top - 1
    val direction = if (fromTop) 1 else -1
    val xs = listOf(width / 30, width / 10, width * 9 / 10, width * 29 / 30)
    val colors = xs.map { pixel(it, center) }
    val boundary = (0..glyph * 2 step maxOf(1, glyph / 6))
        .map { inner + direction * it }
        .firstOrNull { y ->
            y in 0 until height &&
                xs.indices.count { colorDistance(colors[it], pixel(xs[it], y)) >= 25 } >= 3
        } ?: if (fromTop) anchor.bottom else anchor.top - 1
    return if (fromTop) 0 until boundary else (boundary + 1) until height
}

private fun flatMargins(
    bounds: PixelBounds, width: Int, height: Int, pixel: (Int, Int) -> Int,
): Boolean {
    val inset = (bounds.height / 3).coerceAtLeast(1)
    val y = ((bounds.top + bounds.bottom) / 2).coerceIn(0, height - 1)
    val xs = listOf(bounds.left - inset, bounds.left - inset * 2, bounds.right + inset, bounds.right + inset * 2)
        .filter { it in 0 until width }
    val colors = xs.map { pixel(it, y) }
    return colors.size >= 3 && colors.all { colorDistance(colors.first(), it) <= 23 }
}

private fun colorDistance(a: Int, b: Int): Int =
    maxOf(abs((a shr 16 and 255) - (b shr 16 and 255)), abs((a shr 8 and 255) - (b shr 8 and 255)),
        abs((a and 255) - (b and 255)))
