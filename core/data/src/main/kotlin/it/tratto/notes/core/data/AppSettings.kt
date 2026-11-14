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

    /** Handwriting is converted to typed text automatically a moment after the pen stops. */
    val autoConvert: StateFlow<Boolean>
    fun setAutoConvert(enabled: Boolean)

    /** A straight line drawn through words deletes them (underlines are kept). */
    val strikeToErase: StateFlow<Boolean>
    fun setStrikeToErase(enabled: Boolean)
}

@Singleton
internal class SharedAppSettings @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) : AppSettings {
    private val prefs by lazy { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    private val _paperTheme = MutableStateFlow(PaperTheme.SYSTEM)
    override val paperTheme: StateFlow<PaperTheme> = _paperTheme.asStateFlow()

    private val _strikeToErase = MutableStateFlow(true)
    override val strikeToErase: StateFlow<Boolean> = _strikeToErase.asStateFlow()
    private val _autoConvert = MutableStateFlow(false)
    override val autoConvert: StateFlow<Boolean> = _autoConvert.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            val stored = prefs.getString(KEY_PAPER, null)
            _paperTheme.value = PaperTheme.entries.firstOrNull { it.name == stored } ?: PaperTheme.SYSTEM
            _autoConvert.value = prefs.getBoolean(KEY_AUTO_CONVERT, false)
            _strikeToErase.value = prefs.getBoolean(KEY_STRIKE, true)
        }
    }

    override fun setStrikeToErase(enabled: Boolean) {
        _strikeToErase.value = enabled
        scope.launch(Dispatchers.IO) { prefs.edit { putBoolean(KEY_STRIKE, enabled) } }
    }

    override fun setAutoConvert(enabled: Boolean) {
        _autoConvert.value = enabled
        scope.launch(Dispatchers.IO) { prefs.edit { putBoolean(KEY_AUTO_CONVERT, enabled) } }
    }

    override fun setPaperTheme(theme: PaperTheme) {
        _paperTheme.value = theme
        scope.launch(Dispatchers.IO) { prefs.edit { putString(KEY_PAPER, theme.name) } }
    }

    private companion object {
        const val KEY_PAPER = "paper_theme"
        const val KEY_AUTO_CONVERT = "auto_convert"
        const val KEY_STRIKE = "strike_to_erase"
    }
}
