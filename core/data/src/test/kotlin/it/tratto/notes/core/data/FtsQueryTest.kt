package it.tratto.notes.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FtsQueryTest {
    @Test
    fun wordsAreQuotedWithPrefixWildcard() {
        assertEquals("\"teorema\"* \"Pitagora\"*", OfflineRecognitionIndexRepository.ftsQuery("  teorema   Pitagora "))
    }

    @Test
    fun operatorsAndPunctuationAreStripped() {
        assertEquals("\"perché\"* \"OR\"*", OfflineRecognitionIndexRepository.ftsQuery("perché? \"OR\" -*"))
        assertNull(OfflineRecognitionIndexRepository.ftsQuery(" ?! "))
    }
}
