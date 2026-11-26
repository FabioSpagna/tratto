package it.tratto.notes.core.recognition

import it.tratto.notes.core.model.Words
import kotlin.math.ln

/**
 * Picks the most plausible of the recognizer's candidates and fixes its words: real words of the language beat
 * rare or unknown ones (the recognizer's own order breaks ties), the user's personal words (names, terms) are
 * preferred and near-misses of them corrected ("Fabro" → "Fabio"), missing accents restored ("piu" → "più").
 * Words the user corrected before ([corrections], wrong → right) are avoided in favour of the right ones.
 * Pure Kotlin: no grammar, so it cannot tell "è di" from "è il" (the optional local AI can).
 */
object CandidateChooser {

    fun choose(
        candidates: List<String>,
        dictionary: WordDictionary?,
        personal: Set<String>,
        corrections: Map<String, String> = emptyMap(),
    ): String? = rank(candidates, dictionary, personal, corrections).firstOrNull()

    /** All candidates, fixed word by word, without duplicates, most plausible first (input for the local AI). */
    fun rank(
        candidates: List<String>,
        dictionary: WordDictionary?,
        personal: Set<String>,
        corrections: Map<String, String> = emptyMap(),
    ): List<String> {
        val preferred = corrections.values.toSet()
        return candidates.withIndex()
            .filter { it.value.isNotBlank() }
            .sortedByDescending { (rank, text) ->
                plausibility(text) { wordScore(it, dictionary, personal, corrections.keys, preferred) } - rank * RANK_PENALTY
            }
            .map { joinSplitWords(fix(it.value, dictionary, personal), dictionary, personal) }
            .distinct()
    }

    /**
     * A word the recognizer cut in two ("cooretto re" for "correttore"): two neighbouring pieces, at least one of them
     * not a word, whose union is a known word up to one letter, become that word.
     */
    fun joinSplitWords(text: String, dictionary: WordDictionary?, personal: Set<String>): String {
        if (dictionary == null) return text
        val words = WORD.findAll(text).toList()
        val out = StringBuilder()
        var copied = 0
        var i = 0
        while (i < words.size - 1) {
            val (a, b) = words[i] to words[i + 1]
            val adjacent = text.substring(a.range.last + 1, b.range.first).let { it.isNotEmpty() && it.isBlank() && '\n' !in it }
            val target = if (adjacent) joinedWord(a.value, b.value, dictionary, personal) else null
            if (target == null) {
                i++
                continue
            }
            out.append(text, copied, a.range.first).append(matchCase(target, a.value))
            copied = b.range.last + 1
            i += 2
        }
        return out.append(text, copied, text.length).toString()
    }

    private fun joinedWord(first: String, second: String, dictionary: WordDictionary, personal: Set<String>): String? {
        val pieces = listOf(first.lowercase(), second.lowercase())
        val joined = pieces.joinToString("")
        val broken = pieces.any { it !in personal && dictionary.frequency(it) == 0L }
        return when {
            !broken || joined.length < MIN_JOINED_LENGTH -> null
            dictionary.frequency(joined) >= JOIN_MIN_FREQUENCY -> joined
            else -> dictionary.neighbours(joined).firstOrNull { dictionary.frequency(it) >= JOIN_MIN_FREQUENCY }
        }
    }

    /**
     * Words of [chosen] the user may want to check → other plausible readings of the same word among the best
     * [ranked] readings (same position, about as common), or no alternatives for a word unknown to the language.
     */
    fun doubts(chosen: String, ranked: List<String>, dictionary: WordDictionary?, personal: Set<String>): Map<String, List<String>> {
        val words = Words.of(chosen)
        val others = ranked.take(DOUBT_READINGS).map(Words::of).filter { it.size == words.size && it != words }
        val doubts = LinkedHashMap<String, List<String>>()
        words.forEachIndexed { i, word ->
            val unknown = isUnknown(word, dictionary, personal)
            val readings = others.map { it[i] }
                .filter { !it.equals(word, ignoreCase = true) && isAlternative(it, word, unknown, dictionary, personal) }
            // A word that is not in the language: also offer the known words it nearly spells.
            val spellings = if (unknown) dictionary?.neighbours(word).orEmpty().take(MAX_ALTERNATIVES) else emptyList()
            val alternatives = (readings + spellings)
                .map { matchCase(it.lowercase(), word) }
                .distinct()
                .take(MAX_ALTERNATIVES)
            if (alternatives.isNotEmpty() || unknown) doubts[word] = (doubts[word].orEmpty() + alternatives).distinct()
        }
        return doubts
    }

    private fun isUnknown(word: String, dictionary: WordDictionary?, personal: Set<String>): Boolean {
        val lower = word.lowercase()
        return dictionary != null && lower.length >= MIN_UNKNOWN_LENGTH && lower !in personal && dictionary.frequency(lower) == 0L
    }

    /** A reading worth offering: a real word (or the user's), not much rarer than the chosen one. */
    private fun isAlternative(alt: String, chosen: String, chosenUnknown: Boolean, dictionary: WordDictionary?, personal: Set<String>): Boolean {
        val lower = alt.lowercase()
        if (lower in personal || dictionary == null) return true
        if (dictionary.frequency(lower) == 0L) return false
        return chosenUnknown || dictionary.score(lower) >= dictionary.score(chosen) - ALTERNATIVE_MARGIN
    }

    /** Word by word: personal near-misses and missing accents, keeping capitalization and punctuation. */
    fun fix(text: String, dictionary: WordDictionary?, personal: Set<String>): String =
        WORD.replace(text) { match ->
            val word = match.value
            val replacement = personalMatch(word, dictionary, personal) ?: dictionary?.accentedForm(word)
            replacement?.let { matchCase(it, word) } ?: word
        }

    private fun plausibility(text: String, score: (String) -> Double): Double {
        val words = Words.of(text)
        if (words.isEmpty()) return 0.0
        return words.sumOf(score) / words.size
    }

    private fun wordScore(word: String, dictionary: WordDictionary?, personal: Set<String>, avoided: Set<String>, preferred: Set<String>): Double {
        val lower = word.lowercase()
        if (lower in avoided) return UNKNOWN_SCORE
        if (lower in personal || lower in preferred) return PERSONAL_SCORE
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

    /** [replacement] written with [original]'s capitalization. */
    fun matchCase(replacement: String, original: String): String = when {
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
    private const val MIN_UNKNOWN_LENGTH = 3
    private const val MIN_JOINED_LENGTH = 6
    private const val JOIN_MIN_FREQUENCY = 50L
    private const val DOUBT_READINGS = 4
    private const val MAX_ALTERNATIVES = 3
    /** ln-frequency margin: an alternative up to ~20× rarer than the chosen word is still offered. */
    private const val ALTERNATIVE_MARGIN = 3.0
    private const val COMMON_WORD = 5_000L
}
