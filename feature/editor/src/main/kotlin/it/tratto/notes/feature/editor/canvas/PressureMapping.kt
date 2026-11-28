package it.tratto.notes.feature.editor.canvas

import android.view.MotionEvent
import kotlin.math.pow

/**
 * The user's pressure curve (settings: soft / normal / hard) as pressure^[exponent]. Ink only sees the curved
 * pressure; the database keeps the raw one, so changing the curve redraws every stroke with it.
 */
internal class PressureMapping(val exponent: Float) {
    val isIdentity: Boolean get() = exponent == 1f

    fun map(pressure: Float): Float = if (isIdentity || pressure <= 0f) pressure else pressure.coerceAtMost(1f).pow(exponent)

    fun unmap(pressure: Float): Float = if (isIdentity || pressure <= 0f) pressure else pressure.coerceAtMost(1f).pow(1f / exponent)

    /**
     * A copy of [event] (history included) with curved pressure, for the wet stroke; the caller recycles it.
     * Returns [event] itself when the curve is the identity.
     */
    fun curved(event: MotionEvent): MotionEvent {
        if (isIdentity) return event
        val n = event.pointerCount
        val properties = Array(n) { MotionEvent.PointerProperties().also { p -> event.getPointerProperties(it, p) } }
        val coords = Array(n) { MotionEvent.PointerCoords() }
        fun fill(history: Int) = coords.forEachIndexed { i, c ->
            if (history < 0) event.getPointerCoords(i, c) else event.getHistoricalPointerCoords(i, history, c)
            c.pressure = map(c.pressure)
        }
        val firstTime = if (event.historySize > 0) event.getHistoricalEventTime(0) else event.eventTime
        fill(if (event.historySize > 0) 0 else -1)
        val copy = MotionEvent.obtain(
            event.downTime, firstTime, event.action, n, properties, coords, event.metaState, event.buttonState,
            event.xPrecision, event.yPrecision, event.deviceId, event.edgeFlags, event.source, event.flags,
        )
        for (h in 1 until event.historySize) {
            fill(h)
            copy.addBatch(event.getHistoricalEventTime(h), coords, event.metaState)
        }
        if (event.historySize > 0) {
            fill(-1)
            copy.addBatch(event.eventTime, coords, event.metaState)
        }
        return copy
    }

    /** Runs [block] with the curved event and recycles the copy afterwards. */
    inline fun <T> with(event: MotionEvent, block: (MotionEvent) -> T): T {
        val curved = curved(event)
        try {
            return block(curved)
        } finally {
            if (curved !== event) curved.recycle()
        }
    }
}
