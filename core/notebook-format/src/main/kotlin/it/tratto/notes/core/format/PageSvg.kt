package it.tratto.notes.core.format

import it.tratto.notes.core.inkcodec.StrokeCodec
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.core.model.ToolType
import java.util.Base64
import kotlin.math.roundToInt
import java.util.Locale
import java.util.UUID
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

/**
 * A page's handwriting as SVG (docs/SYNC.md): standard paths any program shows, plus the exact samples Tratto
 * needs in `tratto:` attributes. Strokes drawn with other programs (no Tratto data) are read as ink.
 */
object PageSvg {
    const val NS = "https://tratto.app/ns/1"
    private const val SVG_NS = "http://www.w3.org/2000/svg"

    fun encode(width: Float, height: Float, strokes: List<Stroke>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine(
            """<svg xmlns="$SVG_NS" xmlns:tratto="$NS" width="${mm(width)}mm" height="${mm(height)}mm" viewBox="0 0 ${num(width)} ${num(height)}">""",
        )
        // Highlighters under the ink, as Tratto draws them.
        strokes.sortedWith(compareBy({ !it.tool.drawnUnderInk }, { it.z })).forEach { appendLine("  " + path(it)) }
        appendLine("</svg>")
    }

    private fun path(s: Stroke): String {
        val p = s.points
        val d = buildString {
            for (i in 0 until p.size) append(if (i == 0) "M " else " L ").append(num(p.xs[i])).append(' ').append(num(p.ys[i]))
            if (p.size == 1) append(" L ").append(num(p.xs[0])).append(' ').append(num(p.ys[0])) // a dot stays visible
        }
        val alpha = (s.colorArgb ushr 24) and 0xFF
        val opacity = if (alpha == 0xFF) "" else """ stroke-opacity="${num(alpha / 255f)}""""
        val cap = if (s.tool == ToolType.HIGHLIGHTER) "square" else "round"
        return """<path id="s-${s.id.value}" d="$d" fill="none" stroke="${NotebookJson.hexOf(s.colorArgb)}"$opacity""" +
            """ stroke-width="${s.size}" stroke-linecap="$cap" stroke-linejoin="round"""" +
            """ tratto:tool="${s.tool.name}" tratto:color="#%08X" tratto:z="${s.z}" tratto:created="${s.createdAtMillis}"""".format(s.colorArgb) +
            """ tratto:points="${Base64.getEncoder().encodeToString(StrokeCodec.encode(p))}"/>"""
    }

    /**
     * The strokes of [svg] on [pageId], in drawing order. Paths without Tratto data get a new id (or one derived
     * from their own id, so that reading the same file twice gives the same strokes), and normal pressure.
     */
    fun decode(svg: String, pageId: PageId): List<Stroke> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) // no external entities
        }
        val document = factory.newDocumentBuilder().parse(InputSource(svg.reader()))
        val elements = (document.getElementsByTagNameNS(SVG_NS, "path").toList() + document.getElementsByTagNameNS(SVG_NS, "polyline").toList())
        return elements.mapIndexedNotNull { index, element -> strokeOf(element, pageId, index) }.sortedBy { it.z }
    }

    private fun strokeOf(e: Element, pageId: PageId, index: Int): Stroke? {
        val stroke = e.getAttribute("stroke").ifEmpty { e.styleOf("stroke") }
        if (stroke == "none") return null
        val tratto = e.getAttributeNS(NS, "points")
        val points = if (tratto.isNotEmpty()) {
            runCatching { StrokeCodec.decode(Base64.getDecoder().decode(tratto)) }.getOrNull()
        } else {
            null
        } ?: foreignPoints(e) ?: return null
        val opacity = e.getAttribute("stroke-opacity").ifEmpty { e.styleOf("stroke-opacity") }.toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
        val rgb = colorOf(stroke) ?: BLACK
        // The exact ARGB when Tratto wrote it (an edited colour elsewhere wins: it no longer matches stroke=).
        val exact = e.getAttributeNS(NS, "color").removePrefix("#").toLongOrNull(16)?.toInt()?.takeIf { it and 0xFFFFFF == rgb }
        val color = exact ?: ((opacity * 255).roundToInt() shl 24) or (rgb and 0xFFFFFF)
        val tool = ToolType.entries.firstOrNull { it.name == e.getAttributeNS(NS, "tool") }
            ?: if (opacity < 1f) ToolType.HIGHLIGHTER else ToolType.FINELINER
        return Stroke(
            id = idOf(e.getAttribute("id"), pageId, index),
            pageId = pageId,
            tool = tool,
            colorArgb = color,
            size = e.getAttribute("stroke-width").ifEmpty { e.styleOf("stroke-width") }.removeSuffix("px").toFloatOrNull() ?: DEFAULT_SIZE,
            points = points,
            createdAtMillis = e.getAttributeNS(NS, "created").toLongOrNull() ?: 0L,
            z = e.getAttributeNS(NS, "z").toDoubleOrNull() ?: index.toDouble(),
        )
    }

    /** "s-<uuid>" is Tratto's; any other id (or none) maps to a stable id for this file and position. */
    private fun idOf(id: String, pageId: PageId, index: Int): StrokeId {
        runCatching { return StrokeId(UUID.fromString(id.removePrefix("s-"))) }
        return StrokeId(UUID.nameUUIDFromBytes("${pageId.value}/$id/$index".toByteArray()))
    }

    /** Points of a path or polyline drawn elsewhere: the end point of every segment (curves are approximated). */
    private fun foreignPoints(e: Element): StrokePoints? {
        val coords = if (e.localName == "polyline") {
            e.getAttribute("points").split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
        } else {
            runCatching { SvgPath.points(e.getAttribute("d")) }.getOrDefault(emptyList()) // a broken path is skipped
        }
        if (coords.size < 2) return null
        val n = coords.size / 2
        return StrokePoints(FloatArray(n) { coords[2 * it] }, FloatArray(n) { coords[2 * it + 1] }, LongArray(n) { it * FOREIGN_STEP_MS })
    }

    private fun Element.styleOf(property: String): String =
        getAttribute("style").split(';').map { it.split(':', limit = 2) }.firstOrNull { it[0].trim() == property }?.getOrNull(1)?.trim().orEmpty()

    private fun colorOf(value: String): Int? = when {
        value.startsWith("#") && value.length == 4 -> value.drop(1).map { "$it$it" }.joinToString("").toIntOrNull(16)
        value.startsWith("#") -> value.drop(1).take(6).toIntOrNull(16)
        else -> NAMED[value.lowercase(Locale.ROOT)]
    }

    private fun org.w3c.dom.NodeList.toList(): List<Element> = (0 until length).map { item(it) as Element }

    private fun num(v: Float): String = if (v == v.toInt().toFloat()) v.toInt().toString() else "%.2f".format(Locale.ROOT, v).trimEnd('0').trimEnd('.')
    private fun mm(units: Float): String = num(units / UNITS_PER_MM)

    private const val UNITS_PER_MM = 1000f / 210f
    private const val DEFAULT_SIZE = 2.5f
    private const val FOREIGN_STEP_MS = 8L
    private const val BLACK = 0x1A1A1A
    private val NAMED = mapOf("black" to 0x000000, "red" to 0xFF0000, "blue" to 0x0000FF, "green" to 0x008000, "white" to 0xFFFFFF, "gray" to 0x808080, "grey" to 0x808080)
}
