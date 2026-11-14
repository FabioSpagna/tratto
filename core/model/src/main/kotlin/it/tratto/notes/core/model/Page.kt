package it.tratto.notes.core.model

/** A notebook page in page units. Pages are A4 portrait: 1000 units ≈ 210 mm, so 1 unit ≈ 0.21 mm. */
data class Page(
    val id: PageId,
    val width: Float = A4_WIDTH,
    val height: Float = A4_HEIGHT,
) {
    companion object {
        const val A4_WIDTH = 1000f
        const val A4_HEIGHT = 1414f
    }
}
