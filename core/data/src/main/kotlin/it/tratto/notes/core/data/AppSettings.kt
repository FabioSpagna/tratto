package it.tratto.notes.core.data

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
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

/** What the pen's double tap (barrel tap, tail button) does. */
enum class DoubleTapAction { ERASER, LASSO, UNDO, NONE }

/** What the pen does while its side button is held down. */
enum class SideButtonAction { ERASER, HIGHLIGHTER, NONE }

/** How pen pressure turns into stroke width: soft = thick with little force, hard = needs more force. */
enum class PressureCurve(val exponent: Float) { SOFT(0.6f), NORMAL(1f), HARD(1.6f) }

/** Handwriting languages offered (each has a bundled dictionary); the recognition model is downloaded on request. */
object RecognitionLanguages {
    val OFFERED = listOf("it", "en")

    /** The device language when offered, English otherwise. */
    fun default(): String = Locale.getDefault().language.takeIf { it in OFFERED } ?: "en"
}

/** App-wide settings, stored on the device only. */
interface AppSettings {
    val paperTheme: StateFlow<PaperTheme>
    fun setPaperTheme(theme: PaperTheme)

    /** Handwriting is converted to typed text automatically a moment after the pen stops. */
    val autoConvert: StateFlow<Boolean>
    fun setAutoConvert(enabled: Boolean)

    /** A scribble over words deletes them (straight lines stay ink). */
    val strikeToErase: StateFlow<Boolean>
    fun setStrikeToErase(enabled: Boolean)

    /** Language of handwriting recognition (BCP 47, one of [RecognitionLanguages.OFFERED]). */
    val recognitionLanguage: StateFlow<String>
    fun setRecognitionLanguage(tag: String)

    val doubleTap: StateFlow<DoubleTapAction>
    fun setDoubleTap(action: DoubleTapAction)

    val sideButton: StateFlow<SideButtonAction>
    fun setSideButton(action: SideButtonAction)

    val pressureCurve: StateFlow<PressureCurve>
    fun setPressureCurve(curve: PressureCurve)

    /** The short introduction was shown (or skipped); false shows it again. */
    val onboardingDone: StateFlow<Boolean>
    fun setOnboardingDone(done: Boolean = true)

    /**
     * The first-start notice (open source, beta, no warranty) was accepted in its current version; null while
     * not read yet.
     */
    val termsAccepted: StateFlow<Boolean?>
    fun acceptTerms()

    /** Ink colors picked freely, most recent first (at most [MAX_RECENT_COLORS]). */
    val recentColors: StateFlow<List<Int>>
    fun addRecentColor(argb: Int)

