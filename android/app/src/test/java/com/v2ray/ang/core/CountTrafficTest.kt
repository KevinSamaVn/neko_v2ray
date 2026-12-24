package com.v2ray.ang.core

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CountTrafficTest {
    private fun counted(json: String) = JsonParser.parseString(json).asJsonObject.also(CoreConfigManager::countTraffic)

    private val on = """"system":{"statsOutboundUplink":true,"statsOutboundDownlink":true}"""

    @Test
    fun `a custom configuration always counts its traffic`() {
        assertEquals(JsonParser.parseString("""{"stats":{},"policy":{$on}}"""), counted("{}"))
    }

    @Test
    fun `the user's own policy is kept`() {
        assertEquals(
            JsonParser.parseString("""{"policy":{"levels":{"0":{"handshake":4}},$on},"stats":{}}"""),
            counted("""{"policy":{"levels":{"0":{"handshake":4}},"system":{"statsOutboundUplink":false}}}""")
        )
    }
}
