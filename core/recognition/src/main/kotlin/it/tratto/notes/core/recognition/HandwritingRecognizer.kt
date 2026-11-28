package it.tratto.notes.core.recognition

import it.tratto.notes.core.model.Stroke
import kotlinx.coroutines.flow.StateFlow

/** Language model availability (docs/VOICE-NOTES.md style: downloaded only after user confirmation). */
sealed interface ModelState {
    data object Unknown : ModelState
    data object Absent : ModelState
    data object Downloading : ModelState
    data object Ready : ModelState
    data class Failed(val reason: Reason) : ModelState

    enum class Reason { NO_NETWORK, UNSUPPORTED_LANGUAGE, OTHER }
}

/**
 * Handwriting recognition used by features. The implementation (ML Kit) is replaceable: features depend only on
 * this interface (decision log: ML Kit accepted, isolated).
 */
interface HandwritingRecognizer {
    /** Language tag in use (BCP 47, e.g. "it"). */
    val language: String

    val modelState: StateFlow<ModelState>

    /** Refreshes [modelState] from the model store. */
    suspend fun checkModel()

    /** Downloads the model for [language]. Call only after the user confirmed. */
    suspend fun downloadModel()

    /**
     * Recognizes [strokes] (page coordinates) as one block of text; [preContext] is the text written just before
     * (improves accuracy). Returns null if the model is not ready or nothing was recognized. Never on the main thread.
     */
    suspend fun recognize(strokes: List<Stroke>, preContext: String = ""): String?

    /** All the recognizer's readings of [strokes], most likely first (for choosing with a dictionary). */
    suspend fun candidates(strokes: List<Stroke>, preContext: String = ""): List<String> =
        listOfNotNull(recognize(strokes, preContext))
}
