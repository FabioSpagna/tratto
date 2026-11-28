package it.tratto.notes.core.recognition

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import it.tratto.notes.core.ai.LocalAi
import it.tratto.notes.core.ai.WordQuestion
import it.tratto.notes.core.model.Words
import java.io.FileNotFoundException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Turns the recognizer's candidates into the final text, offline: a word-frequency dictionary per language
 * (bundled, `assets/dictionaries/<language>.tsv`) and the user's personal words, then, when the user enabled it,
 * the optional local AI rereads the line in context (its answer is kept only if it stays close to the readings).
 * It also learns from the user's corrections and reports the words worth checking.
 */
interface TextCorrector {
    /**
     * The best reading of one line, corrected; [context] is the text written just before. Null when all are blank.
     * [useAi] false skips the optional local AI (fast enough for the live preview while writing).
     */
    suspend fun read(candidates: List<String>, language: String, context: String = "", useAi: Boolean = true): Reading?

    /** Uncommon words the user typed or corrected (names, terms) become personal words, preferred from now on. */
    suspend fun learn(words: Collection<String>, language: String)

    /** Words the user may have meant by [word]: the corrections they made before, then similar common words. */
    suspend fun suggest(word: String, language: String): List<String>

    /** The user replaced [wrong] with [right]: from now on a reading with [right] beats one with [wrong]. */
    suspend fun learnCorrection(wrong: String, right: String, language: String)

    /**
     * The optional local AI rereads [page] and settles the [doubts] of [text]: doubtful word → the reading the writer
     * meant (the same word when it was right). Empty when the AI is off or unsure.
     */
    suspend fun review(page: String, text: String, doubts: Map<String, List<String>>, language: String): Map<String, String>
}

/** One line's text and the words worth checking (word as written → other readings, maybe none). */
data class Reading(val text: String, val doubts: Map<String, List<String>> = emptyMap())

@Singleton
internal class DictionaryCorrector @Inject constructor(
    @ApplicationContext private val context: Context,
    private val localAi: LocalAi,
) : TextCorrector {
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val lock = Mutex()
    private val dictionaries = HashMap<String, WordDictionary?>()
    private var personal: Set<String>? = null
    private var corrections: Map<String, String>? = null

    override suspend fun read(candidates: List<String>, language: String, context: String, useAi: Boolean): Reading? {
        val (dictionary, words, fixes) = lock.withLock { Triple(dictionary(language), personalWords(), corrections()) }
        val ranked = withContext(Dispatchers.Default) { CandidateChooser.rank(candidates, dictionary, words, fixes) }
        val best = ranked.firstOrNull() ?: return null
        val refined = if (useAi) localAi.refine(context, ranked, words, language) else null
        val text = refined ?: best
        val doubts = withContext(Dispatchers.Default) { CandidateChooser.doubts(text, ranked, dictionary, words) }
        Log.d(TAG, "read dictionary=${dictionary != null} personal=${words.size} best='$best' ai='$refined' doubts=$doubts")
        return Reading(text, doubts)
    }

    override suspend fun suggest(word: String, language: String): List<String> {
        val (dictionary, fixes) = lock.withLock { dictionary(language) to corrections() }
        val lower = word.lowercase()
        val similar = withContext(Dispatchers.Default) { dictionary?.neighbours(lower).orEmpty() }
        return (listOfNotNull(fixes[lower]) + similar).map { CandidateChooser.matchCase(it, word) }.distinct()
    }

    override suspend fun review(page: String, text: String, doubts: Map<String, List<String>>, language: String): Map<String, String> {
        val asked = doubts.filterValues { it.isNotEmpty() }.map { (word, alternatives) ->
            WordQuestion(word, snippet(text, word), listOf(word) + alternatives)
        }
        val picks = localAi.review(page, asked, language) ?: return emptyMap()
        return asked.zip(picks).mapNotNull { (question, pick) -> pick?.let { question.word to it } }.toMap()
    }

    /** A few words around the first [word] of [text], so the AI knows which one is meant. */
    private fun snippet(text: String, word: String): String {
        val words = Words.of(text)
        val at = words.indexOf(word).coerceAtLeast(0)
        return words.subList((at - SNIPPET_WORDS).coerceAtLeast(0), (at + SNIPPET_WORDS + 1).coerceAtMost(words.size)).joinToString(" ")
    }

    override suspend fun learnCorrection(wrong: String, right: String, language: String) {
        val key = wrong.lowercase()
        val value = right.lowercase()
        if (key == value || key.isBlank() || value.isBlank()) return
        lock.withLock {
            val updated = corrections() + (key to value)
            corrections = updated
            withContext(Dispatchers.IO) {
                prefs.edit { putStringSet(KEY_CORRECTIONS, updated.mapTo(HashSet()) { (w, r) -> "$w\t$r" }) }
            }
        }
        learn(listOf(right), language)
    }

    override suspend fun learn(words: Collection<String>, language: String) {
        val candidates = words.map { it.lowercase() }.filter { it.length >= MIN_WORD }.toSet()
        if (candidates.isEmpty()) return
        lock.withLock {
            val common = dictionary(language)
            val fresh = candidates.filterTo(HashSet()) { (common?.frequency(it) ?: 0L) < COMMON_WORD }
            val known = personalWords()
            if (known.containsAll(fresh)) return
            val updated = known + fresh
            personal = updated
            withContext(Dispatchers.IO) { prefs.edit { putStringSet(KEY_WORDS, updated) } }
            Log.d(TAG, "learned ${fresh - known}")
        }
    }

    private suspend fun dictionary(language: String): WordDictionary? = dictionaries.getOrPut(language) {
        withContext(Dispatchers.IO) {
            try {
                context.assets.open("dictionaries/$language.tsv").bufferedReader().useLines(WordDictionary::parse)
            } catch (_: FileNotFoundException) {
                null // no dictionary for this language yet: candidates keep the recognizer's order
            }
        }
    }

    private suspend fun corrections(): Map<String, String> = corrections ?: withContext(Dispatchers.IO) {
        prefs.getStringSet(KEY_CORRECTIONS, emptySet()).orEmpty()
            .mapNotNull { entry -> entry.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }
            .toMap()
    }.also { corrections = it }

    private suspend fun personalWords(): Set<String> = personal ?: withContext(Dispatchers.IO) {
        prefs.getStringSet(KEY_WORDS, emptySet()).orEmpty().toSet()
    }.also { personal = it }

    private companion object {
        const val PREFS = "personal_dictionary"
        const val KEY_WORDS = "words"
        const val KEY_CORRECTIONS = "corrections"
        const val SNIPPET_WORDS = 3
        const val MIN_WORD = 2
        const val COMMON_WORD = 5_000L
        const val TAG = "TrattoRecognition"
    }
}
