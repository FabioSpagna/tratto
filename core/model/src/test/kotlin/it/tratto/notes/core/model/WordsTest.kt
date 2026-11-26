package it.tratto.notes.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class WordsTest {
    @Test
    fun `words ignore markdown markers and punctuation`() {
        assertEquals(listOf("Titolo", "l'idea", "è", "qui"), Words.of("# Titolo\n**l'idea** è qui."))
    }

    @Test
    fun `replaces only the given whole-word occurrence`() {
        assertEquals("cosa casa cosacca cosa", Words.replace("cosa cosa cosacca cosa", "cosa", 1, "casa"))
        assertEquals("**casa** nuova", Words.replace("**cosa** nuova", "cosa", 0, "casa"))
        assertEquals("cosa", Words.replace("cosa", "cosa", 3, "casa"))
    }

    @Test
    fun `doubts disappear with their word`() {
        val box = TextBox(TextBoxId.new(), PageId.new(), 0f, 0f, 100f, "la cosa", doubts = mapOf("cosa" to listOf("casa"), "la" to emptyList()))
        assertEquals(setOf("la"), box.doubtsStillIn("la casa").keys)
    }
}

class RemoveShownTest {
    @Test
    fun `numbers, signs and words go, wherever they are`() {
        // shown: "a l' 8e a" -> "8e" is at 5..6
        assertEquals("a l' a", Markdown.removeShown("a l' 8e a", 5..6))
        // shown: "ciao mondo" (bold markers hidden): "ciao" at 0..3
        assertEquals("**mondo**", Markdown.removeShown("**ciao mondo**", 0..3))
        // a heading left empty disappears with its marker
        assertEquals("testo", Markdown.removeShown("# Titolo\ntesto", 0..5))
        // a whole bold word: no empty markers left
        assertEquals("la nuova", Markdown.removeShown("la **cosa** nuova", 3..6))
    }
}
