package it.tratto.notes.core.model

/**
 * Hybrid logical clock (docs/SYNC.md): wall-clock milliseconds in the high 48 bits and a counter in the low 16 bits.
 * Timestamps are strictly increasing on this device even if the wall clock goes backwards, and [receive] keeps them
 * ahead of timestamps seen from other devices. Thread-safe.
 */
class HybridClock(private val wallMillis: () -> Long = System::currentTimeMillis) {
    private var last = 0L

    @Synchronized
    fun now(): Long {
        val physical = wallMillis() shl COUNTER_BITS
        last = if (physical > last) physical else last + 1
        return last
    }

    /** Advances past a timestamp received from another device. */
    @Synchronized
    fun receive(remote: Long) {
        if (remote > last) last = remote
    }

    companion object {
        const val COUNTER_BITS = 16

        fun millisOf(hlc: Long): Long = hlc ushr COUNTER_BITS
    }
}
