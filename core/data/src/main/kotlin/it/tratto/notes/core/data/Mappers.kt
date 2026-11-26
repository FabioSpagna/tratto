package it.tratto.notes.core.data

import it.tratto.notes.core.database.NotebookWithPageCount
import it.tratto.notes.core.database.PageEntity
import it.tratto.notes.core.database.StrokeEntity
import it.tratto.notes.core.database.TextBoxEntity
import it.tratto.notes.core.inkcodec.StrokeCodec
import it.tratto.notes.core.model.HybridClock
import it.tratto.notes.core.model.Notebook
import it.tratto.notes.core.model.NotebookId
import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageBackground
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.model.ToolType
import java.util.UUID

internal fun NotebookWithPageCount.toModel() = Notebook(
    id = NotebookId(UUID.fromString(notebook.id)),
    title = notebook.title,
    coverArgb = notebook.coverArgb,
    createdAtMillis = notebook.createdAt,
    updatedAtMillis = HybridClock.millisOf(notebook.updatedAt),
    deletedAtMillis = notebook.deletedAt?.let(HybridClock::millisOf),
    pageCount = pageCount,
)

internal fun PageEntity.toModel() = Page(
    id = PageId(UUID.fromString(id)),
    background = PageBackground.entries.firstOrNull { it.name == background } ?: PageBackground.BLANK,
    width = width,
    height = height,
)

/** Decodes the samples (CPU work: call off the main thread). */
internal fun StrokeEntity.toModel() = Stroke(
    id = StrokeId(UUID.fromString(id)),
    pageId = PageId(UUID.fromString(pageId)),
    tool = ToolType.entries.firstOrNull { it.name == tool } ?: ToolType.BALLPOINT,
    colorArgb = colorArgb,
    size = size,
    points = StrokeCodec.decode(points),
    createdAtMillis = createdAt,
    z = z,
)

internal fun Stroke.toEntity(hlc: Long): StrokeEntity {
    val bounds = points.bounds()
    return StrokeEntity(
        id = id.value.toString(),
        pageId = pageId.value.toString(),
        tool = tool.name,
        colorArgb = colorArgb,
        size = size,
        z = z,
        minX = bounds.minX,
        minY = bounds.minY,
        maxX = bounds.maxX,
        maxY = bounds.maxY,
        points = StrokeCodec.encode(points),
        createdAt = createdAtMillis,
        updatedAt = hlc,
    )
}

internal fun TextBoxEntity.toModel() = TextBox(
    id = TextBoxId(UUID.fromString(id)),
    pageId = PageId(UUID.fromString(pageId)),
    x = x,
    y = y,
    width = width,
    text = text,
    fontSize = fontSize,
    doubts = decodeDoubts(doubts),
    sourceStrokeIds = sourceStrokes.split(',').filter { it.isNotEmpty() }.map { StrokeId(UUID.fromString(it)) },
)

internal fun TextBox.toEntity(hlc: Long) = TextBoxEntity(
    id = id.value.toString(),
    pageId = pageId.value.toString(),
    x = x,
    y = y,
    width = width,
    text = text,
    fontSize = fontSize,
    updatedAt = hlc,
    doubts = encodeDoubts(doubts),
    sourceStrokes = sourceStrokeIds.joinToString(",") { it.value.toString() },
)

/** "word<TAB>alt1<TAB>alt2" per line; words never contain tabs or line breaks. */
internal fun encodeDoubts(doubts: Map<String, List<String>>): String =
    doubts.entries.joinToString("\n") { (word, alternatives) -> (listOf(word) + alternatives).joinToString("\t") }

internal fun decodeDoubts(encoded: String): Map<String, List<String>> =
    encoded.lineSequence().filter { it.isNotEmpty() }.associate { line ->
        val parts = line.split('\t')
        parts.first() to parts.drop(1)
    }
