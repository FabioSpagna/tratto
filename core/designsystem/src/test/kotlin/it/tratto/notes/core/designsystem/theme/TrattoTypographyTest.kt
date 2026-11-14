package it.tratto.notes.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** DESIGN.md: serif titles, sans interface, only Regular and Medium weights. */
class TrattoTypographyTest {

    private val typography = trattoTypography()

    private fun Typography.titleStyles() = mapOf(
        "displayLarge" to displayLarge, "displayMedium" to displayMedium, "displaySmall" to displaySmall,
        "headlineLarge" to headlineLarge, "headlineMedium" to headlineMedium, "headlineSmall" to headlineSmall,
        "titleLarge" to titleLarge,
    )

    private fun Typography.uiStyles() = mapOf(
        "titleMedium" to titleMedium, "titleSmall" to titleSmall,
        "bodyLarge" to bodyLarge, "bodyMedium" to bodyMedium, "bodySmall" to bodySmall,
        "labelLarge" to labelLarge, "labelMedium" to labelMedium, "labelSmall" to labelSmall,
    )

    private val allStyles: Map<String, TextStyle> get() = typography.titleStyles() + typography.uiStyles()

    @Test
    fun everyStyle_usesOnlyRegularOrMedium() {
        allStyles.forEach { (name, style) ->
            assertTrue(
                "$name uses weight ${style.fontWeight}",
                style.fontWeight == FontWeight.Normal || style.fontWeight == FontWeight.Medium,
            )
        }
    }

    @Test
    fun everyStyle_hasBundledFontFamily() {
        allStyles.forEach { (name, style) -> assertNotNull("$name has no font family", style.fontFamily) }
    }

    @Test
    fun titles_shareSerifFamily_andUiSharesSansFamily() {
        val serif = typography.displayLarge.fontFamily
        val sans = typography.bodyLarge.fontFamily
        assertNotEquals("title and UI families must differ", serif, sans)
        typography.titleStyles().forEach { (name, style) -> assertEquals("$name is not serif", serif, style.fontFamily) }
        typography.uiStyles().forEach { (name, style) -> assertEquals("$name is not sans", sans, style.fontFamily) }
    }

    @Test
    fun sizes_matchMaterialScale() {
        val material = Typography()
        assertEquals(material.bodyLarge.fontSize, typography.bodyLarge.fontSize)
        assertEquals(material.displayMedium.fontSize, typography.displayMedium.fontSize)
        assertEquals(material.labelLarge.lineHeight, typography.labelLarge.lineHeight)
    }
}
