package com.v2ray.ang.ui

import com.google.gson.JsonParser
import com.v2ray.ang.ui.mobile.tour.Speech
import com.v2ray.ang.ui.mobile.tour.TourStep
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class TourTest {
    private val art = JsonParser.parseString(File("src/main/assets/neko_tour.json").readText()).asJsonObject

    @Test
    fun `icons take one place in the text`() {
        val speech = Speech.parse("{paw} Chào {heart}!")
        assertEquals("\uFFFC Chào \uFFFC!", speech.text)
        assertEquals(listOf(0 to "paw", 7 to "heart"), speech.icons)
        assertTrue(speech.isSpoken(0))
        assertFalse(speech.isSpoken(1))
        assertEquals("a", Speech.parse("a").plain)
        assertEquals(1, Speech.parse("e\u0302\u0301").length)
    }

    @Test
    fun `every pose, face and icon has been drawn`() {
        val neko = art.getAsJsonObject("neko")
        TourStep.entries.forEach {
            assertTrue(neko.getAsJsonObject("poses").has(it.pose), it.pose)
            assertTrue(neko.getAsJsonObject("faces").has(it.face), it.face)
        }
        for (folder in listOf("values", "values-vi")) {
            val lines = File("src/main/res/$folder/strings.xml").readLines().filter { "\"tour_" in it }
            assertEquals(2 * TourStep.entries.size + 2, lines.size)
            lines.flatMap { Regex("\\{(\\w+)\\}").findAll(it) }.forEach {
                assertTrue(art.getAsJsonObject("icons").has(it.groupValues[1]), it.value)
            }
        }
    }
}
