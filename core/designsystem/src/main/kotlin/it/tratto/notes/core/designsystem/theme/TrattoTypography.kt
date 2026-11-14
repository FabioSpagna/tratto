package it.tratto.notes.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import it.tratto.notes.core.designsystem.R

// Bundled OFL variable fonts (the app is offline): serif for titles, sans for the interface.
private fun variableFont(resId: Int, weight: FontWeight) = Font(
    resId = resId,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

private val Serif = FontFamily(
    variableFont(R.font.source_serif_4_variable, FontWeight.Normal),
    variableFont(R.font.source_serif_4_variable, FontWeight.Medium),
)

private val Sans = FontFamily(
    variableFont(R.font.inter_variable, FontWeight.Normal),
    variableFont(R.font.inter_variable, FontWeight.Medium),
)

private fun TextStyle.serif() = copy(fontFamily = Serif, fontWeight = FontWeight.Normal)
private fun TextStyle.sans(weight: FontWeight = FontWeight.Normal) = copy(fontFamily = Sans, fontWeight = weight)

/** Only Regular and Medium weights; no forced uppercase (Material default buttons are not uppercase). */
internal fun trattoTypography(): Typography = with(Typography()) {
    Typography(
        displayLarge = displayLarge.serif(),
        displayMedium = displayMedium.serif(),
        displaySmall = displaySmall.serif(),
        headlineLarge = headlineLarge.serif(),
        headlineMedium = headlineMedium.serif(),
        headlineSmall = headlineSmall.serif(),
        titleLarge = titleLarge.serif(),
        titleMedium = titleMedium.sans(FontWeight.Medium),
        titleSmall = titleSmall.sans(FontWeight.Medium),
        bodyLarge = bodyLarge.sans(),
        bodyMedium = bodyMedium.sans(),
        bodySmall = bodySmall.sans(),
        labelLarge = labelLarge.sans(FontWeight.Medium),
        labelMedium = labelMedium.sans(FontWeight.Medium),
        labelSmall = labelSmall.sans(FontWeight.Medium),
    )
}