    companion object {
        const val MAX_RECENT_COLORS = 6
    }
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
    private val _recognitionLanguage = MutableStateFlow(RecognitionLanguages.default())
    override val recognitionLanguage: StateFlow<String> = _recognitionLanguage.asStateFlow()
    private val _doubleTap = MutableStateFlow(DoubleTapAction.ERASER)
    override val doubleTap: StateFlow<DoubleTapAction> = _doubleTap.asStateFlow()
    private val _sideButton = MutableStateFlow(SideButtonAction.ERASER)
    override val sideButton: StateFlow<SideButtonAction> = _sideButton.asStateFlow()
    private val _pressureCurve = MutableStateFlow(PressureCurve.NORMAL)
    override val pressureCurve: StateFlow<PressureCurve> = _pressureCurve.asStateFlow()
    // Assumed done until read, so the introduction never flashes for someone who has seen it.
    private val _onboardingDone = MutableStateFlow(true)
    override val onboardingDone: StateFlow<Boolean> = _onboardingDone.asStateFlow()
    private val _termsAccepted = MutableStateFlow<Boolean?>(null)
    override val termsAccepted: StateFlow<Boolean?> = _termsAccepted.asStateFlow()
    private val _recentColors = MutableStateFlow(emptyList<Int>())
    override val recentColors: StateFlow<List<Int>> = _recentColors.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            _paperTheme.value = enumOf(prefs.getString(KEY_PAPER, null), PaperTheme.SYSTEM)
            _autoConvert.value = prefs.getBoolean(KEY_AUTO_CONVERT, false)
            _strikeToErase.value = prefs.getBoolean(KEY_STRIKE, true)
            _recognitionLanguage.value = prefs.getString(KEY_LANGUAGE, null)?.takeIf { it in RecognitionLanguages.OFFERED }
                ?: RecognitionLanguages.default()
            _doubleTap.value = enumOf(prefs.getString(KEY_DOUBLE_TAP, null), DoubleTapAction.ERASER)
            _sideButton.value = enumOf(prefs.getString(KEY_SIDE_BUTTON, null), SideButtonAction.ERASER)
            _pressureCurve.value = enumOf(prefs.getString(KEY_PRESSURE, null), PressureCurve.NORMAL)
            _onboardingDone.value = prefs.getBoolean(KEY_ONBOARDING, false)
            _termsAccepted.value = prefs.getInt(KEY_TERMS, 0) >= TERMS_VERSION
            _recentColors.value = prefs.getString(KEY_RECENT_COLORS, "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }
        }
    }

    override fun setStrikeToErase(enabled: Boolean) = store(_strikeToErase, enabled) { putBoolean(KEY_STRIKE, it) }

    override fun setAutoConvert(enabled: Boolean) = store(_autoConvert, enabled) { putBoolean(KEY_AUTO_CONVERT, it) }

    override fun setPaperTheme(theme: PaperTheme) = store(_paperTheme, theme) { putString(KEY_PAPER, it.name) }

    override fun setRecognitionLanguage(tag: String) {
        if (tag in RecognitionLanguages.OFFERED) store(_recognitionLanguage, tag) { putString(KEY_LANGUAGE, it) }
    }

    override fun setDoubleTap(action: DoubleTapAction) = store(_doubleTap, action) { putString(KEY_DOUBLE_TAP, it.name) }

    override fun setSideButton(action: SideButtonAction) = store(_sideButton, action) { putString(KEY_SIDE_BUTTON, it.name) }

    override fun setPressureCurve(curve: PressureCurve) = store(_pressureCurve, curve) { putString(KEY_PRESSURE, it.name) }

    override fun acceptTerms() = store(_termsAccepted, true) { putInt(KEY_TERMS, TERMS_VERSION) }

    override fun setOnboardingDone(done: Boolean) = store(_onboardingDone, done) { putBoolean(KEY_ONBOARDING, it) }

    override fun addRecentColor(argb: Int) {
        val colors = (listOf(argb) + _recentColors.value.filter { it != argb }).take(AppSettings.MAX_RECENT_COLORS)
        store(_recentColors, colors) { putString(KEY_RECENT_COLORS, it.joinToString(",")) }
    }

    /** New value at once for the UI, written to disk in the background. */
    private fun <T> store(flow: MutableStateFlow<T>, value: T, write: android.content.SharedPreferences.Editor.(T) -> Unit) {
        flow.value = value
        scope.launch(Dispatchers.IO) { prefs.edit { write(value) } }
    }

    private inline fun <reified E : Enum<E>> enumOf(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    private companion object {
        const val KEY_PAPER = "paper_theme"
        const val KEY_AUTO_CONVERT = "auto_convert"
        const val KEY_STRIKE = "strike_to_erase"
        const val KEY_LANGUAGE = "recognition_language"
        const val KEY_DOUBLE_TAP = "pen_double_tap"
        const val KEY_SIDE_BUTTON = "pen_side_button"
        const val KEY_PRESSURE = "pressure_curve"
        const val KEY_ONBOARDING = "onboarding_done"
        const val KEY_TERMS = "terms_version"
        /** Raise when the notice changes in substance: everyone is asked to accept it again. */
        const val TERMS_VERSION = 1
        const val KEY_RECENT_COLORS = "recent_colors"
    }
}
