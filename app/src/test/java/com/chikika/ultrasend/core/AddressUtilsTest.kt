package com.chikika.ultrasend.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet6Address

class AddressUtilsTest {

    @Test
    fun bracketsIPv6ButNotIPv4() {
        assertEquals("192.168.4.5", formatHostForUrl("192.168.4.5"))
        assertEquals("[2001:db8::1]", formatHostForUrl("2001:db8::1"))
    }

    @Test
    fun encodesAndDecodesScopedHosts() {
        val encoded = formatHostForUrl("fe80::1%12")
        assertEquals("fe80--1s12.scoped.localsend.internal", encoded)
        val resolved = ScopedHostDns.lookup(encoded).single() as Inet6Address
        assertEquals(12, resolved.scopeId)
        assertTrue(resolved.address.contentEquals(java.net.InetAddress.getByName("fe80::1").address))
    }

    @Test
    fun ranksAddressesLikeLocalsend() {
        assertTrue(addressRank("2001:db8::1") > addressRank("192.168.4.5"))
        assertTrue(addressRank("192.168.4.5") > addressRank("fe80::1%12"))
        assertEquals(2, addressRank("fd00::1"))
    }

    @Test
    fun shortensIPv6ForDisplay() {
        assertEquals("::8578%12", shortenHost("fe80::6888:8aff:febd:8578%12"))
        assertEquals("192.168.4.5", shortenHost("192.168.4.5"))
    }

    @Test
    fun browserLinksPreferIPv4() {
        assertEquals(
            "192.168.4.5",
            preferredBrowserHost(listOf("2408:8250::1", "192.168.4.5", "fe80::1%12")),
        )
        assertEquals("10.0.0.1", preferredBrowserHost(listOf("10.0.0.1", "172.17.0.1")))
        assertEquals("172.17.0.1", preferredBrowserHost(listOf("8.8.8.8", "172.17.0.1")))
        assertEquals("fd00::1", preferredBrowserHost(listOf("2408:8250::1", "fd00::1")))
        assertEquals("2408:8250::1", preferredBrowserHost(listOf("2408:8250::1")))
    }

    @Test
    fun detectsPrivateAndGlobalAddresses() {
        assertTrue(isPrivateAddress("192.168.4.5"))
        assertTrue(isPrivateAddress("10.0.0.1"))
        assertTrue(isPrivateAddress("fd00::1"))
        assertTrue(isPrivateAddress("2001:db8::1"))
        assertEquals(false, isPrivateAddress("8.8.8.8"))
        assertEquals(false, isPrivateAddress("fe80::1%12"))
    }
}
