package it.tratto.notes.core.data

import it.tratto.notes.core.database.PageIndexStateEntity
import it.tratto.notes.core.database.RecognitionDao
import it.tratto.notes.core.database.RecognizedSegmentEntity
import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.NotebookId
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.RecognizedSegment
import java.util.UUID
import javax.inject.Inject

/** A matching handwritten line: which notebook and page, and where on the page. */
data class SearchResult(
    val notebookId: NotebookId,
    val notebookTitle: String,
    val segment: RecognizedSegment,
)

/** Recognized text of pages (derived data rebuilt by the indexer) and full-text search over it. */
interface RecognitionIndexRepository {
    /** Hash of the content last indexed for [pageId] in [language], or null if never indexed. */
    suspend fun indexedHash(pageId: PageId, language: String): Int?
    suspend fun replace(pageId: PageId, contentHash: Int, language: String, segments: List<RecognizedSegment>)
    suspend fun segmentsOf(pageId: PageId): List<RecognizedSegment>

    /** Words are matched by prefix and all must appear in the same line; case and accents are ignored by FTS. */
    suspend fun search(text: String): List<SearchResult>
}

internal class OfflineRecognitionIndexRepository @Inject constructor(
    private val dao: RecognitionDao,
) : RecognitionIndexRepository {

    override suspend fun indexedHash(pageId: PageId, language: String): Int? =
        dao.indexState(pageId.key)?.takeIf { it.language == language }?.contentHash

    override suspend fun replace(pageId: PageId, contentHash: Int, language: String, segments: List<RecognizedSegment>) =
        dao.replacePage(
            PageIndexStateEntity(pageId.key, contentHash, language),
            segments.map {
                RecognizedSegmentEntity(
                    pageId = pageId.key,
                    minX = it.bounds.minX, minY = it.bounds.minY, maxX = it.bounds.maxX, maxY = it.bounds.maxY,
                    text = it.text,
                    language = language,
                )
            },
        )

    override suspend fun segmentsOf(pageId: PageId): List<RecognizedSegment> = dao.segmentsOf(pageId.key).map { it.toModel() }

    override suspend fun search(text: String): List<SearchResult> {
        val query = ftsQuery(text) ?: return emptyList()
        return dao.search(query).map { hit ->
            SearchResult(NotebookId(UUID.fromString(hit.notebookId)), hit.notebookTitle, hit.segment.toModel())
        }
    }

    private fun RecognizedSegmentEntity.toModel() =
        RecognizedSegment(PageId(UUID.fromString(pageId)), Bounds(minX, minY, maxX, maxY), text)

    companion object {
        /** Turns user text into a safe FTS4 query: each word quoted, with a prefix wildcard. */
        fun ftsQuery(text: String): String? {
            val words = text.split(Regex("\\s+")).map { it.replace(Regex("[^\\p{L}\\p{N}]"), "") }.filter { it.isNotEmpty() }
            return if (words.isEmpty()) null else words.joinToString(" ") { "\"$it\"*" }
        }
    }
}
