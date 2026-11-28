package it.tratto.notes.core.model

/** Whole words in text or markdown (letters and apostrophes; markdown markers are never part of a word). */
object Words {
    /** Anything written between spaces (words, numbers, symbols, punctuation), bullets excepted. */
    val PIECE = Regex("[^\\s\u2022]+")

    /** One word: letters and apostrophes. */
    val PATTERN = Regex("[\\p{L}']+")
    private val WORD = PATTERN

    fun of(text: String): List<String> = WORD.findAll(text).map { it.value }.toList()

    /** Character ranges of [word] as a whole word in [text]. */
    fun rangesOf(text: String, word: String): List<IntRange> =
        WORD.findAll(text).filter { it.value == word }.map { it.range }.toList()

    /** [text] without the given words (word → occurrence) and the space after each; tidy around what is left. */
    fun remove(text: String, words: Collection<Pair<String, Int>>): String {
        val ranges = words.mapNotNull { (word, occurrence) -> rangesOf(text, word).getOrNull(occurrence) }.sortedByDescending { it.first }
        var result = text
        for (range in ranges) {
            val end = if (range.last + 1 < result.length && result[range.last + 1] == ' ') range.last + 2 else range.last + 1
            val start = if (end == range.last + 1 && range.first > 0 && result[range.first - 1] == ' ') range.first - 1 else range.first
            result = result.removeRange(start, end)
        }
        return result.trim()
    }

    /** [text] with the [occurrence]-th whole-word [word] (0-based) replaced; unchanged when there is none. */
    fun replace(text: String, word: String, occurrence: Int, replacement: String): String {
        val range = rangesOf(text, word).getOrNull(occurrence) ?: return text
        return text.replaceRange(range, replacement)
    }
}
