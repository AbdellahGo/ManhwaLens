package com.abdellahgo.manhwalens.learning

import com.abdellahgo.manhwalens.ocr.reconstructDialogue

internal class StudyCard(val original: String) {
    val reconstructed = reconstructDialogue(original)
    var text = reconstructed
        private set

    val edited: Boolean get() = text != reconstructed

    fun <T> forTranslation(request: (String) -> T): T = request(text)
    fun speak(request: (String) -> Unit) = request(text)

    fun save(correction: String) {
        if (correction.isNotBlank()) text = correction
    }

    fun restore() {
        text = reconstructed
    }
}

internal enum class SpeechRate(val value: Float, val label: String) {
    SLOW(0.7f, "0.70×"),
    PRACTICE(0.85f, "0.85×"),
    NATURAL(1f, "1.00×");

    fun next(): SpeechRate = entries[(ordinal + 1) % entries.size]

    companion object {
        fun stored(name: String?): SpeechRate = entries.firstOrNull { it.name == name } ?: PRACTICE
    }
}

private val frenchWord = Regex("""[\p{L}\p{M}\p{N}]+(?:['’\-\u2010\u2011][\p{L}\p{M}\p{N}]+)*""")

internal fun frenchWords(text: CharSequence): Sequence<MatchResult> = frenchWord.findAll(text)
