package it.tratto.notes.core.model

/** A notebook page in page units. Pages are A4 portrait: 1000 units ≈ 210 mm, so 1 unit ≈ 0.21 mm. */
data class Page(
    val id: PageId,
    val background: PageBackground = PageBackground.BLANK,
    val width: Float = A4_WIDTH,
    val height: Float = A4_HEIGHT,
) {
    companion object {
        const val A4_WIDTH = 1000f
        const val A4_HEIGHT = 1414f

        /** Page units per millimetre on an A4 page. */
        const val UNITS_PER_MM = A4_WIDTH / 210f
    }
}

/** Paper pattern, drawn with hairlines under the ink (docs/DESIGN.md → Sfondi pagina). */
enum class PageBackground { BLANK, LINED, GRID, DOTTED }

/** A notebook in the library. [coverArgb] is one of the cover colors; [deletedAtMillis] != null means in the trash. */
data class Notebook(
    val id: NotebookId,
    val title: String,
    val coverArgb: Int,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val deletedAtMillis: Long? = null,
    val pageCount: Int = 0,
)
