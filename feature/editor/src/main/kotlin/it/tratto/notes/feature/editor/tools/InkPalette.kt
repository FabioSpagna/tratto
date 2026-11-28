package it.tratto.notes.feature.editor.tools

import androidx.annotation.StringRes
import it.tratto.notes.feature.editor.R

/** A named ink color; [nameRes] is the accessible, localized name of the swatch. */
data class InkColor(val argb: Int, @param:StringRes val nameRes: Int)

/** Curated palette from docs/DESIGN.md, readable on light paper and on "carta notte". */
object InkPalette {
    const val BLACK = 0xFF1A1A1A.toInt()

    val inks = listOf(
        InkColor(BLACK, R.string.color_black),
        InkColor(0xFF5F5E5A.toInt(), R.string.color_graphite),
        InkColor(0xFF1F4FB5.toInt(), R.string.color_blue),
        InkColor(0xFFC2362F.toInt(), R.string.color_red),
        InkColor(0xFF2E7D4F.toInt(), R.string.color_green),
        InkColor(0xFFD9822B.toInt(), R.string.color_orange),
        InkColor(0xFF6B3FA0.toInt(), R.string.color_purple),
        InkColor(0xFF7A4B2A.toInt(), R.string.color_brown),
    )

    /** Highlighters at ~35% opacity; they are drawn under the ink. */
    val highlighters = listOf(
        InkColor(0x59F5D90A, R.string.color_yellow),
        InkColor(0x597BE07B, R.string.color_light_green),
        InkColor(0x59F58FB8, R.string.color_pink),
        InkColor(0x597CC7F2, R.string.color_light_blue),
    )

    /** [argb] at the highlighters' opacity. */
    fun asHighlighter(argb: Int): Int = (argb and 0x00FFFFFF) or HIGHLIGHTER_ALPHA

    private const val HIGHLIGHTER_ALPHA = 0x59000000

    /** Localized name of a palette color, or null for a custom color. */
    @StringRes
    fun nameOf(argb: Int): Int? = (inks + highlighters).firstOrNull { it.argb == argb }?.nameRes
}
