package it.tratto.notes.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * When anything in a notebook last changed (HLC): the notebook itself, its pages, strokes or typed text. Not a
 * column: computed, so writing never touches the notebook row (it would look like a title change to sync).
 */
private const val LAST_EDIT = """MAX(n.updated_at,
    COALESCE((SELECT MAX(p.updated_at) FROM pages p WHERE p.notebook_id = n.id), 0),
    COALESCE((SELECT MAX(s.updated_at) FROM strokes s JOIN pages p ON p.id = s.page_id WHERE p.notebook_id = n.id), 0),
    COALESCE((SELECT MAX(t.updated_at) FROM text_boxes t JOIN pages p ON p.id = t.page_id WHERE p.notebook_id = n.id), 0))"""

@Dao
interface NotebookDao {
    @Query(
        """SELECT n.*, (SELECT COUNT(*) FROM pages p WHERE p.notebook_id = n.id AND p.deleted_at IS NULL) AS page_count,
           $LAST_EDIT AS last_edit
           FROM notebooks n WHERE n.deleted_at IS NULL ORDER BY n.sort_order""",
    )
    fun observeActive(): Flow<List<NotebookWithPageCount>>

    @Query(
        """SELECT n.*, (SELECT COUNT(*) FROM pages p WHERE p.notebook_id = n.id AND p.deleted_at IS NULL) AS page_count,
           $LAST_EDIT AS last_edit
           FROM notebooks n WHERE n.deleted_at IS NOT NULL ORDER BY n.deleted_at DESC""",
    )
    fun observeTrashed(): Flow<List<NotebookWithPageCount>>

    @Query("SELECT * FROM notebooks WHERE id = :id")
    suspend fun get(id: String): NotebookEntity?

    @Query("SELECT * FROM notebooks WHERE id = :id")
    fun observe(id: String): Flow<NotebookEntity?>

    @Query("SELECT * FROM notebooks WHERE deleted_at IS NULL ORDER BY sort_order")
    suspend fun active(): List<NotebookEntity>

    @Query("SELECT MAX(sort_order) FROM notebooks")
    suspend fun maxSortOrder(): Double?

    @Upsert
    suspend fun upsert(notebook: NotebookEntity)

    @Query("DELETE FROM notebooks WHERE id = :id")
    suspend fun deleteForever(id: String)

    @Query("SELECT id FROM notebooks WHERE deleted_at IS NOT NULL")
    suspend fun trashedIds(): List<String>

    /** Every notebook, deleted ones included (sync). */
    @Query("SELECT * FROM notebooks")
    suspend fun all(): List<NotebookEntity>
}

@Dao
interface PageDao {
    @Query("SELECT * FROM pages WHERE notebook_id = :notebookId AND deleted_at IS NULL ORDER BY sort_order")
    suspend fun pagesOf(notebookId: String): List<PageEntity>

    @Query("SELECT * FROM pages WHERE id = :id")
    suspend fun get(id: String): PageEntity?

    @Upsert
    suspend fun upsert(page: PageEntity)

    /** Every page, deleted ones included (sync). */
    @Query("SELECT * FROM pages")
    suspend fun all(): List<PageEntity>
}

@Dao
interface StrokeDao {
    @Query(
        """SELECT s.* FROM strokes s JOIN pages p ON p.id = s.page_id
           WHERE p.notebook_id = :notebookId AND s.deleted_at IS NULL AND p.deleted_at IS NULL
           ORDER BY s.page_id, s.z""",
    )
    suspend fun strokesOfNotebook(notebookId: String): List<StrokeEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(strokes: List<StrokeEntity>)

    @Query("UPDATE strokes SET deleted_at = :hlc, updated_at = :hlc WHERE id IN (:ids)")
    suspend fun markDeleted(ids: List<String>, hlc: Long)

    @Query("UPDATE strokes SET deleted_at = NULL, updated_at = :hlc WHERE id IN (:ids)")
    suspend fun restore(ids: List<String>, hlc: Long)

    /** Strokes by id, deleted ones included (handwriting brought back after a conversion). */
    @Query("SELECT * FROM strokes WHERE id IN (:ids) ORDER BY z")
    suspend fun strokesByIds(ids: List<String>): List<StrokeEntity>

    @Query("SELECT id FROM strokes WHERE id IN (:ids)")
    suspend fun existingIds(ids: List<String>): List<String>

    @Query("SELECT * FROM strokes WHERE id = :id")
    suspend fun get(id: String): StrokeEntity?

    /** Every stroke, deleted ones included (first sync of a library). */
    @Query("SELECT * FROM strokes")
    suspend fun all(): List<StrokeEntity>

    /** Sync only: a stroke as another device has it (strokes are never edited here, only inserted or deleted). */
    @Upsert
    suspend fun upsert(stroke: StrokeEntity)
}

@Dao
interface ChangeLogDao {
    @Insert
    suspend fun insert(changes: List<ChangeLogEntity>)

    @Query("SELECT * FROM change_log WHERE seq > :after ORDER BY seq")
    suspend fun since(after: Long): List<ChangeLogEntity>

    @Query("SELECT MAX(seq) FROM change_log")
    suspend fun maxSeq(): Long?
}

@Dao
interface MetaDao {
    @Query("SELECT value FROM meta WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Upsert
    suspend fun put(meta: MetaEntity)
}
