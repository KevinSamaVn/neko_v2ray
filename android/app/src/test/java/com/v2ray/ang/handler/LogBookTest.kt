package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class LogBookTest {
    private fun go(second: Int, text: String) = "2026-12-26 04:32:%02d.187 I/GoLog   ( 4242): 2026/12/26 04:32:%02d.1 $text".format(second, second)

    private val lines = listOf(
        "--------- beginning of main",
        go(1, "from tcp:10.0.0.2:4000 accepted tcp:timeout.example.com:443 [socks -> proxy]"),
        go(2, "[Warning] [123] app/proxyman/outbound: failed to process > dial tcp 1.2.3.4:443: i/o timeout"),
        go(3, "from tcp:10.0.0.2:4001 accepted tcp:b.example.com:443 [socks -> proxy]"),
        go(4, "[Warning] [77] app/proxyman/outbound: failed to process > dial tcp 5.6.7.8:80: i/o timeout"),
        go(5, "[Info] transport failed to do something"),
        "2026-12-26 04:32:06.000 E/org.nekovpn.v2ray( 42): Failed to resolve",
        "2026-12-26 04:32:06.000 E/org.nekovpn.v2ray( 42): \tat a.b.C(D.kt:1)",
    )

    @Test
    fun errorsComeFirstAndSameOnesTogether() {
        val groups = LogBook.group(LogBook.parse(lines).asReversed())
        val errors = groups.filter { it.cause != null }
        assertEquals(listOf(LogCause.Name, LogCause.Timeout), errors.map { it.cause })
        assertEquals("Failed to resolve\n\tat a.b.C(D.kt:1)", errors[0].last.text)
        assertEquals(2, errors[1].messages.size)
        assertEquals(errors.size, groups.takeWhile { it.cause != null }.size)
        // Two connections, one row; a site with "timeout" in its name is no error.
        assertEquals(listOf(1, 2), groups.drop(2).map { it.messages.size }.sorted())
        assertEquals(groups.size, groups.map { it.key }.distinct().size)
    }

    @Test
    fun aThrownErrorBelongsToItsMessage() {
        val at = "2026-12-26 04:32:06.000 E/org.nekovpn.v2ray( 42): "
        val messages = LogBook.parse(
            listOf(
                at + "Failed to measure delay",
                at + "go.Universe\$proxyerror: Get \"https://a.example/\": i/o timeout",
                at + "\tat a.b.C(D.kt:1)",
                go(7, "[Warning] common/errors: This feature \"blackhole\" outbound is deprecated, will be removed soon"),
            )
        )
        assertEquals(listOf(true, false), messages.map { it.isError })
        assertEquals(LogCause.Timeout, LogCause.of(messages[0].text))
    }

    @Test
    fun whatHappensInNormalUseIsNoError() {
        val messages = LogBook.parse(
            listOf(
                "2026-12-26 19:44:09.000 W/System.err( 42): java.nio.file.AccessDeniedException: /data/bbkcore/theme/x",
                go(8, "[Warning] [1] app/proxyman/outbound: failed to process outbound traffic > read: connection reset by peer"),
                go(9, "[Warning] [2] app/proxyman/outbound: failed to process outbound traffic > dial tcp 1.2.3.4:443: connection refused"),
            )
        )
        assertEquals(listOf(false, false, true), messages.map { it.isError })
    }

    @Test
    fun namesTheCause() {
        assertEquals(LogCause.Refused, LogCause.of("dial tcp 1.2.3.4:80: connect: connection refused"))
        assertEquals(LogCause.Name, LogCause.of("lookup a.example: no such host"))
        assertEquals(LogCause.Cut, LogCause.of("proxy/vless: failed to transfer > EOF"))
        assertEquals(LogCause.Unknown, LogCause.of("something odd"))
    }

    @Test
    fun savesEachErrorOnceAndNothingElse(@TempDir dir: File) {
        val file = File(dir, "errors.log")
        LogBook.save(file, LogBook.parse(lines))
        LogBook.save(file, LogBook.parse(lines + go(9, "[Error] core: failed")))
        val saved = LogBook.parse(file.readLines())
        assertEquals(4, saved.size)
        assertTrue(saved.all { it.isError })
        // The system dropped its lines meanwhile: the saved ones are still there, newest first.
        val shown = LogBook.merge(saved, LogBook.parse(listOf(go(9, "[Error] core: failed"), go(10, "started"))))
        assertEquals(5, shown.size)
        assertFalse(shown.first().isError)
    }
}
