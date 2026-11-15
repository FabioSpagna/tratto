package it.tratto.notes.core.recognition

import android.content.Context
import android.util.Log
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Corrects recognized text locally. Phase 3: the system spell checker (standard Android API, offline, the user's
 * keyboard dictionaries). Phase 7 may add an optional local language model for grammar.
 */
interface TextCorrector {
    /** Returns [text] with words that look like typos replaced by the first suggestion; unchanged on any failure. */
    suspend fun correct(text: String, language: String): String
}

internal class SystemSpellCorrector @Inject constructor(@ApplicationContext private val context: Context) : TextCorrector {

    override suspend fun correct(text: String, language: String): String {
        if (text.isBlank()) return text
        // Sessions need a Looper; callbacks arrive on the main thread and the work is light.
        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(TIMEOUT_MS) {
                val corrected = ArrayList<String>()
                for (line in text.lines()) corrected += correctLine(line, language)
                corrected.joinToString("\n")
            } ?: text
        }
    }

    private suspend fun correctLine(line: String, language: String): String {
        if (line.isBlank()) return line
        val manager = context.getSystemService(TextServicesManager::class.java) ?: return line
        return suspendCancellableCoroutine { cont ->
            var session: SpellCheckerSession? = null
            val listener = object : SpellCheckerSession.SpellCheckerSessionListener {
                override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) = Unit

                override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
                    val corrected = results?.firstOrNull()?.let { apply(line, it) } ?: line
                    session?.close()
                    if (cont.isActive) cont.resume(corrected)
                }
            }
            session = manager.newSpellCheckerSession(null, Locale.forLanguageTag(language), listener, false)
            if (session == null) {
                cont.resume(line)
            } else {
                session.getSentenceSuggestions(arrayOf(TextInfo(line)), SUGGESTIONS)
                cont.invokeOnCancellation { session.close() }
            }
        }
    }

    /** Replaces, from the end so offsets stay valid, each word flagged as a likely typo with its first suggestion. */
    private fun apply(line: String, info: SentenceSuggestionsInfo): String {
        val builder = StringBuilder(line)
        for (i in info.suggestionsCount - 1 downTo 0) {
            val suggestions = info.getSuggestionsInfoAt(i)
            val typo = suggestions.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO != 0
            if (!typo || suggestions.suggestionsCount == 0) continue
            val start = info.getOffsetAt(i)
            val end = start + info.getLengthAt(i)
            if (start < 0 || end > builder.length) continue
            Log.d(TAG, "spell '${builder.substring(start, end)}' -> '${suggestions.getSuggestionAt(0)}'")
            builder.replace(start, end, suggestions.getSuggestionAt(0))
        }
        return builder.toString()
    }

    private companion object {
        const val SUGGESTIONS = 3
        const val TIMEOUT_MS = 3_000L
        const val TAG = "TrattoRecognition"
    }
}
