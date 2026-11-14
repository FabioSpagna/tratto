package it.tratto.notes.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * App theme. Fixed palette (no dynamic color), no tonal elevation: surfaces are paper / paperAlt
 * separated by hairlines. Primary is ink, so the "active" state is an ink/paper inversion;
 * the accent is tertiary and is reserved for selection and focus.
 */
@Composable
fun TrattoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkTrattoColors else LightTrattoColors
    CompositionLocalProvider(LocalTrattoColors provides colors) {
        MaterialTheme(
            colorScheme = colors.toColorScheme(darkTheme),
            typography = trattoTypography(),
            shapes = TrattoShapes,
            content = content,
        )
    }
}

/** Access to the Tratto tokens from composables: `TrattoTheme.colors.hairline`. */
object TrattoTheme {
    val colors: TrattoColors
        @Composable get() = LocalTrattoColors.current
}

private val TrattoShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(8.dp),
)

private fun TrattoColors.toColorScheme(dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = ink,
        onPrimary = paper,
        primaryContainer = paperAlt,
        onPrimaryContainer = ink,
        secondary = inkMuted,
        onSecondary = paper,
        secondaryContainer = paperAlt,
        onSecondaryContainer = ink,
        tertiary = accent,
        onTertiary = paper,
        background = paper,
        onBackground = ink,
        surface = paper,
        onSurface = ink,
        surfaceVariant = paperAlt,
        onSurfaceVariant = inkMuted,
        surfaceTint = Color.Transparent,
        surfaceBright = paper,
        surfaceDim = paperAlt,
        surfaceContainerLowest = paper,
        surfaceContainerLow = paper,
        surfaceContainer = paperAlt,
        surfaceContainerHigh = paperAlt,
        surfaceContainerHighest = paperAlt,
        inverseSurface = ink,
        inverseOnSurface = paper,
        outline = inkMuted,
        outlineVariant = hairline,
        error = danger,
        onError = paper,
        scrim = Color.Black.copy(alpha = 0.32f),
    )
}
