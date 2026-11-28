package it.tratto.notes.core.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

@Dao
interface TextBoxDao {
    @Query(
        """SELECT t.* FROM text_boxes t JOIN pages p ON p.id = t.page_id
           WHERE p.notebook_id = :notebookId AND t.deleted_at IS NULL""",
    )
    suspend fun textBoxesOfNotebook(notebookId: String): List<TextBoxEntity>

    @Upsert
    suspend fun upsert(textBox: TextBoxEntity)

    /** Typed text containing [needle] (already LIKE-escaped with '\'), in pages and notebooks not in the trash. */
    @Query(
        """SELECT t.*, p.notebook_id AS notebook_id, n.title AS notebook_title, $PAGE_INDEX AS page_index
           FROM text_boxes t JOIN pages p ON p.id = t.page_id JOIN notebooks n ON n.id = p.notebook_id
           WHERE t.deleted_at IS NULL AND p.deleted_at IS NULL AND n.deleted_at IS NULL
             AND t.text LIKE '%' || :needle || '%' ESCAPE '\'
           ORDER BY n.sort_order, p.sort_order, t.y
           LIMIT 200""",
    )
    suspend fun search(needle: String): List<TextBoxHit>

    @Query("UPDATE text_boxes SET deleted_at = :hlc, updated_at = :hlc WHERE id = :id")
    suspend fun markDeleted(id: String, hlc: Long)

    @Query("SELECT * FROM text_boxes WHERE id = :id")
    suspend fun get(id: String): TextBoxEntity?

    /** Every text box, deleted ones included (sync). */
    @Query("SELECT * FROM text_boxes")
    suspend fun all(): List<TextBoxEntity>
}

/** A search hit: the matching line and where it is (page_index = position of the page in its notebook). */
data class SegmentHit(
    @Embedded val segment: RecognizedSegmentEntity,
    @ColumnInfo(name = "notebook_id") val notebookId: String,
    @ColumnInfo(name = "notebook_title") val notebookTitle: String,
    @ColumnInfo(name = "page_index") val pageIndex: Int,
)

data class TextBoxHit(
    @Embedded val textBox: TextBoxEntity,
    @ColumnInfo(name = "notebook_id") val notebookId: String,
    @ColumnInfo(name = "notebook_title") val notebookTitle: String,
    @ColumnInfo(name = "page_index") val pageIndex: Int,
)

private const val PAGE_INDEX =
    "(SELECT COUNT(*) FROM pages p2 WHERE p2.notebook_id = p.notebook_id AND p2.deleted_at IS NULL AND p2.sort_order < p.sort_order)"

@Dao
abstract class RecognitionDao {
    @Query("SELECT * FROM page_index_state WHERE page_id = :pageId")
    abstract suspend fun indexState(pageId: String): PageIndexStateEntity?

    @Query("DELETE FROM recognized_segments WHERE page_id = :pageId")
    protected abstract suspend fun deleteSegments(pageId: String)

    @Insert
    protected abstract suspend fun insertSegments(segments: List<RecognizedSegmentEntity>)

    @Upsert
    protected abstract suspend fun upsertState(state: PageIndexStateEntity)

    /** Replaces the recognized lines of a page and records which content they belong to. */
    @Transaction
    open suspend fun replacePage(state: PageIndexStateEntity, segments: List<RecognizedSegmentEntity>) {
        deleteSegments(state.pageId)
        insertSegments(segments)
        upsertState(state)
    }

    /** Full-text search ([query] uses FTS4 MATCH syntax) over pages and notebooks not in the trash. */
    @Query(
        """SELECT s.*, p.notebook_id AS notebook_id, n.title AS notebook_title, $PAGE_INDEX AS page_index
           FROM segments_fts f
           JOIN recognized_segments s ON s.rowid = f.rowid
           JOIN pages p ON p.id = s.page_id
           JOIN notebooks n ON n.id = p.notebook_id
           WHERE segments_fts MATCH :query AND p.deleted_at IS NULL AND n.deleted_at IS NULL
           ORDER BY n.sort_order, p.sort_order, s.min_y
           LIMIT 200""",
    )
    abstract suspend fun search(query: String): List<SegmentHit>

    @Query("SELECT * FROM recognized_segments WHERE page_id = :pageId ORDER BY min_y")
    abstract suspend fun segmentsOf(pageId: String): List<RecognizedSegmentEntity>
}
