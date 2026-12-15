package com.chikika.ultrasend.core

import com.chikika.ultrasend.core.http.AuditLog
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TlsConfigTest {
    @Test
    fun restrictsToSupportedTls12And13() {
        assertArrayEquals(
            arrayOf("TLSv1.3", "TLSv1.2"),
            Tls.allowedProtocols(arrayOf("SSLv3", "TLSv1.2", "TLSv1.3")),
        )
        assertArrayEquals(
            arrayOf("TLSv1.2"),
            Tls.allowedProtocols(arrayOf("TLSv1", "TLSv1.2")),
        )
        // Never produce an empty enabled set.
        assertArrayEquals(arrayOf("TLSv1"), Tls.allowedProtocols(arrayOf("TLSv1")))
    }

    @Test
    fun auditLogIsBounded() {
        val log = AuditLog(capacity = 2, clock = { 1L })
        log.record("10.0.0.1", "GET", "/a", 200)
        log.record("10.0.0.1", "POST", "/b", 403)
        log.record("10.0.0.2", "GET", "/c", 200, "detail")

        assertEquals(2, log.size)
        val snapshot = log.snapshot()
        assertEquals("/b", snapshot.first().path)
        assertEquals("/c", snapshot.last().path)
        assertEquals("10.0.0.2", snapshot.last().ip)
        assertEquals("detail", snapshot.last().detail)
    }
}
