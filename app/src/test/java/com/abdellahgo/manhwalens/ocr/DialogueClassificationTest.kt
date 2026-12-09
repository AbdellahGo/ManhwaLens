package com.abdellahgo.manhwalens.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class DialogueClassificationTest {
    @Test
    fun keepsDialogueWhileHidingToolbarWatermarkNavigationAndFragments() {
        val groups = listOf(
            group("m.scan-manga.com/lecture-", 80, 14, 360, 12),
            group("m.webtoons.com/fr/a A", 100, 30, 385, 12),
            group("E Ep. 1", 85, 46, 180, 11),
            group("98", 420, 47, 444, 10),
            group("RIMUSCAN.FR", 150, 341, 320, 11),
            group("n", 422, 338, 429, 6, 0.41f),
            group("YA", 100, 140, 148, 26),
            group("98", 220, 180, 260, 25),
            group("…!", 115, 214, 143, 25),
            group("CRAC !", 340, 166, 434, 25),
            group("Je suis là.", 40, 240, 156, 23),
            group("98 ans.", 200, 246, 309, 22),
            group("Retrouve-moi sur exemple.fr demain.", 44, 275, 430, 22),
        )
        val classified = classifyDialogues(groups, 500, 700, pixel = { _, y -> if (y < 62) -1 else 0xFF142630.toInt() })
        assertEquals(listOf(
            TextKind.SECONDARY, TextKind.SECONDARY, TextKind.SECONDARY, TextKind.SECONDARY,
            TextKind.SECONDARY, TextKind.UNCERTAIN, TextKind.DIALOGUE, TextKind.DIALOGUE,
            TextKind.DIALOGUE, TextKind.DIALOGUE, TextKind.DIALOGUE, TextKind.DIALOGUE, TextKind.DIALOGUE,
        ), classified.map { it.kind })
        assertEquals(groups, classified.map { it.dialogue })
    }

    @Test
    fun handlesBottomToolbarAndKeepsPartiallyVisibleDialogueInReadingArea() {
        val groups = listOf(
            group("Ah !", 44, 70, 91, 24),
            group("Oui !", 44, 97, 91, 24),
            group("42", 383, 673, 405, 13),
            group("m.exemple.fr/page", 58, 667, 260, 17),
        )
        val classified = classifyDialogues(groups, 460, 700, pixel = { _, y -> if (y >= 660) -1 else 0xFF201127.toInt() })
        assertEquals(listOf(TextKind.DIALOGUE, TextKind.DIALOGUE, TextKind.SECONDARY, TextKind.SECONDARY),
            classified.map { it.kind })
        assertEquals(listOf(TextKind.SECONDARY, TextKind.DIALOGUE, TextKind.SECONDARY, TextKind.SECONDARY),
            classifyDialogues(groups, 460, 700, PixelBounds(0, 100, 460, 300)).map { it.kind })
    }

    @Test
    fun keepsBorderlessMentionAndLowConfidenceShortUtteranceRecoverable() {
        val hearing = group("YA", 230, 245, 248, 8, 0.36f)
        val narration = group("Aujourd’hui, une nouvelle aventure.", 70, 128, 350, 24)
        val result = classifyDialogues(listOf(hearing, narration), 460, 700, pixel = { x, _ -> x * 700 })
        assertEquals(listOf(TextKind.UNCERTAIN, TextKind.DIALOGUE), result.map { it.kind })
        assertEquals("YA", result.first().dialogue.text)
    }

    @Test
    fun detectsAnEmbeddedNavigationRowWithoutUsingScreenHeight() {
        val groups = listOf(
            group("m.exemples.fr/fr/a A", 45, 490, 250, 22),
            group("42", 383, 493, 415, 22),
            group("42", 126, 285, 158, 22),
        )
        val result = classifyDialogues(groups, 460, 1100, pixel = { _, y -> if (y in 450..550) -1 else 0xFF201127.toInt() })
        assertEquals(listOf(TextKind.SECONDARY, TextKind.SECONDARY, TextKind.DIALOGUE), result.map { it.kind })
    }

    @Test
    fun recognizesAnAddressPrefixedByBrowserIconsAndPercent() {
        val groups = listOf(
            group("+ 2% m.exemple.fr/fr/ti", 85, 23, 320, 20),
            group("+ 2o m.exemple.fr/fr/ti A", 85, 23, 320, 20),
            group("Prochain épisode", 175, 653, 360, 20),
            group("Il a dit : prochain épisode !", 40, 389, 381, 24),
        )
        val result = classifyDialogues(groups, 460, 750, pixel = { _, y -> if (y < 65 || y > 640) -1 else 0xFF201127.toInt() })
        assertEquals(listOf(TextKind.SECONDARY, TextKind.SECONDARY, TextKind.SECONDARY, TextKind.DIALOGUE),
            result.map { it.kind })
    }

    @Test
    fun usesSizeAndBackgroundToSeparateUnfamiliarDomainFromNarration() {
        val groups = listOf(
            group("Tous les épisodes", 100, 54, 280, 19),
            group("ATELIER.ART", 300, 410, 410, 13),
            group("ATELIER.ART", 100, 530, 250, 32),
            group("YA", 100, 190, 155, 32),
            group("98 !", 220, 236, 280, 32),
        )
        val kinds = classifyDialogues(groups, 500, 720, pixel = { _, _ -> 0xFF262C38.toInt() }).map { it.kind }
        assertEquals(listOf(TextKind.SECONDARY, TextKind.SECONDARY, TextKind.DIALOGUE, TextKind.DIALOGUE,
            TextKind.DIALOGUE), kinds)
    }

    private fun group(text: String, left: Int, top: Int, right: Int, height: Int, confidence: Float = 0.96f): Dialogue {
        val box = PixelBounds(left, top, right, top + height)
        return Dialogue(listOf(OcrLine(text, box, confidence = confidence)), box)
    }
}
