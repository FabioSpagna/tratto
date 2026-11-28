package it.tratto.notes.core.format

/**
 * Reads the points of an SVG path `d` attribute drawn by other programs: every command's end point, absolute
 * (curves are reduced to their end points, enough to keep a hand-drawn stroke recognizable).
 */
internal object SvgPath {
    private val TOKEN = Regex("[MmLlHhVvCcSsQqTtAaZz]|-?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?")

    /** x0, y0, x1, y1, ... */
    fun points(d: String): List<Float> {
        val tokens = TOKEN.findAll(d).map { it.value }.toList()
        val out = mutableListOf<Float>()
        var i = 0
        var command = 'M'
        var x = 0f
        var y = 0f
        var startX = 0f
        var startY = 0f
        fun number() = tokens[i++].toFloat()
        while (i < tokens.size) {
            if (tokens[i][0].isLetter()) command = tokens[i++][0]
            val relative = command.isLowerCase()
            fun point(nx: Float, ny: Float) {
                x = if (relative) x + nx else nx
                y = if (relative) y + ny else ny
                out += x
                out += y
            }
            when (command.uppercaseChar()) {
                'M' -> {
                    point(number(), number())
                    startX = x
                    startY = y
                    command = if (relative) 'l' else 'L' // further pairs after a move are lines
                }
                'L', 'T' -> point(number(), number())
                'H' -> { val v = number(); x = if (relative) x + v else v; out += x; out += y }
                'V' -> { val v = number(); y = if (relative) y + v else v; out += x; out += y }
                'C' -> { repeat(4) { number() }; point(number(), number()) }
                'S', 'Q' -> { repeat(2) { number() }; point(number(), number()) }
                'A' -> { repeat(5) { number() }; point(number(), number()) }
                'Z' -> {
                    x = startX
                    y = startY
                    out += x
                    out += y
                    if (i < tokens.size && !tokens[i][0].isLetter()) i++ // a stray number after Z: skip it
                }
                else -> i++
            }
        }
        return out
    }
}
