package it.tratto.notes.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Validates the exported schemas. Every new version adds a migration test here (skill room-migration),
 * and the chain from version 1 to the latest must always be tested.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), TrattoDatabase::class.java)

    @Test
    fun version1_schemaIsValid() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                "INSERT INTO notebooks (id, title, cover_argb, sort_order, created_at, updated_at) VALUES ('n', 'T', 0, 1, 0, 0)",
            )
        }
    }

    private companion object {
        const val TEST_DB = "migration-test"
    }
}
