package com.chikika.ultrasend.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class DownloadSessionRegistryTest {
    private val files = mapOf("f1" to FileDto("f1", "a.txt", 1))

    @Test
    fun keepsOneSessionPerClientIp() {
        var now = 0L
        val registry = DownloadSessionRegistry { now }
        registry.prepare("10.0.0.1", "session-a", files)
        registry.prepare("10.0.0.2", "session-b", files)
        assertEquals(2, registry.size)

        registry.prepare("10.0.0.1", "session-c", files)
        assertEquals(2, registry.size)
        assertNull(registry.get("session-a", "10.0.0.1"))
        assertNotNull(registry.get("session-c", "10.0.0.1"))
    }

    @Test
    fun approvedSessionCanBeReusedOnlyBySameIp() {
        val registry = DownloadSessionRegistry { 1_000L }
        val session = registry.prepare("10.0.0.1", null, files)

        val reused = registry.findApproved(session.sessionId, "10.0.0.1")
        assertNotNull(reused)
        assertSame(session, reused)
        assertNull(registry.findApproved(session.sessionId, "10.0.0.2"))
        assertNull(registry.findApproved(null, "10.0.0.1"))
        assertNull(registry.findApproved("unknown", "10.0.0.1"))
    }

    @Test
    fun expiredSessionsArePruned() {
        var now = 0L
        val registry = DownloadSessionRegistry { now }
        registry.prepare("10.0.0.1", null, files)
        now = 100_001L
        registry.pruneExpired(100_000L)
        assertEquals(0, registry.size)
    }

    @Test
    fun usesRequestedSessionIdWhenProvided() {
        val registry = DownloadSessionRegistry { 1L }
        val session = registry.prepare("10.0.0.1", "client-session", files)
        assertEquals("client-session", session.sessionId)
        assertNotNull(registry.get("client-session", "10.0.0.1"))
    }
}
