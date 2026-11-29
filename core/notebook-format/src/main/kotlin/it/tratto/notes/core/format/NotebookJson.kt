package it.tratto.notes.core.format

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A notebook's `notebook.json` (docs/SYNC.md): who it is, how it looks, its pages in order. */
@Serializable
data class NotebookMeta(
    val format: Int = FORMAT,
    /** UUID; missing in a notebook made by hand (Tratto gives it one). */
    val id: String? = null,
    val title: String,
    /** "#RRGGBB". */
    val cover: String = DEFAULT_COVER,
    val pages: List<PageEntry> = emptyList(),
    /** In Tratto's trash (it still syncs, so that it can be restored on any device). */
    val trashed: Boolean = false,
) {
    companion object {
        const val FORMAT = 1
        const val DEFAULT_COVER = "#2F3E5C"
    }
}

/** A page: its files are [file].svg and [file].md next to notebook.json. */
@Serializable
data class PageEntry(
    val id: String? = null,
    val file: String,
    val background: String = "LINED",
    val width: Float = 1000f,
    val height: Float = 1414f,
)

object NotebookJson {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true // files written by newer versions or by hand keep working
        encodeDefaults = true
    }

    fun encode(meta: NotebookMeta): String = json.encodeToString(NotebookMeta.serializer(), meta) + "\n"

    /** Null when the text is not a notebook.json Tratto can read. */
    fun decode(text: String): NotebookMeta? = runCatching { json.decodeFromString(NotebookMeta.serializer(), text) }
        .getOrNull()?.takeIf { it.format <= NotebookMeta.FORMAT }

    /** The stable file name of a page: "page-" and the first 8 hex digits of its id. */
    fun pageFile(pageId: String): String = "page-" + pageId.replace("-", "").take(PAGE_ID_CHARS)

    /** "#RRGGBB" ↔ opaque ARGB. */
    fun colorOf(hex: String): Int? = hex.removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.let { 0xFF000000.toInt() or it }

    fun hexOf(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)

    private const val PAGE_ID_CHARS = 8
}
