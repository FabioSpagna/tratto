package it.tratto.notes.core.recognition

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileNotFoundException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Turns the recognizer's candidates into the final text, offline: a word-frequency dictionary per language
 * (bundled, `assets/dictionaries/<language>.tsv`) and the user's personal words. A local AI that reads the whole
 * sentence can come on top later (docs/ROADMAP.md).
 */
interface TextCorrector {
    /** The most plausible candidate, corrected; null when all are blank. */
    suspend fun choose(candidates: List<String>, language: String): String?

    /** Uncommon words the user typed or corrected (names, terms) become personal words, preferred from now on. */
    suspend fun learn(words: Collection<String>, language: String)
}

@Singleton
internal class DictionaryCorrector @Inject constructor(@ApplicationContext private val context: Context) : TextCorrector {
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val lock = Mutex()
    private val dictionaries = HashMap<String, WordDictionary?>()
    private var personal: Set<String>? = null

    override suspend fun choose(candidates: List<String>, language: String): String? {
        val (dictionary, words) = lock.withLock { dictionary(language) to personalWords() }
        return withContext(Dispatchers.Default) { CandidateChooser.choose(candidates, dictionary, words) }
            .also { Log.d(TAG, "choose dictionary=${dictionary != null} personal=${words.size} -> '$it'") }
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

    private suspend fun personalWords(): Set<String> = personal ?: withContext(Dispatchers.IO) {
        prefs.getStringSet(KEY_WORDS, emptySet()).orEmpty().toSet()
    }.also { personal = it }

    private companion object {
        const val PREFS = "personal_dictionary"
        const val KEY_WORDS = "words"
        const val MIN_WORD = 2
        const val COMMON_WORD = 5_000L
        const val TAG = "TrattoRecognition"
    }
}
