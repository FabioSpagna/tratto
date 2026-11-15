package it.tratto.notes.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerGuardTest {
    private val fabio = listOf("Fabro è u papino più", "Fabro è di papino più", "Fabro è il papino più")

    @Test
    fun `a fix that combines the readings is accepted`() {
        assertEquals("Fabio è il papino più", AnswerGuard.accept("Fabio è il papino più", fabio, listOf("Fabio")))
    }

    @Test
    fun `numbering, quotes and a final period added by the model are removed`() {
        assertEquals("Fabro è il papino più", AnswerGuard.accept("3. \"Fabro è il papino più.\"", fabio, emptyList()))
    }

    @Test
    fun `invented or extra words are rejected`() {
        assertNull(AnswerGuard.accept("Fabio è il papà più bello del mondo", fabio, emptyList()))
        assertNull(AnswerGuard.accept("Marco è il papino più", fabio, emptyList()))
        assertNull(AnswerGuard.accept("", fabio, emptyList()))
        assertNull(AnswerGuard.accept(null, fabio, emptyList()))
    }

    @Test
    fun `accents and one letter differences are fine`() {
        assertEquals("La città è bella", AnswerGuard.accept("La città è bella", listOf("La citta e bella"), emptyList()))
    }

    @Test
    fun `prompt uses the Gemma turn format and the readings`() {
        val prompt = SentencePrompt.build("", fabio, listOf("Fabio"), "it")
        assertTrue(prompt.startsWith("<|turn>system\n"))
        assertTrue(prompt.endsWith("<|turn>model\n"))
        assertTrue("3. Fabro è il papino più" in prompt)
        assertTrue("somiglia: Fabio" in prompt)
    }
}
