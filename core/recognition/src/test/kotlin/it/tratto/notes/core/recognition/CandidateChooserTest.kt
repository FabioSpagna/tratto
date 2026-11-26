package it.tratto.notes.core.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateChooserTest {
    /** Excerpt of the bundled Italian list (real counts). */
    private val italian = WordDictionary(
        mapOf(
            "di" to 5_880_995L, "il" to 3_726_599L, "è" to 2_559_257L, "più" to 424_219L, "piu" to 394_239L,
            "u" to 5_421L, "papino" to 2_783L, "fabio" to 478L, "e" to 7_389_373L, "perché" to 900_000L, "perche" to 20_000L,
        ),
    )

    /** The candidates ML Kit returned for "Fabio è il papino più" on the test tablet (logcat, 2026-11-15). */
    private val logged = listOf(
        "Fabro è u papino piu", "Fabro è u papino pio", "Fabro è d papino piu", "Fabro è d papino pio",
        "Fabro è u papano piu", "Fabro è u papano pio", "Fabro è di papino piu", "Fabro è di papino pio",
        "Fabro è il papino piu", "Fabro é u papino piu",
    )

    @Test
    fun `real words beat rare ones and accents come back`() {
        // No grammar: "di" and "il" are both common, so this stays for the local AI to fix.
        assertEquals("Fabro è di papino più", CandidateChooser.choose(logged, italian, emptySet()))
    }

    @Test
    fun `a learned name fixes its near miss`() {
        assertEquals("Fabio è di papino più", CandidateChooser.choose(logged, italian, setOf("fabio")))
    }

    @Test
    fun `accents only where the accented spelling is the usual one`() {
        assertEquals("e perché", CandidateChooser.fix("e perche", italian, emptySet()))
    }

    @Test
    fun `a common word with an equally common reading is doubtful, an unknown name too`() {
        val ranked = CandidateChooser.rank(logged, italian, emptySet())
        val doubts = CandidateChooser.doubts(ranked.first(), ranked, italian, emptySet())
        assertEquals(listOf("il"), doubts["di"])
        assertTrue("Fabro" in doubts)
        assertFalse("papino" in doubts)
    }

    @Test
    fun `a word cut in two is joined back, up to one letter`() {
        val dictionary = WordDictionary(mapOf("il" to 3_000_000L, "re" to 40_945L, "correttore" to 158L, "funziona" to 9_000L, "è" to 2_500_000L))
        assertEquals("il correttore funziona", CandidateChooser.joinSplitWords("il cooretto re funziona", dictionary, emptySet()))
        assertEquals("il re è", CandidateChooser.joinSplitWords("il re è", dictionary, emptySet()))
    }

    @Test
    fun `an unknown word is offered the known words it nearly spells`() {
        val dictionary = WordDictionary(mapOf("corretto" to 5_389L, "la" to 9_000_000L))
        assertEquals(listOf("corretto"), CandidateChooser.doubts("la coretto", listOf("la coretto"), dictionary, emptySet())["coretto"])
    }

    @Test
    fun `personal words are never doubtful`() {
        val ranked = CandidateChooser.rank(logged, italian, setOf("fabio"))
        assertFalse("Fabio" in CandidateChooser.doubts(ranked.first(), ranked, italian, setOf("fabio")))
    }

    @Test
    fun `a remembered correction picks the reading the user chose before`() {
        assertEquals("Fabro è il papino più", CandidateChooser.choose(logged, italian, emptySet(), mapOf("di" to "il")))
    }

    @Test
    fun `without a dictionary the recognizer's first candidate is kept`() {
        assertEquals(logged.first(), CandidateChooser.choose(logged, null, emptySet()))
    }

    @Test
    fun `accent stripping`() {
        assertEquals("piu perche", WordDictionary.stripAccents("più perché"))
    }
}
