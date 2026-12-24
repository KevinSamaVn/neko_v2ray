package com.v2ray.ang.util

/** Bytes per second to and from the servers. */
data class Speed(val up: Long = 0, val down: Long = 0)

/** Turns growing byte totals into a speed. */
class SpeedMeter {
    private var last: LongArray? = null

    fun reset() {
        last = null
    }

    /** [timeMs] is when the totals were read. Null while there is nothing to compare them with. */
    fun update(timeMs: Long, up: Long, down: Long): Speed? {
        val before = last
        if (before != null && timeMs <= before[0]) return null
        last = longArrayOf(timeMs, up, down)
        // Smaller totals come from a service that was started again.
        if (before == null || up < before[1] || down < before[2]) return null
        val ms = timeMs - before[0]
        return Speed((up - before[1]) * 1000 / ms, (down - before[2]) * 1000 / ms)
    }
}
