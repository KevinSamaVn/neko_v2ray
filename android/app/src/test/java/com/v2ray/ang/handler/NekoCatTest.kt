package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.security.MessageDigest

class NekoCatTest {
    /** The hashes come from the drawing code of the website. */
    @Test
    fun `draws the cat of the website`() = mapOf(
        "0123456789ab" to "d94882ba68c5e449", "abc123" to "f1962305e3d60e9f", "ffeeddccbbaa" to "018ca012460f6cac", "neko" to "8ffbb0c2d4742ebd",
        "a1b2c3d4e5f6" to "bdcd10b60a1ff9aa", "000000000000" to "0ebe7291a77359f8", "x9" to "d2b6763a0837175d", "deadbeef0000" to "7fdd8c6eed501e00",
    ).forEach { (seed, expected) ->
        val text = NekoCat.draw(seed).joinToString("") { "#%06x".format(it and 0xffffff) }
        val hash = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(expected, hash.take(16), seed)
    }
}
