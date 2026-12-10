package com.chikika.ultrasend.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FingerprintAlphabetTest {

    @Test
    fun combinedFingerprintIsSortedBeforeConcatenation() {
        val a = "A".repeat(64)
        val b = "B".repeat(64)
        assertEquals(a + b, combinedFingerprint(a, b))
        assertEquals(a + b, combinedFingerprint(b, a))
    }

    @Test
    fun producesSixteenIconsDeterministically() {
        val combined = "F".repeat(64) + "0".repeat(64)
        val first = fingerprintToIcons(combined)
        assertEquals(16, first.size)
        assertEquals(first, fingerprintToIcons(combined))
        assertNotEquals(first, fingerprintToIcons("E".repeat(64) + "0".repeat(64)))
    }

    @Test
    fun matchesLocalsendBase260Conversion() {
        // Cross-checked against LocalSend's fingerprintToIcons for this input:
        // SHA-256 first 16 bytes = 649e09ed0a79e037c82aacb3eecc611d
        val expected = listOf(79, 192, 52, 147, 59, 43, 210, 221, 172, 249, 17, 13, 130, 110, 134, 165)
        assertEquals(expected.map { iconAlphabet[it] }, fingerprintToIcons("A".repeat(64) + "B".repeat(64)))
    }
}
