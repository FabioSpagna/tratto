package it.tratto.notes.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    @Test
    fun version2To3_keepsTextBoxesAndAddsEmptyDoubts() {
        helper.createDatabase(TEST_DB, 2).use { db ->
            insertPageWithStroke(db)
            db.execSQL(
                "INSERT INTO text_boxes (id, page_id, x, y, width, text, font_size, updated_at) VALUES ('t', 'p', 1, 2, 300, 'Ciao', 24, 0)",
            )
        }
        helper.runMigrationsAndValidate(TEST_DB, 3, true).use { db ->
            db.query("SELECT text, doubts, source_strokes FROM text_boxes WHERE id = 't'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Ciao", c.getString(0))
                assertEquals("", c.getString(1))
                assertEquals("", c.getString(2))
            }
            db.query("SELECT points FROM strokes WHERE id = 's'").use { c ->
                assertTrue(c.moveToFirst())
                assertArrayEquals(POINTS, c.getBlob(0))
            }
        }
    }

    @Test
    fun version1ToLatest_keepsNotes() {
        helper.createDatabase(TEST_DB, 1).use(::insertPageWithStroke)
        helper.runMigrationsAndValidate(TEST_DB, 3, true).use { db ->
            db.query("SELECT points FROM strokes WHERE id = 's'").use { c ->
                assertTrue(c.moveToFirst())
                assertArrayEquals(POINTS, c.getBlob(0))
            }
        }
    }

    private fun insertPageWithStroke(db: SupportSQLiteDatabase) {
        db.execSQL("INSERT INTO notebooks (id, title, cover_argb, sort_order, created_at, updated_at) VALUES ('n', 'T', 0, 1, 0, 0)")
        db.execSQL(
            "INSERT INTO pages (id, notebook_id, sort_order, background, width, height, created_at, updated_at) " +
                "VALUES ('p', 'n', 1, 'LINED', 1000, 1414, 0, 0)",
        )
        db.execSQL(
            "INSERT INTO strokes (id, page_id, tool, color_argb, size, z, min_x, min_y, max_x, max_y, points, created_at, updated_at) " +
                "VALUES ('s', 'p', 'PEN', 0, 2, 1, 0, 0, 10, 10, ?, 0, 0)",
            arrayOf(POINTS),
        )
    }

    private companion object {
        val POINTS = byteArrayOf(1, 2, 3, 4, 5)
        const val TEST_DB = "migration-test"
    }
}
