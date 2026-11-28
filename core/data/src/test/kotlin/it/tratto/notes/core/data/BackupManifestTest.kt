package it.tratto.notes.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupManifestTest {
    @Test
    fun encodeDecode_roundTrip() {
        val manifest = BackupManifest(1, 3, "0.5.0", 1_700_000_000_000L, mapOf("tratto.db" to "ab12", "prefs/pen.xml" to "cd34"))
        assertEquals(manifest, BackupManifest.decode(manifest.encode()))
    }

    @Test
    fun anythingElse_isNotAManifest() {
        assertNull(BackupManifest.decode("hello"))
        assertNull(BackupManifest.decode("format=x\nschema=3"))
    }
}
