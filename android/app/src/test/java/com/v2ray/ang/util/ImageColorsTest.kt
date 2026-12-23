package com.v2ray.ang.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ImageColorsTest {
    @Test
    fun `grey pictures have no colour of their own`() {
        assertNull(ImageColors.dominant(IntArray(400) { val v = it % 256; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }))
    }

    @Test
    fun `the main colour keeps its hue`() {
        val blue = 0xFF2060E0.toInt()
        val seed = ImageColors.dominant(IntArray(400) { if (it % 5 == 0) 0xFFFFFFFF.toInt() else blue })
        assertNotNull(seed)
        assertEquals(ImageColors.toHsl(blue).h, ImageColors.toHsl(seed!!).h, 12f)
    }

    @Test
    fun `a wanted luminance is met for every hue`() {
        for (h in 0 until 360 step 15) for (y in listOf(0.05f, 0.2f, 0.5f, 0.8f)) {
            assertEquals(y, ImageColors.luminance(ImageColors.ofLuminance(h.toFloat(), 0.7f, y)), 0.02f, "hue $h")
        }
    }
}
