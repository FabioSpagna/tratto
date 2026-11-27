package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.export.PlacedWord
import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.feature.editor.written
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScribbleEraseTest {
    private val page = PageId.new()

    @Test
    fun coveredWordsGoWhole_othersStay() {
        val first = listOf(written(page, 100f, 120f, 200f), written(page, 124f, 160f, 200f)) // one word, two strokes
        val second = written(page, 220f, 300f, 200f)
        val below = written(page, 100f, 160f, 300f)
        val targets = ScribbleErase.targets(Bounds(110f, 205f, 150f, 228f), first + second + below, emptyMap())
        assertEquals(first.map { it.id }.toSet(), targets.strokes.map { it.id }.toSet())
    }

    @Test
    fun typedPiecesCoveredForTheMostPart_areTargets() {
        val box = TextBoxId.new()
        val pieces = mapOf(box to listOf(
            PlacedWord("riunione", 0, Bounds(100f, 100f, 180f, 120f), 0..7),
            PlacedWord("lunedì", 0, Bounds(190f, 100f, 250f, 120f), 9..14),
        ))
        val targets = ScribbleErase.targets(Bounds(95f, 102f, 175f, 118f), emptyList(), pieces)
        assertEquals(mapOf(box to listOf(0..7)), targets.pieces)
        assertTrue(ScribbleErase.targets(Bounds(400f, 102f, 450f, 118f), emptyList(), pieces).isEmpty)
    }
}
