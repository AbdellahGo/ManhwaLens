package com.abdellahgo.manhwalens.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class DialogueGroupingTest {
    @Test
    fun mergesCenteredLinesAcrossBlocksAndPreservesOriginalCharacters() {
        val groups = group(
            listOf(line("J’ai déjà  lu", 20, 10, 140)),
            listOf(line("l’été !  ", 47, 35, 113)),
        )
        assertEquals(listOf("J’ai déjà  lu\nl’été !  "), groups)
    }

    @Test
    fun separatesSideBySideLinesInOneOcrBlockAndOrdersThemLeftToRight() {
        assertEquals(
            listOf("À gauche", "À droite"),
            group(listOf(line("À droite", 139, 10, 221), line("À gauche", 30, 18, 123))),
        )
    }

    @Test
    fun mergesMultilineDialogueAndKeepsNearbyIndependentBubbleSeparate() {
        assertEquals(
            listOf("On arrive\nce soir.", "Attends !"),
            group(
                listOf(
                    line("Attends !", 29, 68, 109),
                    line("ce soir.", 33, 35, 116),
                    line("On arrive", 20, 10, 130),
                )
            ),
        )
    }

    @Test
    fun keepsDistantAndDifferentSizedTextSeparate() {
        assertEquals(
            listOf("Petit", "GRAND", "Loin"),
            group(listOf(line("Petit", 40, 0, 100, 13), line("GRAND", 34, 19, 108, 34), line("Loin", 36, 90, 106))),
        )
    }

    @Test
    fun avoidsAmbiguousLinks() {
        assertEquals(
            listOf("Haut", "Milieu", "Bas"),
            group(
                listOf(line("Haut", 20, 0, 120)),
                listOf(line("Milieu", 7, 24, 107), line("Bas", 33, 24, 133)),
            ),
        )
    }

    @Test
    fun preservesUnlocatedAndBlockOnlyText() {
        val result = OcrResult(
            "", listOf(OcrBlock("bloc", PixelBounds(0, 20, 60, 40), emptyList()),
                OcrBlock("sans boîte", null, listOf(OcrLine("sans boîte", null)))),
            300, 300, 0,
        )
        assertEquals(listOf("bloc", "sans boîte"), groupDialogues(result).map { it.text })
    }

    @Test
    fun handlesEmptyAndUnstructuredResults() {
        assertEquals(emptyList<Dialogue>(), groupDialogues(OcrResult("", emptyList(), 100, 100, 0)))
        assertEquals(
            listOf("Une phrase"),
            groupDialogues(OcrResult("Une phrase", emptyList(), 100, 100, 0)).map { it.text },
        )
    }

    private fun group(vararg blocks: List<OcrLine>): List<String> {
        val result = OcrResult("", blocks.map { OcrBlock("", null, it) }, 300, 300, 0)
        return groupDialogues(result).map { it.text }
    }

    private fun line(text: String, left: Int, top: Int, right: Int, height: Int = 20) =
        OcrLine(text, PixelBounds(left, top, right, top + height))
}
