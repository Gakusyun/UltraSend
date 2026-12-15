package com.chikika.ultrasend.core.http

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestRateLimiterTest {
    @Test
    fun enforcesPerAddressWindow() {
        var now = 0L
        val limiter = RequestRateLimiter(maxPerMinute = 2, windowMs = 1_000L, clock = { now })

        assertTrue(limiter.allow("10.0.0.1"))
        assertTrue(limiter.allow("10.0.0.1"))
        assertFalse(limiter.allow("10.0.0.1"))
        // A different address has its own window.
        assertTrue(limiter.allow("10.0.0.2"))
        // The window rolls over.
        now = 1_001L
        assertTrue(limiter.allow("10.0.0.1"))
    }

    @Test
    fun failureCounterIsPerAddressAndResettable() {
        val limiter = RequestRateLimiter(clock = { 0L })
        assertEquals(1, limiter.failCount("10.0.0.1"))
        assertEquals(2, limiter.failCount("10.0.0.1"))
        assertEquals(1, limiter.failCount("10.0.0.2"))
        assertEquals(2, limiter.failedCount("10.0.0.1"))

        limiter.resetFailures("10.0.0.1")
        assertEquals(0, limiter.failedCount("10.0.0.1"))
    }
}
