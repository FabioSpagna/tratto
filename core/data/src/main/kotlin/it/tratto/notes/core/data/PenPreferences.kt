package it.tratto.notes.core.data

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import it.tratto.notes.core.model.ToolType
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Last pen setup, restored when the editor opens: selected tool, eraser mode, color and size per tool. */
data class PenSetup(
    val selected: String,
    val eraserMode: String,
    val colors: Map<ToolType, Int>,
    val sizeIndexes: Map<ToolType, Int>,
)

interface PenPreferences {
    suspend fun load(): PenSetup?
    suspend fun save(setup: PenSetup)
}

@Singleton
internal class SharedPenPreferences @Inject constructor(@ApplicationContext context: Context) : PenPreferences {
    private val prefs by lazy { context.getSharedPreferences("pen", Context.MODE_PRIVATE) }

    override suspend fun load(): PenSetup? = withContext(Dispatchers.IO) {
        val selected = prefs.getString(KEY_SELECTED, null) ?: return@withContext null
        PenSetup(
            selected = selected,
            eraserMode = prefs.getString(KEY_ERASER, "") ?: "",
            colors = ToolType.entries.filter { prefs.contains(colorKey(it)) }.associateWith { prefs.getInt(colorKey(it), 0) },
            sizeIndexes = ToolType.entries.filter { prefs.contains(sizeKey(it)) }.associateWith { prefs.getInt(sizeKey(it), 0) },
        )
    }

    override suspend fun save(setup: PenSetup) = withContext(Dispatchers.IO) {
        prefs.edit {
            putString(KEY_SELECTED, setup.selected)
            putString(KEY_ERASER, setup.eraserMode)
            setup.colors.forEach { (tool, argb) -> putInt(colorKey(tool), argb) }
            setup.sizeIndexes.forEach { (tool, index) -> putInt(sizeKey(tool), index) }
        }
    }

    private fun colorKey(tool: ToolType) = "color_${tool.name}"
    private fun sizeKey(tool: ToolType) = "size_${tool.name}"

    private companion object {
        const val KEY_SELECTED = "selected"
        const val KEY_ERASER = "eraser_mode"
    }
}
