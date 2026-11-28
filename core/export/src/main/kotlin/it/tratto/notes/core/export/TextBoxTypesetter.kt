package it.tratto.notes.core.export

import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.text.style.LineHeightSpan
import android.text.style.RelativeSizeSpan
import it.tratto.notes.core.model.Markdown
import it.tratto.notes.core.model.MdStyle
import it.tratto.notes.core.model.Ruling
import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.Words
import kotlin.math.roundToInt

/** Laid-out size of a text box in page units (how much of the page its text covers). */
interface TextBoxMetrics {
    fun height(box: TextBox): Float

    /** Width of the longest laid-out line (≤ the box width). */
    fun textWidth(box: TextBox): Float

    /** Every word of the box where it is laid out (page units), in reading order. */
    fun words(box: TextBox): List<PlacedWord>
}

/**
 * A word of a text box: [occurrence] counts the same word before it in the box; [bounds] in page units;
 * [shown] = its characters in the text as laid out (markdown markers hidden).
 */
data class PlacedWord(val word: String, val occurrence: Int, val bounds: Bounds, val shown: IntRange)

/**
 * Lays out a text box's markdown as it appears on the page and in the PDF (markers hidden, headings larger,
 * bold through the variable font's weight axis). Same result everywhere, so the editor and the export match.
 */
class TextBoxTypesetter(typeface: Typeface?) : TextBoxMetrics {

    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.typeface = typeface }

    fun layout(box: TextBox, color: Int): StaticLayout {
        val styled = Markdown.render(box.text)
        val text = SpannableString(styled.text)
        styled.spans.forEach { span ->
            styleSpan(span.style)?.let { text.setSpan(it, span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            if (span.style == MdStyle.HEADING1 || span.style == MdStyle.HEADING2) {
                text.setSpan(RelativeSizeSpan(headingScale(span.style)), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        val descent = Ruling.descent(box.fontSize).roundToInt()
        var start = 0
        styled.text.split('\n').forEach { paragraph ->
            val end = (start + paragraph.length + 1).coerceAtMost(text.length)
            val heading = styled.spans.any { it.style == MdStyle.HEADING1 && it.start >= start && it.start < end }
            if (end > start) text.setSpan(RowSpan(if (heading) 2 else 1, descent), start, end, Spanned.SPAN_PARAGRAPH)
            start = end
        }
        val linePaint = TextPaint(paint).apply {
            textSize = box.fontSize
            this.color = color
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, linePaint, box.width.toInt().coerceAtLeast(1))
            .setIncludePad(false)
            .setUseLineSpacingFromFallbacks(false)
            .build()
    }

    /**
     * Every line exactly [rows] rulings tall, counted from the box top so rounding never drifts, with the baseline
     * [descent] above the row bottom: on lined paper the baseline sits on the ruled line ([Ruling]).
     */
    private class RowSpan(private val rows: Int, private val descent: Int) : LineHeightSpan {
        override fun chooseHeight(text: CharSequence, start: Int, end: Int, spanstartv: Int, lineTop: Int, fm: Paint.FontMetricsInt) {
            val row = (lineTop / Ruling.SPACING).roundToInt()
            val bottom = ((row + rows) * Ruling.SPACING).roundToInt()
            fm.descent = descent
            fm.bottom = descent
            fm.ascent = descent - (bottom - lineTop)
            fm.top = fm.ascent
        }
    }

    override fun height(box: TextBox): Float = layout(box, 0).height.toFloat()

    override fun textWidth(box: TextBox): Float = layout(box, 0).let { l -> (0 until l.lineCount).maxOfOrNull { l.getLineWidth(it) } ?: 0f }

    override fun words(box: TextBox): List<PlacedWord> = wordsIn(layout(box, 0), box)

    /**
     * Words of an already laid-out [box] (the editor keeps its layouts cached); with [Words.PIECE] instead of the
     * default pattern, every written piece (numbers, symbols, punctuation too), as the eraser sees them.
     */
    fun wordsIn(layout: StaticLayout, box: TextBox, pattern: Regex = Words.PATTERN): List<PlacedWord> {
        val text = layout.text.toString()
        val seen = HashMap<String, Int>()
        return pattern.findAll(text).toList().map { match ->
            val range = match.range
            val line = layout.getLineForOffset(range.first)
            val left = layout.getPrimaryHorizontal(range.first)
            val end = range.last + 1
            val right = if (layout.getLineForOffset(end) == line && end < text.length) layout.getPrimaryHorizontal(end) else layout.getLineRight(line)
            val occurrence = seen.merge(match.value, 1, Int::plus)!! - 1
            PlacedWord(
                match.value, occurrence,
                Bounds(box.x + left, box.y + layout.getLineTop(line), box.x + right, box.y + layout.getLineBaseline(line).toFloat()),
                range,
            )
        }
    }

    private fun styleSpan(style: MdStyle): MetricAffectingSpan? = when (style) {
        MdStyle.BOLD -> WeightSpan(BOLD_WEIGHT, italic = false)
        MdStyle.ITALIC -> WeightSpan(null, italic = true)
        MdStyle.HEADING1, MdStyle.HEADING2 -> WeightSpan(HEADING_WEIGHT, italic = false)
        MdStyle.BULLET, MdStyle.MARKUP -> null
    }

    /** Weight via the 'wght' axis of the bundled variable font; italic as a slant (Inter has no italic axis). */
    private class WeightSpan(private val weight: Int?, private val italic: Boolean) : MetricAffectingSpan() {
        override fun updateMeasureState(paint: TextPaint) = apply(paint)

        override fun updateDrawState(paint: TextPaint) = apply(paint)

        private fun apply(paint: TextPaint) {
            weight?.let { paint.fontVariationSettings = "'wght' $it" }
            if (italic) paint.textSkewX = ITALIC_SKEW
        }
    }

    companion object {
        const val BOLD_WEIGHT = 700
        const val HEADING_WEIGHT = 650
        const val ITALIC_SKEW = -0.2f

        fun headingScale(style: MdStyle): Float = when (style) {
            MdStyle.HEADING1 -> 1.6f
            MdStyle.HEADING2 -> 1.3f
            else -> 1f
        }
    }
}
