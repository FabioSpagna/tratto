package it.tratto.notes.core.ai

import java.text.Normalizer

/** The one model the app offers, pinned to an exact upstream revision and file fingerprint. */
object PinnedModel {
    const val NAME = "Gemma 4 E2B (Q4_0)"
    const val FILE = "gemma-4-E2B-it-Q4_0.gguf"
    const val URL = "https://huggingface.co/ggml-org/gemma-4-E2B-it-GGUF/resolve/" +
        "2a8538c2e2d4687953a86c422c7c623cfd022880/gemma-4-E2B-it-Q4_0.gguf"
    const val SHA256 = "8e30dff3ac4c8434c49a7036fa15564bdbb6044e42bf04550bf1a096ad7e6a52"
    const val SIZE_BYTES = 2_841_481_184L
    const val LICENSE = "Apache 2.0 (Google Gemma 4)"
}

/**
 * Prompt for one handwritten line in Gemma 4's turn format (written by hand: no chat template, so no "thinking").
 * Wording tested on the reference tablet (10/12 lines exact, both "do not change" traps passed).
 */
object SentencePrompt {

    fun build(context: String, candidates: List<String>, personal: Collection<String>, language: String): String {
        val system = (if (language == "it") SYSTEM_IT else SYSTEM_EN)
            .replace("PERSONAL", personal.joinToString(", ").ifEmpty { if (language == "it") "(nessuna)" else "(none)" })
        val user = buildString {
            append(if (language == "it") "Contesto: " else "Context: ")
            append(context.ifBlank { if (language == "it") "(nessuno)" else "(none)" }).append('\n')
            append(if (language == "it") "Letture:\n" else "Readings:\n")
            candidates.forEachIndexed { i, c -> append(i + 1).append(". ").append(c).append('\n') }
            append('\n').append(if (language == "it") "Riga corretta:" else "Corrected line:")
        }
        return "<|turn>system\n$system<turn|>\n<|turn>user\n$user<turn|>\n<|turn>model\n"
    }

    private const val SYSTEM_IT = "Sei il correttore di un'app di appunti scritti a mano. Ricevi il testo scritto " +
        "prima (contesto) e le letture alternative di UNA riga proposte dal riconoscitore di scrittura, dalla più " +
        "probabile alla meno probabile. Rispondi solo con la riga corretta, nella lingua originale. Scegli e combina " +
        "le letture: correggi lettere scambiate, accenti mancanti, articoli e preposizioni sbagliati. Non aggiungere " +
        "parole, non togliere informazioni, non riformulare, non tradurre, non aggiungere punteggiatura finale. Se la " +
        "prima lettura è già corretta, ripetila uguale. Usa queste parole personali quando una lettura ci somiglia: PERSONAL"

    private const val SYSTEM_EN = "You are the proofreader of a handwritten notes app. You receive the text written " +
        "before (context) and the alternative readings of ONE line proposed by the handwriting recognizer, from most " +
        "to least likely. Answer only with the corrected line, in its original language. Choose and combine the " +
        "readings: fix swapped letters, missing accents, wrong articles and prepositions. Do not add words, do not " +
        "remove information, do not rephrase, do not translate, do not add final punctuation. If the first reading " +
        "is already correct, repeat it unchanged. Use these personal words when a reading resembles them: PERSONAL"
}

/**
 * Accepts the AI's answer only when it stays close to what was written: same number of words (±1) and every word
 * found, up to one letter, in some reading or among the personal words. Otherwise the dictionary result is kept,
 * so the AI can fix a line but never invent one.
 */
object AnswerGuard {

    fun accept(answer: String?, candidates: List<String>, personal: Collection<String>): String? {
        val line = answer?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() } ?: return null
        val cleaned = line.replace(NUMBERING, "").trim().removePrefix("\"").removeSuffix("\"").trim()
            .let { if (candidates.none { c -> c.trimEnd().endsWith(".") }) it.removeSuffix(".") else it }
        val words = words(cleaned)
        if (words.isEmpty()) return null
        val reference = words(candidates.firstOrNull().orEmpty()).size
        if (kotlin.math.abs(words.size - reference) > 1) return null
        val known = candidates.flatMap(::words).map(::bare).toSet() + personal.map { bare(it) }
        val allClose = words.all { w -> bare(w).let { b -> b in known || known.any { k -> nearlyEqual(b, k) } } }
        return cleaned.takeIf { allClose }
    }

    private fun words(text: String) = WORD.findAll(text).map { it.value }.toList()

    private fun bare(word: String) = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")

    /** Equal up to one substitution, insertion or deletion. */
    private fun nearlyEqual(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        var j = 0
        var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++; continue }
            if (++edits > 1) return false
            when {
                a.length > b.length -> i++
                a.length < b.length -> j++
                else -> { i++; j++ }
            }
        }
        return edits + (a.length - i) + (b.length - j) <= 1
    }

    private val WORD = Regex("[\\p{L}\\p{N}']+")
    private val MARKS = Regex("\\p{Mn}+")
    private val NUMBERING = Regex("^\\d+\\.\\s*")
}
