package it.tratto.notes.core.recognition

import java.text.Normalizer
import kotlin.math.ln

/**
 * Word frequencies of one language (lowercase), used to choose among the recognizer's candidates and to restore
 * accents ("piu" → "più"). Pure Kotlin so it is tested on the JVM.
 */
class WordDictionary(private val frequencies: Map<String, Long>) {

    /** Accent-free form → its most frequent accented spelling, when that differs. */
    private val accented: Map<String, String> = frequencies.entries
        .groupBy({ stripAccents(it.key) }, { it })
        .mapNotNull { (bare, entries) -> entries.maxBy { it.value }.key.takeIf { it != bare }?.let { bare to it } }
        .toMap()

    fun frequency(word: String): Long = frequencies[word.lowercase()] ?: 0L

    /** Log-frequency score: higher for common words, 0 for unknown ones. */
    fun score(word: String): Double = ln(frequency(word) + 1.0)

    /** The usual accented spelling of [word] ("piu" → "più"), or null when it has none or is already right. */
    fun accentedForm(word: String): String? {
        val lower = word.lowercase()
        val best = accented[stripAccents(lower)] ?: return null
        return best.takeIf { it != lower && frequency(best) > frequency(lower) }
    }

    companion object {
        /** Parses "word<TAB>count" lines. */
        fun parse(lines: Sequence<String>): WordDictionary = WordDictionary(
            lines.mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) null else line.substring(0, tab) to (line.substring(tab + 1).toLongOrNull() ?: return@mapNotNull null)
            }.toMap(),
        )

        fun stripAccents(word: String): String =
            Normalizer.normalize(word, Normalizer.Form.NFD).replace(COMBINING, "")

        private val COMBINING = Regex("\\p{Mn}+")
    }
}
