package it.tratto.notes.feature.editor

import it.tratto.notes.core.data.AppSettings
import it.tratto.notes.core.data.DoubleTapAction
import it.tratto.notes.core.data.PressureCurve
import it.tratto.notes.core.data.SideButtonAction
import it.tratto.notes.core.data.NotebookContent
import it.tratto.notes.core.data.PaperTheme
import it.tratto.notes.core.data.NotebookContentRepository
import it.tratto.notes.core.data.NotebookRepository
import it.tratto.notes.core.data.PenPreferences
import it.tratto.notes.core.data.PenSetup
import it.tratto.notes.core.model.Notebook
import it.tratto.notes.core.model.NotebookId
import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.recognition.HandwritingRecognizer
import it.tratto.notes.core.recognition.IndexScheduler
import it.tratto.notes.core.recognition.ModelState
import it.tratto.notes.core.recognition.TextCorrector
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.recognition.Reading
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import android.content.Intent
import it.tratto.notes.core.export.NotebookExporter
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    val dispatcher = UnconfinedTestDispatcher()
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** In-memory content store recording what the editor saves. */
class FakeContentRepository(pageCount: Int = 2) : NotebookContentRepository {
    val pages = MutableList(pageCount) { Page(PageId.new()) }
    val saved = mutableListOf<Pair<List<Stroke>, List<Stroke>>>()

    /** Every stroke ever saved, deleted ones included (like the tombstones in the database). */
    override suspend fun strokes(ids: List<StrokeId>): List<Stroke> =
        saved.flatMap { it.second }.distinctBy { it.id }.filter { it.id in ids }

    override suspend fun load(id: NotebookId) = NotebookContent(pages.toList(), emptyMap())
    override fun saveStrokeEdit(pageId: PageId, removed: List<Stroke>, added: List<Stroke>) { saved += removed to added }
    override fun addPage(notebookId: NotebookId, page: Page, afterPageId: PageId?) { pages += page }
    override fun setBackground(page: Page) = Unit
    override fun deletePage(pageId: PageId) = Unit
    override fun restorePage(pageId: PageId) = Unit
    override fun movePage(pageId: PageId, previous: PageId?, next: PageId?) = Unit
    override fun saveTextBox(textBox: TextBox) = Unit
    override fun deleteTextBox(id: TextBoxId) = Unit
    override suspend fun flush() = Unit
}

class FakeNotebookRepository : NotebookRepository {
    override fun observeNotebooks(): Flow<List<Notebook>> = flowOf(emptyList())
    override fun observeTrash(): Flow<List<Notebook>> = flowOf(emptyList())
    override fun observeTitle(id: NotebookId): Flow<String?> = flowOf("Test")
    override suspend fun create(title: String, coverArgb: Int) = NotebookId.new()
    override suspend fun rename(id: NotebookId, title: String) = Unit
    override suspend fun setCover(id: NotebookId, coverArgb: Int) = Unit
    override suspend fun move(id: NotebookId, delta: Int) = Unit
    override suspend fun moveToTrash(id: NotebookId) = Unit
    override suspend fun restore(id: NotebookId) = Unit
    override suspend fun deleteForever(id: NotebookId) = Unit
    override suspend fun emptyTrash() = Unit
}

class FakePenPreferences(var stored: PenSetup? = null) : PenPreferences {
    override suspend fun load() = stored
    override suspend fun save(setup: PenSetup) { stored = setup }
}

class FakeRecognizer(var result: String = "ciao") : HandwritingRecognizer {
    override val language = "it"
    override val modelState = MutableStateFlow<ModelState>(ModelState.Ready)
    var downloads = 0
    override suspend fun checkModel() = Unit
    override suspend fun downloadModel() { downloads++; modelState.value = ModelState.Ready }
    override suspend fun recognize(strokes: List<Stroke>, preContext: String) = result
}

/**
 * Takes the first candidate and fixes one known typo, like the dictionary would; [doubts] are reported for every
 * reading. Remembers learned words and corrections.
 */
class FakeCorrector(var doubts: Map<String, List<String>> = emptyMap()) : TextCorrector {
    val learned = mutableListOf<String>()
    val corrections = mutableListOf<Pair<String, String>>()

    override suspend fun read(candidates: List<String>, language: String, context: String, useAi: Boolean) =
        candidates.firstOrNull()?.replace("teoerma", "teorema")?.let { Reading(it, doubts) }

    override suspend fun learn(words: Collection<String>, language: String) {
        learned += words
    }

    override suspend fun learnCorrection(wrong: String, right: String, language: String) {
        corrections += wrong to right
    }

    var suggestions: List<String> = emptyList()

