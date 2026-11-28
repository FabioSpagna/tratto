package it.tratto.notes.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewPromptTest {
    private val questions = listOf(
        WordQuestion("cosa", "comprare la cosa al mare", listOf("cosa", "casa", "cassa")),
        WordQuestion("di", "Fabio è di papà", listOf("di", "il")),
        WordQuestion("Fabro", "Fabro è", listOf("Fabro", "Fabio")),
    )

    @Test
    fun `picks only offered options, accents and case ignored`() {
        val answer = "1. Casa\n2) il.\n3. Fabrizio"
        assertEquals(listOf("casa", "il", null), ReviewPrompt.parse(answer, questions))
    }

    @Test
    fun `missing answers stay null`() {
        assertEquals(listOf(null, "di", null), ReviewPrompt.parse("Ecco:\n2. di", questions))
    }

    @Test
    fun `prompt lists every question with its options`() {
        val prompt = ReviewPrompt.build("Lista della spesa\ncomprare la cosa al mare", questions, "it")
        assertTrue("1. «comprare la cosa al mare» → cosa | casa | cassa" in prompt)
        assertTrue(prompt.endsWith("<|turn>model\n"))
    }
}
