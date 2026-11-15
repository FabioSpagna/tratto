package it.tratto.notes.core.export

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.withTranslation
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import it.tratto.notes.core.data.NotebookContentRepository
import it.tratto.notes.core.data.NotebookRepository
import it.tratto.notes.core.data.RecognitionIndexRepository
import it.tratto.notes.core.model.NotebookId
import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.ToolType
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Exports notebooks to files in the app cache, ready to be shared. Nothing leaves the device unless the user shares. */
interface NotebookExporter {
    /** Vector PDF (A4, always on white paper) of [pageIds], or of the whole notebook when null. */
    suspend fun exportPdf(notebookId: NotebookId, pageIds: List<PageId>? = null): File

    /** Plain text: recognized handwriting and typed text, page by page. */
    suspend fun exportText(notebookId: NotebookId): File

    /** A chooser to share [file] with other apps. */
    fun shareIntent(file: File, mimeType: String): Intent
}

internal class AndroidNotebookExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val content: NotebookContentRepository,
    private val notebooks: NotebookRepository,
    private val index: RecognitionIndexRepository,
    private val typesetter: TextBoxTypesetter,
) : NotebookExporter {

    override suspend fun exportPdf(notebookId: NotebookId, pageIds: List<PageId>?): File = withContext(Dispatchers.Default) {
        val notebook = content.load(notebookId)
        val pages = notebook.pages.filter { pageIds == null || it.id in pageIds }
        val pdf = PdfDocument()
        try {
            pages.forEachIndexed { i, page ->
                val pdfPage = pdf.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH_PT, A4_HEIGHT_PT, i + 1).create())
                drawPage(pdfPage.canvas, page, notebook.strokes[page.id].orEmpty(), notebook.textBoxes[page.id].orEmpty())
                pdf.finishPage(pdfPage)
            }
            val file = exportFile(notebookId, "pdf")
            withContext(Dispatchers.IO) { file.outputStream().use { pdf.writeTo(it) } }
            file
        } finally {
            pdf.close()
        }
    }

    override suspend fun exportText(notebookId: NotebookId): File = withContext(Dispatchers.Default) {
        val notebook = content.load(notebookId)
        val text = buildString {
            notebook.pages.forEachIndexed { i, page ->
                val lines = index.segmentsOf(page.id).map { it.bounds.minY to it.text } +
                    notebook.textBoxes[page.id].orEmpty().map { it.y to it.text }
                if (lines.isEmpty()) return@forEachIndexed
                appendLine(context.getString(R.string.export_page_heading, i + 1))
                lines.sortedBy { it.first }.forEach { appendLine(it.second) }
                appendLine()
            }
        }
        val file = exportFile(notebookId, "txt")
        withContext(Dispatchers.IO) { file.writeText(text) }
        file
    }

    override fun shareIntent(file: File, mimeType: String): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, context.getString(R.string.export_share_title))
    }

    private fun drawPage(canvas: Canvas, page: Page, strokes: List<Stroke>, textBoxes: List<TextBox>) {
        canvas.drawColor(Color.WHITE)
        canvas.scale(A4_WIDTH_PT / page.width, A4_WIDTH_PT / page.width)
        strokes.filter { it.tool.drawnUnderInk }.forEach { drawStroke(canvas, it) }
        strokes.filterNot { it.tool.drawnUnderInk }.forEach { drawStroke(canvas, it) }
        textBoxes.forEach { drawText(canvas, it) }
    }

    /** Strokes as vector polylines; pressure pens use the average pressure for the width. */
    private fun drawStroke(canvas: Canvas, stroke: Stroke) {
        val p = stroke.points
        val pressure = p.pressures?.average()?.toFloat() ?: 1f
        val width = if (stroke.tool == ToolType.BALLPOINT) stroke.size * (0.4f + 0.8f * pressure) else stroke.size
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke.colorArgb
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = if (stroke.tool == ToolType.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (p.size == 1) {
            canvas.drawPoint(p.xs[0], p.ys[0], paint)
            return
        }
        val path = Path().apply {
            moveTo(p.xs[0], p.ys[0])
            for (i in 1 until p.size) lineTo(p.xs[i], p.ys[i])
        }
        canvas.drawPath(path, paint)
    }

    private fun drawText(canvas: Canvas, box: TextBox) {
        canvas.withTranslation(box.x, box.y) { typesetter.layout(box, INK).draw(this) }
    }

    private suspend fun exportFile(notebookId: NotebookId, extension: String): File {
        val title = notebooks.observeTitle(notebookId).first().orEmpty().ifBlank { "Tratto" }
        val safe = title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "Tratto" }
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        return File(dir, "$safe.$extension")
    }

    private companion object {
        const val A4_WIDTH_PT = 595
        const val A4_HEIGHT_PT = 842
        const val INK = 0xFF1A1A1A.toInt()
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class ExportModule {
    @Binds
    abstract fun exporter(impl: AndroidNotebookExporter): NotebookExporter

    @Binds
    abstract fun metrics(impl: TextBoxTypesetter): TextBoxMetrics

    companion object {
        /** One typesetter with the bundled Inter font, shared by the export and the editor. */
        @Provides
        @Singleton
        fun typesetter(@ApplicationContext context: Context): TextBoxTypesetter =
            TextBoxTypesetter(ResourcesCompat.getFont(context, it.tratto.notes.core.designsystem.R.font.inter_variable))
    }
}
