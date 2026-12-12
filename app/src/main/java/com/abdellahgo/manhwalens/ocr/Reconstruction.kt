package com.abdellahgo.manhwalens.ocr

import java.text.Normalizer

/** Keep explicit paragraph boundaries. Only U+00AD marks a discretionary hyphen unambiguously. */
internal fun reconstructDialogue(raw: String): String {
    val normalized = Normalizer.normalize(raw, Normalizer.Form.NFC)
    return buildString {
        var paragraph = false
        for (line in normalized.lines()) {
            val part = line.trim()
            if (part.isEmpty()) {
                paragraph = isNotEmpty()
                continue
            }
            if (isNotEmpty()) {
                when {
                    paragraph -> append("\n\n")
                    last() == '\u00ad' && part.first().isLetter() -> deleteCharAt(lastIndex)
                    last() in "-‐‑’'" && part.first().isLetter() -> Unit
                    part.first() in ".,…)]" -> Unit
                    else -> append(' ')
                }
            }
            append(part)
            paragraph = false
        }
    }
}
