package it.tratto.notes.core.recognition

import kotlin.math.ln

/**
 * Picks the most plausible of the recognizer's candidates and fixes its words: real words of the language beat
 * rare or unknown ones (the recognizer's own order breaks ties), the user's personal words (names, terms) are
 * preferred and near-misses of them corrected ("Fabro" → "Fabio"), missing accents restored ("piu" → "più").
 * Pure Kotlin: no grammar, so it cannot tell "è di" from "è il" (the optional local AI can).
 */
object CandidateChooser {

    fun choose(candidates: List<String>, dictionary: WordDictionary?, personal: Set<String>): String? =
        rank(candidates, dictionary, personal).firstOrNull()

    /** All candidates, fixed word by word, without duplicates, most plausible first (input for the local AI). */
    fun rank(candidates: List<String>, dictionary: WordDictionary?, personal: Set<String>): List<String> =
        candidates.withIndex()
            .filter { it.value.isNotBlank() }
            .sortedByDescending { (rank, text) -> plausibility(text, dictionary, personal) - rank * RANK_PENALTY }
            .map { fix(it.value, dictionary, personal) }
            .distinct()

    /** Word by word: personal near-misses and missing accents, keeping capitalization and punctuation. */
    fun fix(text: String, dictionary: WordDictionary?, personal: Set<String>): String =
        WORD.replace(text) { match ->
            val word = match.value
            val replacement = personalMatch(word, dictionary, personal) ?: dictionary?.accentedForm(word)
            replacement?.let { matchCase(it, word) } ?: word
        }

    private fun plausibility(text: String, dictionary: WordDictionary?, personal: Set<String>): Double {
        val words = WORD.findAll(text).map { it.value }.toList()
        if (words.isEmpty()) return 0.0
        return words.sumOf { wordScore(it, dictionary, personal) } / words.size
    }

    private fun wordScore(word: String, dictionary: WordDictionary?, personal: Set<String>): Double {
        val lower = word.lowercase()
        if (lower in personal) return PERSONAL_SCORE
        if (dictionary == null) return 0.0
        dictionary.frequency(lower).takeIf { it > 0 }?.let { return ln(it + 1.0) }
        dictionary.accentedForm(lower)?.let { return dictionary.score(it) }
        if (personalMatch(word, dictionary, personal) != null) return PERSONAL_SCORE - 1
        return UNKNOWN_SCORE
    }

    /** A personal word one letter away from [word], when [word] itself is not a common word. */
    private fun personalMatch(word: String, dictionary: WordDictionary?, personal: Set<String>): String? {
        val lower = word.lowercase()
        if (lower.length < MIN_FUZZY_LENGTH || lower in personal) return null
        if ((dictionary?.frequency(lower) ?: 0L) > COMMON_WORD) return null
        return personal.firstOrNull { it.length >= MIN_FUZZY_LENGTH && it.first() == lower.first() && editDistance(it, lower) == 1 }
    }

    private fun matchCase(replacement: String, original: String): String = when {
        original.length > 1 && original.all { !it.isLetter() || it.isUpperCase() } -> replacement.uppercase()
        original.first().isUpperCase() -> replacement.replaceFirstChar { it.uppercaseChar() }
        else -> replacement
    }

    /** Levenshtein distance (words are short). */
    internal fun editDistance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
            }
            previous = current
        }
        return previous[b.length]
    }

    private val WORD = Regex("[\\p{L}']+")
    private const val RANK_PENALTY = 0.08
    private const val PERSONAL_SCORE = 14.0
    private const val UNKNOWN_SCORE = -3.0
    private const val MIN_FUZZY_LENGTH = 4
    private const val COMMON_WORD = 5_000L
}
