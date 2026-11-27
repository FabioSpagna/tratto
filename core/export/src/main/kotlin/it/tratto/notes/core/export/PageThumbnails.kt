package it.tratto.notes.core.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.Log
import android.util.LruCache
import androidx.core.graphics.createBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import it.tratto.notes.core.data.NotebookContentRepository
import it.tratto.notes.core.model.NotebookId
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Real previews of a notebook's first page for the library (docs/DESIGN.md → Libreria). */
interface PageThumbnails {
    /**
     * The first page of [notebookId] as it was at [version] (the notebook's last change), or null while it is
     * blank. Rendered in the background once per version and kept on disk.
     */
    suspend fun firstPage(notebookId: NotebookId, version: Long): Bitmap?
}

@Singleton
internal class CachedPageThumbnails @Inject constructor(
    @ApplicationContext private val context: Context,
    private val content: NotebookContentRepository,
    private val painter: PagePainter,
) : PageThumbnails {
    private val memory = object : LruCache<String, Bitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val mutex = Mutex()
    private val dir get() = File(context.cacheDir, "thumbnails").apply { mkdirs() }

    override suspend fun firstPage(notebookId: NotebookId, version: Long): Bitmap? = mutex.withLock {
        val key = "${notebookId.value}-$version"
        memory.get(key)?.let { return@withLock it }
        val bitmap = withContext(Dispatchers.IO) { File(dir, "$key.png").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) } }
            ?: render(notebookId, key)
        bitmap?.also { memory.put(key, it) }
    }

    private suspend fun render(notebookId: NotebookId, key: String): Bitmap? = withContext(Dispatchers.Default) {
        val notebook = content.load(notebookId)
        val page = notebook.pages.firstOrNull() ?: return@withContext null
        val strokes = notebook.strokes[page.id].orEmpty()
        val boxes = notebook.textBoxes[page.id].orEmpty()
        if (strokes.isEmpty() && boxes.isEmpty()) return@withContext null
        val width = WIDTH_PX
        val height = (width * page.height / page.width).toInt()
        val bitmap = createBitmap(width, height)
        painter.draw(Canvas(bitmap), page, strokes, boxes, scale = width / page.width, withPattern = true)
        withContext(Dispatchers.IO) {
            dir.listFiles { f -> f.name.startsWith("${notebookId.value}-") }?.forEach { it.delete() } // older versions
            try {
                File(dir, "$key.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } catch (e: IOException) {
                Log.w(TAG, "thumbnail not cached", e)
            }
        }
        bitmap
    }

    private companion object {
        const val TAG = "TrattoThumbnails"
        const val WIDTH_PX = 360
        const val MEMORY_BYTES = 16 * 1024 * 1024
    }
}
