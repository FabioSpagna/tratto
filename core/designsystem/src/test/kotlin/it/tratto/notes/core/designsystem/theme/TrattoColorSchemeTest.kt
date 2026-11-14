package it.tratto.notes.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DESIGN.md: the interface is monochrome, no dynamic color, no tonal tint. Every Material color role must map
 * to a Tratto token, so no stock Material purple can leak into components (snackbar actions, containers, ...).
 *
 * ColorScheme getters are inline-class mangled (`getPrimary-0d7_KjU`) and return the packed Color as a Long,
 * so the roles are enumerated through reflection to catch roles added by future Material versions.
 */
class TrattoColorSchemeTest {

    private fun ColorScheme.roles(): Map<String, Color> = ColorScheme::class.java.methods
        .filter { it.parameterCount == 0 && it.returnType == Long::class.javaPrimitiveType && it.name.startsWith("get") }
        .associate { it.name.substringAfter("get").substringBefore('-') to Color((it.invoke(this) as Long).toULong()) }

    private fun TrattoColors.tokens() = setOf(paper, paperAlt, ink, inkMuted, hairline, accent, danger)

    @Test
    fun surfaceTint_isTransparent_soNoTonalElevationTint() {
        assertEquals(Color.Transparent, trattoColorScheme(LightTrattoColors, dark = false).surfaceTint)
        assertEquals(Color.Transparent, trattoColorScheme(DarkTrattoColors, dark = true).surfaceTint)
    }

    @Test
    fun lightScheme_everyRole_isATrattoToken() = assertMonochrome(LightTrattoColors, dark = false)

    @Test
    fun darkScheme_everyRole_isATrattoToken() = assertMonochrome(DarkTrattoColors, dark = true)

    private fun assertMonochrome(colors: TrattoColors, dark: Boolean) {
        val roles = trattoColorScheme(colors, dark).roles()
        assertTrue("no color roles found via reflection", roles.size > 20)
        val allowed = colors.tokens() + Color.Transparent
        val leaking = roles.filterKeys { it != "Scrim" }.filterValues { it !in allowed }
        assertTrue("roles not mapped to Tratto tokens: ${leaking.keys.sorted()}", leaking.isEmpty())
    }
}
