package it.tratto.notes.core.model

/** Whole words in text or markdown (letters and apostrophes; markdown markers are never part of a word). */
object Words {
    private val WORD = Regex("[\\p{L}']+")

    fun of(text: String): List<String> = WORD.findAll(text).map { it.value }.toList()

    /** Character ranges of [word] as a whole word in [text]. */
    fun rangesOf(text: String, word: String): List<IntRange> =
        WORD.findAll(text).filter { it.value == word }.map { it.range }.toList()

    /** [text] with the [occurrence]-th whole-word [word] (0-based) replaced; unchanged when there is none. */
    fun replace(text: String, word: String, occurrence: Int, replacement: String): String {
        val range = rangesOf(text, word).getOrNull(occurrence) ?: return text
        return text.replaceRange(range, replacement)
    }
}