    override suspend fun suggest(word: String, language: String) = suggestions

    /** What the fake AI picks for each doubtful word (none by default: AI off). */
    var reviewPicks: Map<String, String> = emptyMap()
    val reviewedPages = mutableListOf<String>()

    override suspend fun review(page: String, text: String, doubts: Map<String, List<String>>, language: String): Map<String, String> {
        reviewedPages += page
        return reviewPicks.filterKeys { it in doubts }
    }
}

class FakeIndexer : IndexScheduler {
    val scheduled = mutableListOf<PageId>()
    override fun schedule(pageId: PageId, strokes: List<Stroke>, delayMillis: Long) { scheduled += pageId }
}

class FakeSettings(auto: Boolean = false) : AppSettings {
    override val paperTheme = MutableStateFlow(PaperTheme.SYSTEM)
    override fun setPaperTheme(theme: PaperTheme) { paperTheme.value = theme }
    override val autoConvert = MutableStateFlow(auto)
    override fun setAutoConvert(enabled: Boolean) { autoConvert.value = enabled }
    override val strikeToErase = MutableStateFlow(true)
    override fun setStrikeToErase(enabled: Boolean) { strikeToErase.value = enabled }
    override val recognitionLanguage = MutableStateFlow("it")
    override fun setRecognitionLanguage(tag: String) { recognitionLanguage.value = tag }
    override val doubleTap = MutableStateFlow(DoubleTapAction.ERASER)
    override fun setDoubleTap(action: DoubleTapAction) { doubleTap.value = action }
    override val sideButton = MutableStateFlow(SideButtonAction.ERASER)
    override fun setSideButton(action: SideButtonAction) { sideButton.value = action }
    override val pressureCurve = MutableStateFlow(PressureCurve.NORMAL)
    override fun setPressureCurve(curve: PressureCurve) { pressureCurve.value = curve }
    override val onboardingDone = MutableStateFlow(true)
    override fun setOnboardingDone(done: Boolean) { onboardingDone.value = done }
    override val termsAccepted = MutableStateFlow<Boolean?>(true)
    override fun acceptTerms() { termsAccepted.value = true }
    override val recentColors = MutableStateFlow(emptyList<Int>())
    override fun addRecentColor(argb: Int) { recentColors.value = (listOf(argb) + (recentColors.value - argb)).take(AppSettings.MAX_RECENT_COLORS) }
}

class FakeExporter : NotebookExporter {
    override suspend fun exportPdf(notebookId: NotebookId, pageIds: List<PageId>?) = File("out.pdf")
    override suspend fun exportText(notebookId: NotebookId) = File("out.txt")
    override fun shareIntent(file: File, mimeType: String) = Intent()
}

const val INITIAL_PAGES = 2

fun newViewModel(content: FakeContentRepository = FakeContentRepository(INITIAL_PAGES), pen: FakePenPreferences = FakePenPreferences(), recognizer: FakeRecognizer = FakeRecognizer(), settings: FakeSettings = FakeSettings(), corrector: FakeCorrector = FakeCorrector()) =
    EditorViewModel(UUID.randomUUID().toString(), content, FakeNotebookRepository(), pen, recognizer, FakeIndexer(), corrector, settings, FakeExporter(), FakeTextMetrics())

/** One laid-out line per text line, as tall as the body line height; width from a fixed character advance. */
class FakeTextMetrics : it.tratto.notes.core.export.TextBoxMetrics {
    override fun height(box: it.tratto.notes.core.model.TextBox): Float = (box.text.count { it == '\n' } + 1) * box.fontSize * 1.15f

    override fun textWidth(box: it.tratto.notes.core.model.TextBox): Float =
        (box.text.lines().maxOf { it.length } * box.fontSize * 0.55f).coerceAtMost(box.width)

    /** Monospaced, no wrapping: each character 0.55 em wide, each line 1.15 em tall. */
    override fun words(box: it.tratto.notes.core.model.TextBox): List<it.tratto.notes.core.export.PlacedWord> {
        val seen = HashMap<String, Int>()
        return box.text.lines().flatMapIndexed { line, text ->
            it.tratto.notes.core.model.Words.PATTERN.findAll(text).map { m ->
                val advance = box.fontSize * 0.55f
                val top = box.y + line * box.fontSize * 1.15f
                it.tratto.notes.core.export.PlacedWord(
                    m.value, seen.merge(m.value, 1, Int::plus)!! - 1,
                    it.tratto.notes.core.model.Bounds(box.x + m.range.first * advance, top, box.x + (m.range.last + 1) * advance, top + box.fontSize),
                    m.range,
                )
            }.toList()
        }
    }
}
