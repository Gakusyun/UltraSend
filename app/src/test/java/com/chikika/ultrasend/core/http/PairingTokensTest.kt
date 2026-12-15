package com.chikika.ultrasend.core.http

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingTokensTest {
    @Test
    fun tokenIsUrlSafeAndHighEntropy() {
        val token = newPairingToken()
        assertEquals(43, token.length)
        assertFalse(token.contains("="))
        assertFalse(token.contains("+"))
        assertFalse(token.contains("/"))
        assertFalse(token == newPairingToken())
    }

    @Test
    fun tokensAreSingleUse() {
        val tokens = OneTimeTokens()
        val token = newPairingToken()
        assertTrue(tokens.consume(token))
        assertFalse(tokens.consume(token))
        assertFalse(tokens.consume("short"))
    }

    @Test
    fun sessionCookieIsHttpOnlyWithoutSecure() {
        val cookie = sessionCookie("ultrasend_session", "abc", 60)
        assertTrue(cookie.startsWith("Set-Cookie: ultrasend_session=abc;"))
        assertTrue(cookie.contains("Path=/"))
        assertTrue(cookie.contains("Max-Age=60"))
        assertTrue(cookie.contains("HttpOnly"))
        assertTrue(cookie.contains("SameSite=Lax"))
        // Plain-HTTP pages cannot use Secure cookies.
        assertFalse(cookie.contains("Secure"))
    }
}
