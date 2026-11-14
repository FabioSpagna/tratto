package it.tratto.notes.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG AA (4.5:1 for normal text) on every text/background pair used by the UI. */
class TrattoColorsContrastTest {

    @Test
    fun lightScheme_textPairs_meetWcagAa() = assertTextContrast(LightTrattoColors)

    @Test
    fun darkScheme_textPairs_meetWcagAa() = assertTextContrast(DarkTrattoColors)

    private fun assertTextContrast(colors: TrattoColors) {
        val pairs = mapOf(
            "ink/paper" to (colors.ink to colors.paper),
            "ink/paperAlt" to (colors.ink to colors.paperAlt),
            "inkMuted/paper" to (colors.inkMuted to colors.paper),
            "inkMuted/paperAlt" to (colors.inkMuted to colors.paperAlt),
            "accent/paper" to (colors.accent to colors.paper),
            "danger/paper" to (colors.danger to colors.paper),
            "accent/paperAlt" to (colors.accent to colors.paperAlt),
            "danger/paperAlt" to (colors.danger to colors.paperAlt),
            "paper/ink (active inversion)" to (colors.paper to colors.ink),
            "paper/accent (onTertiary)" to (colors.paper to colors.accent),
            "paper/danger (onError)" to (colors.paper to colors.danger),
        )
        pairs.forEach { (name, pair) ->
            val ratio = contrastRatio(pair.first, pair.second)
            assertTrue("$name contrast $ratio < 4.5", ratio >= 4.5)
        }
    }

    private fun contrastRatio(a: Color, b: Color): Double {
        val la = a.luminance() + 0.05
        val lb = b.luminance() + 0.05
        return maxOf(la, lb) / minOf(la, lb)
    }
}
