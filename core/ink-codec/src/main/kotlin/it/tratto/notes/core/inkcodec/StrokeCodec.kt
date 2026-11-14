package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.StrokePoints
import kotlin.math.PI
import kotlin.math.roundToInt

/**
 * Compact, versioned binary format for [StrokePoints] (stored in Room and in sync logs).
 *
 * Format v1:
 * ```
 * u8      version (= 1)
 * u8      flags: bit0 pressure, bit1 tilt, bit2 orientation
 * varint  point count
 * per point, every value delta-encoded against the previous point:
 *   zigzag varint  x * 10   (0.1 page-unit precision ≈ 0.02 mm)
 *   zigzag varint  y * 10
 *   varint         Δt ms    (times are non-decreasing)
 *   zigzag varint  pressure × 1023          (if flag)
 *   zigzag varint  tilt / (π/2) × 1023      (if flag)
 *   zigzag varint  orientation / 2π × 4095  (if flag)
 * ```
 * Typical size: 4–7 bytes per point instead of 28 for raw floats.
 */
object StrokeCodec {
    const val VERSION: Int = 1

    private const val FLAG_PRESSURE = 1
    private const val FLAG_TILT = 2
    private const val FLAG_ORIENTATION = 4
    private const val XY_SCALE = 10f
    private const val PRESSURE_SCALE = 1023f
    private const val TILT_SCALE = (1023 / (PI / 2)).toFloat()
    private const val ORIENTATION_SCALE = (4095 / (2 * PI)).toFloat()

    fun encode(points: StrokePoints): ByteArray {
        val out = ByteWriter(capacity = 8 + points.size * 7)
        out.writeByte(VERSION)
        out.writeByte(flagsOf(points))
        out.writeVarint(points.size.toLong())
        val channels = channelsOf(points)
        val previous = IntArray(channels.size)
        var previousTime = 0L
        for (i in 0 until points.size) {
            channels.forEachIndexed { c, channel ->
                val quantized = (channel.values[i] * channel.scale).roundToInt()
                out.writeZigZag(quantized - previous[c])
                previous[c] = quantized
                if (c == 1) { // after x and y: time
                    val time = points.timesMillis[i]
                    require(time >= previousTime) { "stroke times must be non-decreasing" }
                    out.writeVarint(time - previousTime)
                    previousTime = time
                }
            }
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): StrokePoints {
        val input = ByteReader(bytes)
        val version = input.readByte()
        if (version != VERSION) throw StrokeFormatException("unsupported stroke format version $version")
        val flags = input.readByte()
        val count = input.readVarint().toInt()
        if (count < 0 || count > bytes.size) throw StrokeFormatException("invalid point count $count")

        val xs = FloatArray(count)
        val ys = FloatArray(count)
        val times = LongArray(count)
        val pressures = if (flags and FLAG_PRESSURE != 0) FloatArray(count) else null
        val tilts = if (flags and FLAG_TILT != 0) FloatArray(count) else null
        val orientations = if (flags and FLAG_ORIENTATION != 0) FloatArray(count) else null
        val targets = listOfNotNull(
            xs to XY_SCALE, ys to XY_SCALE,
            pressures?.let { it to PRESSURE_SCALE },
            tilts?.let { it to TILT_SCALE },
            orientations?.let { it to ORIENTATION_SCALE },
        )
        val previous = IntArray(targets.size)
        var time = 0L
        for (i in 0 until count) {
            targets.forEachIndexed { c, (array, scale) ->
                previous[c] += input.readZigZag()
                array[i] = previous[c] / scale
                if (c == 1) {
                    time += input.readVarint()
                    times[i] = time
                }
            }
        }
        if (input.hasRemaining()) throw StrokeFormatException("trailing bytes after stroke data")
        return StrokePoints(xs, ys, times, pressures, tilts, orientations)
    }

    private class Channel(val values: FloatArray, val scale: Float)

    private fun channelsOf(points: StrokePoints) = listOfNotNull(
        Channel(points.xs, XY_SCALE),
        Channel(points.ys, XY_SCALE),
        points.pressures?.let { Channel(it, PRESSURE_SCALE) },
        points.tilts?.let { Channel(it, TILT_SCALE) },
        points.orientations?.let { Channel(it, ORIENTATION_SCALE) },
    )

    private fun flagsOf(points: StrokePoints): Int =
        (if (points.pressures != null) FLAG_PRESSURE else 0) or
            (if (points.tilts != null) FLAG_TILT else 0) or
            (if (points.orientations != null) FLAG_ORIENTATION else 0)
}

class StrokeFormatException(message: String) : IllegalArgumentException(message)
