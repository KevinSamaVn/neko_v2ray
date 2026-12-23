package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AppBackgroundTest {
    @Test
    fun `only https links to picture files are taken`() {
        val expected = mapOf(
            "https://img.upanh.moe/ch5V8TT3/2883.png" to true,
            "  https://example.com/a/B.JPG " to true,
            "https://example.com/cat.gif?size=1" to true,
            "http://example.com/a.png" to false,
            "https://example.com/a.html" to false,
            "https://example.com/" to false,
            "file:///sdcard/a.png" to false,
            "" to false,
        )
        assertEquals(expected, expected.keys.associateWith(AppBackground::isImageLink))
    }
}
