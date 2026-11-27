package it.tratto.notes.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Sync-ready schema (docs/SYNC.md): UUID v7 text ids, HLC `updatedAt`, `deletedAt` tombstones, strokes immutable
 * (insert + soft delete only), every write mirrored in `change_log` in the same transaction.
 */

@Entity(tableName = "notebooks")
data class NotebookEntity(
    @PrimaryKey val id: String,
    val title: String,
    @ColumnInfo(name = "cover_argb") val coverArgb: Int,
    @ColumnInfo(name = "sort_order") val sortOrder: Double,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
)

@Entity(
    tableName = "pages",
    foreignKeys = [ForeignKey(NotebookEntity::class, ["id"], ["notebook_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("notebook_id")],
)
data class PageEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "notebook_id") val notebookId: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Double,
    val background: String,
    val width: Float,
    val height: Float,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
)

@Entity(
    tableName = "strokes",
    foreignKeys = [ForeignKey(PageEntity::class, ["id"], ["page_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("page_id")],
)
data class StrokeEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "page_id") val pageId: String,
    val tool: String,
    @ColumnInfo(name = "color_argb") val colorArgb: Int,
    val size: Float,
    val z: Double,
    @ColumnInfo(name = "min_x") val minX: Float,
    @ColumnInfo(name = "min_y") val minY: Float,
    @ColumnInfo(name = "max_x") val maxX: Float,
    @ColumnInfo(name = "max_y") val maxY: Float,
    /** Samples encoded with `StrokeCodec` (core:ink-codec). */
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val points: ByteArray,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
) {
    override fun equals(other: Any?) = other is StrokeEntity && id == other.id && updatedAt == other.updatedAt
    override fun hashCode() = id.hashCode()
}

/** Outbox for sync: one row per changed entity, written in the same transaction as the change. */
@Entity(tableName = "change_log")
data class ChangeLogEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val entity: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    val hlc: Long,
)

@Entity(tableName = "meta")
data class MetaEntity(@PrimaryKey val key: String, val value: String)

@Entity(
    tableName = "text_boxes",
    foreignKeys = [ForeignKey(PageEntity::class, ["id"], ["page_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("page_id")],
)
data class TextBoxEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "page_id") val pageId: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val text: String,
    @ColumnInfo(name = "font_size") val fontSize: Float,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    /** Doubtful words and their other readings, one per line: "word<TAB>alt1<TAB>alt2" (v3). */
    @ColumnInfo(defaultValue = "") val doubts: String = "",
    /** Ids of the strokes the text was converted from, comma-separated (v3). */
    @ColumnInfo(name = "source_strokes", defaultValue = "") val sourceStrokes: String = "",
)

/** Recognized text per handwritten line (derived data: rebuilt by the indexer, never synced). */
@Entity(
    tableName = "recognized_segments",
    foreignKeys = [ForeignKey(PageEntity::class, ["id"], ["page_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("page_id")],
)
data class RecognizedSegmentEntity(
    @PrimaryKey(autoGenerate = true) val rowid: Long = 0,
    @ColumnInfo(name = "page_id") val pageId: String,
    @ColumnInfo(name = "min_x") val minX: Float,
    @ColumnInfo(name = "min_y") val minY: Float,
    @ColumnInfo(name = "max_x") val maxX: Float,
    @ColumnInfo(name = "max_y") val maxY: Float,
    val text: String,
    val language: String,
)

/** Full-text index over recognized segments (search, phase 4). */
@androidx.room.Fts4(contentEntity = RecognizedSegmentEntity::class)
@Entity(tableName = "segments_fts")
data class SegmentFtsEntity(val text: String)

/** Which pages have been indexed, and for which content version (hash of their stroke ids). */
@Entity(tableName = "page_index_state")
data class PageIndexStateEntity(
    @PrimaryKey @ColumnInfo(name = "page_id") val pageId: String,
    @ColumnInfo(name = "content_hash") val contentHash: Int,
    val language: String,
)

/** A notebook row with the number of pages not in the trash. */
data class NotebookWithPageCount(
    @androidx.room.Embedded val notebook: NotebookEntity,
    @ColumnInfo(name = "page_count") val pageCount: Int,
    /** Last change to anything in the notebook (HLC). */
    @ColumnInfo(name = "last_edit") val lastEdit: Long,
)
