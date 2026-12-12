package com.abdellahgo.manhwalens.learning

import com.abdellahgo.manhwalens.ocr.reconstructDialogue
import org.junit.Assert.assertEquals
import org.junit.Test

class ReconstructionTest {
    @Test fun passesTheWholeCardToBothActionsAndRestoresWithoutLosingRawLines() {
        val raw = "IMPOSSIBLE DE\nBRISER ÇA AVEC\nUNE FORCE NORMALE."
        val sentence = "IMPOSSIBLE DE BRISER ÇA AVEC UNE FORCE NORMALE."
        val card = StudyCard(raw)
        fun checkCalls(expected: String) {
            val sent = mutableListOf<String>()
            card.forTranslation { sent.add(it) }
            card.speak { sent.add(it) }
            assertEquals(listOf(expected, expected), sent)
            assertEquals(raw, card.original)
        }
        checkCalls(sentence)
        card.save("Il est solide.")
        checkCalls("Il est solide.")
        card.restore()
        checkCalls(sentence)
    }

    @Test fun keepsHyphensUnlessTheInputExplicitlyMarksASoftBreak() {
        assertEquals("EXTRAORDINAIRE", reconstructDialogue("EXTRAOR\u00ad\nDINAIRE"))
        assertEquals("EXTRAOR-DINAIRE", reconstructDialogue("EXTRAOR-\nDINAIRE"))
        assertEquals("Qu’est-ce", reconstructDialogue("Qu’est-\nce"))
        assertEquals("L’été.\n\nIL EST SOLIDE.", reconstructDialogue("L’\ne\u0301té.\n\nIL EST\nSOLIDE."))
    }
}
