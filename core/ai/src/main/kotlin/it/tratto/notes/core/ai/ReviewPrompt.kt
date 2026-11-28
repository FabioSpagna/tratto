package it.tratto.notes.core.ai

import java.text.Normalizer

/**
 * Rereading of a page: the AI sees everything written so far (the topic) and, for each doubtful word, picks one of
 * its options. It can only choose, never write: an answer that is not one of the options is ignored.
 */
object ReviewPrompt {

    fun build(page: String, questions: List<WordQuestion>, language: String): String {
        val it = language == "it"
        val user = buildString {
            append(if (it) "Pagina:\n" else "Page:\n").append(page.takeLast(MAX_PAGE_CHARS).trim()).append("\n\n")
            append(if (it) "Parole incerte:\n" else "Doubtful words:\n")
            questions.forEachIndexed { i, q ->
                append(i + 1).append(". «").append(q.snippet).append("» → ").append(q.options.joinToString(" | ")).append('\n')
            }
            append('\n').append(if (it) "Risposte:" else "Answers:")
        }
        return "<|turn>system\n${if (it) SYSTEM_IT else SYSTEM_EN}<turn|>\n<|turn>user\n$user<turn|>\n<|turn>model\n"
    }

    /** "1. casa" lines → the chosen option per question (null when missing or not one of the options). */
    fun parse(answer: String, questions: List<WordQuestion>): List<String?> {
        val picks = HashMap<Int, String>()
        answer.lineSequence().forEach { line ->
            val match = LINE.find(line.trim()) ?: return@forEach
            picks[match.groupValues[1].toInt() - 1] = match.groupValues[2].trim().trim('«', '»', '"', '.', ' ')
        }
        return questions.mapIndexed { i, q -> picks[i]?.let { pick -> q.options.firstOrNull { bare(it) == bare(pick) } } }
    }

    private fun bare(word: String) = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")

    private val LINE = Regex("^(\\d+)[.)]\\s*(.+)$")
    private val MARKS = Regex("\\p{Mn}+")
    private const val MAX_PAGE_CHARS = 1_200

    private const val SYSTEM_IT = "Sei il correttore di un'app di appunti scritti a mano. Ricevi il testo di una " +
        "pagina riconosciuto dalla scrittura a mano e un elenco di parole incerte, ognuna con il pezzo di frase in " +
        "cui compare e le sue possibili letture. Rileggi la pagina, capisci l'argomento e cosa voleva scrivere " +
        "l'autore, e per ogni parola scegli la lettura giusta. Rispondi solo con una riga per parola, nel formato " +
        "«1. parola», usando esattamente una delle letture proposte. Se la prima lettura è giusta, scegli quella."

    private const val SYSTEM_EN = "You are the proofreader of a handwritten notes app. You receive the text of a " +
        "page recognized from handwriting and a list of doubtful words, each with the bit of sentence it appears in " +
        "and its possible readings. Reread the page, understand the topic and what the writer meant, and for each " +
        "word choose the right reading. Answer only with one line per word, as \"1. word\", using exactly one of the " +
        "proposed readings. If the first reading is right, choose it."
}
