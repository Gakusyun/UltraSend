package com.chikika.ultrasend.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {

    @Test
    fun formatBytesUsesBinaryUnits() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("1023 B", formatBytes(1023))
        assertEquals("1 KB", formatBytes(1024))
        assertEquals("2 KB", formatBytes(1536))
        assertEquals("100 KB", formatBytes(102_400))
        assertEquals("1.0 MB", formatBytes(1024L * 1024))
        assertEquals("2.5 GB", formatBytes((2.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun sanitizeFileNameStripsPathSeparatorsAndControls() {
        assertEquals("a_b_c.txt", sanitizeFileName("a/b\\c.txt"))
        assertEquals("file.txt", sanitizeFileName("  file.txt  "))
        assertEquals("ab", sanitizeFileName("a\u0000b"))
    }

    @Test
    fun sanitizeFileNameFallsBackForEmptyNames() {
        val cleaned = sanitizeFileName("\u0000\u0001")
        assert(cleaned.startsWith("file_")) { "unexpected fallback: $cleaned" }
    }

    @Test
    fun sanitizeFileNameTruncatesLongNames() {
        val cleaned = sanitizeFileName("x".repeat(500))
        assertEquals(180, cleaned.length)
    }
}
