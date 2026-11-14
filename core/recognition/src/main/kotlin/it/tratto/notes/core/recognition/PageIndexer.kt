package it.tratto.notes.core.recognition

import it.tratto.notes.core.data.ApplicationScope
import it.tratto.notes.core.data.RecognitionIndexRepository
import it.tratto.notes.core.inkcodec.SelectionGeometry
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.RecognizedSegment
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.ToolType
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Schedules background indexing of a page after it changes. */
interface IndexScheduler {
    fun schedule(pageId: PageId, strokes: List<Stroke>, delayMillis: Long = 4_000L)
}

/**
 * Background indexing for search: a page is recognized line by line a few seconds after its last change, only if the
 * language model is ready and the content changed since the last indexing. Runs on the application scope.
 */
@Singleton
class PageIndexer @Inject constructor(
    private val recognizer: HandwritingRecognizer,
    private val index: RecognitionIndexRepository,
    @ApplicationScope private val scope: CoroutineScope,
) : IndexScheduler {
    private val pending = HashMap<PageId, Job>()

    /** (Re)schedules indexing of [pageId] with its current [strokes]. */
    @Synchronized
    override fun schedule(pageId: PageId, strokes: List<Stroke>, delayMillis: Long) {
        pending.remove(pageId)?.cancel()
        pending[pageId] = scope.launch {
            delay(delayMillis)
            indexNow(pageId, strokes)
        }
    }

    suspend fun indexNow(pageId: PageId, strokes: List<Stroke>) {
        recognizer.checkModel()
        if (recognizer.modelState.value != ModelState.Ready) return
        val writing = strokes.filter { it.tool != ToolType.HIGHLIGHTER }
        val hash = contentHash(writing)
        if (index.indexedHash(pageId, recognizer.language) == hash) return
        var previous = ""
        val segments = SelectionGeometry.groupIntoLines(writing).mapNotNull { line ->
            recognizer.recognize(line, preContext = previous)?.let { text ->
                previous = text
                RecognizedSegment(pageId, SelectionGeometry.boundsOf(line), text)
            }
        }
        index.replace(pageId, hash, recognizer.language, segments)
    }

    private fun contentHash(strokes: List<Stroke>): Int = strokes.map { it.id.value }.sorted().hashCode()
}
