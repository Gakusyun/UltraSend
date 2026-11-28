package com.chikika.ultrasend.core.http

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniHttpTest {

    @Test
    fun parseQueryDecodesAndSkipsMalformedParts() {
        val query = "a=1&b=hello%20world&broken&=noKey&empty="
        assertEquals(
            mapOf("a" to "1", "b" to "hello world", "empty" to ""),
            parseQuery(query),
        )
    }

    @Test
    fun parseQueryHandlesBlankInput() {
        assertTrue(parseQuery("").isEmpty())
        assertTrue(parseQuery("   ").isEmpty())
    }

    @Test
    fun parseCookiesKeepsFirstValuePerName() {
        assertEquals(
            mapOf("ultrasend_client" to "abc", "theme" to "dark"),
            parseCookies("ultrasend_client=abc; theme=dark"),
        )
        assertTrue(parseCookies(null).isEmpty())
        assertTrue(parseCookies("  ").isEmpty())
    }

    @Test
    fun sanitizeMimeRejectsHeaderBreaks() {
        assertEquals("text/plain", sanitizeMime("text/plain"))
        assertEquals("application/octet-stream", sanitizeMime("text/plain\r\nX-Evil: 1"))
        assertEquals("application/octet-stream", sanitizeMime("noslash"))
    }

    @Test
    fun reasonCoversStatusesUsedByTheServers() {
        assertEquals("OK", reason(200))
        assertEquals("Payload Too Large", reason(413))
        assertEquals("Insufficient Storage", reason(507))
        assertEquals("Status", reason(418))
    }
}
