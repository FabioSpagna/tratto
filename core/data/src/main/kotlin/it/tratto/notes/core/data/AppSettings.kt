package it.tratto.notes.core.data

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Paper color of the whole app: follow the system, always white paper, or always black ("carta notte"). */
enum class PaperTheme { SYSTEM, LIGHT, DARK }

/** App-wide settings (phase 5 adds more). */
interface AppSettings {
    val paperTheme: StateFlow<PaperTheme>
    fun setPaperTheme(theme: PaperTheme)
}

@Singleton
internal class SharedAppSettings @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) : AppSettings {
    private val prefs by lazy { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    private val _paperTheme = MutableStateFlow(PaperTheme.SYSTEM)
    override val paperTheme: StateFlow<PaperTheme> = _paperTheme.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            val stored = prefs.getString(KEY_PAPER, null)
            _paperTheme.value = PaperTheme.entries.firstOrNull { it.name == stored } ?: PaperTheme.SYSTEM
        }
    }

    override fun setPaperTheme(theme: PaperTheme) {
        _paperTheme.value = theme
        scope.launch(Dispatchers.IO) { prefs.edit { putString(KEY_PAPER, theme.name) } }
    }

    private companion object {
        const val KEY_PAPER = "paper_theme"
    }
}
