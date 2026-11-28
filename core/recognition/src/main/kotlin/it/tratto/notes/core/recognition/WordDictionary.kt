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

    private val alphabet: Set<Char> by lazy { frequencies.keys.flatMapTo(HashSet()) { it.toList() } }

    /** Known words one edit (letter changed, added, removed or two swapped) away from [word], most common first. */
    fun neighbours(word: String): List<String> {
        val w = word.lowercase()
        val edits = HashSet<String>()
        for (i in 0..w.length) {
            if (i < w.length) edits += w.removeRange(i, i + 1)
            if (i < w.length - 1) edits += w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2)
            for (c in alphabet) {
                edits += w.substring(0, i) + c + w.substring(i)
                if (i < w.length) edits += w.substring(0, i) + c + w.substring(i + 1)
            }
        }
        edits -= w
        return edits.filter { it in frequencies }.sortedByDescending { frequencies[it] }
    }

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
