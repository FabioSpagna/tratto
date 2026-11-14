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

    @Query("UPDATE text_boxes SET deleted_at = :hlc, updated_at = :hlc WHERE id = :id")
    suspend fun markDeleted(id: String, hlc: Long)
}

/** A search hit: the matching line and where it is. */
data class SegmentHit(
    @Embedded val segment: RecognizedSegmentEntity,
    @ColumnInfo(name = "notebook_id") val notebookId: String,
    @ColumnInfo(name = "notebook_title") val notebookTitle: String,
)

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
        """SELECT s.*, p.notebook_id AS notebook_id, n.title AS notebook_title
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
