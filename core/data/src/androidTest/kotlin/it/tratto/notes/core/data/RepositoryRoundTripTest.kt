package it.tratto.notes.core.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.tratto.notes.core.database.TrattoDatabase
import it.tratto.notes.core.model.HybridClock
import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageBackground
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.core.model.ToolType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RepositoryRoundTripTest {
    private lateinit var db: TrattoDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var notebooks: OfflineNotebookRepository
    private lateinit var content: OfflineNotebookContentRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TrattoDatabase::class.java).build()
        scope = CoroutineScope(SupervisorJob())
        val clock = HybridClock()
        notebooks = OfflineNotebookRepository(db.notebookDao(), db.pageDao(), db.changeLogDao(), db.transactionDao(), clock)
        content = OfflineNotebookContentRepository(db.pageDao(), db.strokeDao(), db.textBoxDao(), db.changeLogDao(), db.transactionDao(), clock, scope)
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    private fun stroke(pageId: PageId, z: Double) = Stroke(
        id = StrokeId.new(),
        pageId = pageId,
        tool = ToolType.BALLPOINT,
        colorArgb = 0xFF1A1A1A.toInt(),
        size = 3f,
        points = StrokePoints(floatArrayOf(1f, 50f), floatArrayOf(2f, 60f), longArrayOf(0, 16), floatArrayOf(0.3f, 0.8f)),
        createdAtMillis = 1L,
        z = z,
    )

    @Test
    fun createdNotebook_hasOnePage_andStrokesSurviveReload() = runTest {
        val id = notebooks.create("Fisica", 0xFF3B5B8C.toInt())
        val loaded = content.load(id)
        assertEquals(1, loaded.pages.size)

        val page = loaded.pages.first().id
        val a = stroke(page, 1.0)
        val b = stroke(page, 2.0)
        content.saveStrokeEdit(page, emptyList(), listOf(a, b))
        content.flush()

        val reloaded = content.load(id).strokes.getValue(page)
        assertEquals(listOf(a.id, b.id), reloaded.map { it.id })
        assertEquals(a.points.xs.toList(), reloaded.first().points.xs.toList())
    }

    @Test
    fun undoOfErase_restoresTombstonedStroke() = runTest {
        val id = notebooks.create("Storia", 0)
        val page = content.load(id).pages.first().id
        val a = stroke(page, 1.0)
        content.saveStrokeEdit(page, emptyList(), listOf(a))
        content.saveStrokeEdit(page, listOf(a), emptyList()) // erase
        content.saveStrokeEdit(page, emptyList(), listOf(a)) // undo
        content.flush()
        assertEquals(listOf(a.id), content.load(id).strokes.getValue(page).map { it.id })
    }

    @Test
    fun pagesKeepOrder_andBackground() = runTest {
        val id = notebooks.create("Mate", 0)
        val first = content.load(id).pages.first()
        val second = Page(PageId.new(), PageBackground.GRID)
        val between = Page(PageId.new(), PageBackground.DOTTED)
        content.addPage(id, second, afterPageId = first.id)
        content.addPage(id, between, afterPageId = first.id)
        content.setBackground(first.copy(background = PageBackground.BLANK))
        content.flush()
        val pages = content.load(id).pages
        assertEquals(listOf(first.id, between.id, second.id), pages.map { it.id })
        assertEquals(PageBackground.BLANK, pages.first().background)
    }

    @Test
    fun trashRestoreAndDeleteForever() = runTest {
        val id = notebooks.create("Bozze", 0)
        notebooks.moveToTrash(id)
        assertTrue(notebooks.observeNotebooks().first().isEmpty())
        assertEquals(1, notebooks.observeTrash().first().size)
        notebooks.restore(id)
        assertEquals(1, notebooks.observeNotebooks().first().size)
        notebooks.moveToTrash(id)
        notebooks.emptyTrash()
        assertTrue(notebooks.observeTrash().first().isEmpty())
    }
}
