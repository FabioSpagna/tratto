package it.tratto.notes.core.data

import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import org.junit.Assert.assertEquals
import org.junit.Test

class TextBoxMappingTest {
    @Test
    fun doubtsAndSourceStrokesSurviveTheDatabase() {
        val box = TextBox(
            TextBoxId.new(), PageId.new(), 1f, 2f, 300f, "la cosa di Fabro",
            doubts = mapOf("cosa" to listOf("casa", "cassa"), "Fabro" to emptyList()),
            sourceStrokeIds = listOf(StrokeId.new(), StrokeId.new()),
        )
        assertEquals(box, box.toEntity(hlc = 1L).toModel())
    }

    @Test
    fun rowsFromBeforeVersion3HaveNoDoubts() {
        assertEquals(emptyMap<String, List<String>>(), decodeDoubts(""))
    }
}
