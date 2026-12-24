package com.v2ray.ang.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SpeedMeterTest {
    @Test
    fun `speed is the growth per second`() {
        val meter = SpeedMeter()
        assertNull(meter.update(1000, 500, 5000))
        assertEquals(Speed(up = 100, down = 2000), meter.update(3000, 700, 9000))
        assertEquals(Speed(0, 0), meter.update(4000, 700, 9000))
    }

    @Test
    fun `a repeated answer or a restarted service gives no speed`() {
        val meter = SpeedMeter()
        meter.update(1000, 500, 5000)
        assertNull(meter.update(1000, 900, 9000))
        assertNull(meter.update(2000, 10, 20))
        assertEquals(Speed(10, 20), meter.update(3000, 20, 40))
        meter.reset()
        assertNull(meter.update(4000, 1000, 1000))
    }
}
