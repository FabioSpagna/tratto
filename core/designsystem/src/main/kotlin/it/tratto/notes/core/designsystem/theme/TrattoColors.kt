package it.tratto.notes.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * UI color tokens from docs/DESIGN.md. The interface is monochrome: color belongs to the ink only.
 */
@Immutable
data class TrattoColors(
    val paper: Color,
    val paperAlt: Color,
    val ink: Color,
    val inkMuted: Color,
    val hairline: Color,
    val accent: Color,
    val danger: Color,
)

val LightTrattoColors = TrattoColors(
    paper = Color(0xFFF7F5F0),
    paperAlt = Color(0xFFEFECE5),
    ink = Color(0xFF1A1A1A),
    inkMuted = Color(0xFF6B6862),
    hairline = Color(0xFFD9D5CC),
    accent = Color(0xFF1E3A8A),
    danger = Color(0xFF9B2C2C),
)

/** "Carta notte" dark scheme. */
val DarkTrattoColors = TrattoColors(
    paper = Color(0xFF1C1B19),
    paperAlt = Color(0xFF262522),
    ink = Color(0xFFECE9E2),
    inkMuted = Color(0xFFA29E96),
    hairline = Color(0xFF3A3833),
    accent = Color(0xFF8FA8E8),
    danger = Color(0xFFE59A9A),
)

val LocalTrattoColors = staticCompositionLocalOf { LightTrattoColors }
