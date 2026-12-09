package com.abdellahgo.manhwalens.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyCardTest {
    @Test
    fun selectsFrenchCompoundsWithoutChangingAccentsOrPunctuation() {
        val text = "« l'homme, t’aime, qu'est-ce, l’été, arc‑en‑ciel et 98 ! »"
        val matches = frenchWords(text).toList()
        assertEquals(listOf("l'homme", "t’aime", "qu'est-ce", "l’été", "arc‑en‑ciel", "et", "98"),
            matches.map { it.value })
        assertEquals(matches.map { it.value }, matches.map { text.substring(it.range) })
    }

    @Test
    fun keepsExactOcrAndRestoresItAfterACorrection() {
        val card = StudyCard("Viens àla gare.")
        card.save("Viens à la gare.")
        assertTrue(card.edited)
        assertEquals("Viens à la gare.", card.text)
        assertEquals("Viens àla gare.", card.original)
        card.save("  ")
        assertEquals("Viens à la gare.", card.text)
        card.restore()
        assertFalse(card.edited)
        assertEquals(card.original, card.text)
    }

    @Test
    fun usesThreeSpeechPresetsAndHandlesAnUnknownStoredValue() {
        assertEquals(SpeechRate.PRACTICE, SpeechRate.stored("old"))
        assertEquals(SpeechRate.SLOW, SpeechRate.stored("SLOW"))
        assertEquals(1f, SpeechRate.PRACTICE.next().value)
        assertEquals(0.7f, SpeechRate.NATURAL.next().value)
        assertEquals(0.85f, SpeechRate.SLOW.next().value)
    }
}
