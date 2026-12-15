package com.chikika.ultrasend.core

import okhttp3.Dns
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.UnknownHostException

private const val SCOPED_SUFFIX = ".scoped.localsend.internal"

fun isIpv6(host: String): Boolean = host.contains(':')

/** Host as it appears in a URL: bracketed IPv6, or a LocalSend-style scoped hostname. */
fun formatHostForUrl(host: String): String {
    val clean = host.trim().removePrefix("[").removeSuffix("]")
    if (!isIpv6(clean)) return clean
    val address = clean.substringBefore('%')
    val scope = clean.substringAfter('%', "")
    return if (scope.isNotEmpty() && scope != clean) {
        "${address.replace(':', '-')}s$scope$SCOPED_SUFFIX"
    } else {
        "[$address]"
    }
}

/**
 * URLs cannot carry a zone id, so link-local peers use a synthetic hostname.
 * LocalSend uses the same encoding, which keeps the two apps interoperable.
 */
object ScopedHostDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        if (!hostname.endsWith(SCOPED_SUFFIX)) return Dns.SYSTEM.lookup(hostname)
        val body = hostname.removeSuffix(SCOPED_SUFFIX)
        val separator = body.lastIndexOf('s')
        if (separator < 1) throw UnknownHostException(hostname)
        val addressText = body.substring(0, separator).replace('-', ':')
        val scope = body.substring(separator + 1).toIntOrNull() ?: throw UnknownHostException(hostname)
        val parsed = InetAddress.getByName(addressText)
        if (parsed !is Inet6Address) throw UnknownHostException(hostname)
        return listOf(Inet6Address.getByAddress(hostname, parsed.address, scope))
    }
}

/** Canonical host string: IPv4-mapped addresses become dotted quad; IPv6 keeps a numeric scope. */
fun normalizeHost(address: InetAddress): String {
    if (address !is Inet6Address) return address.hostAddress ?: address.toString()
    val bytes = address.address
    if (bytes.size == 16 &&
        bytes.take(10).all { it == 0.toByte() } &&
        bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()
    ) {
        return (12..15).joinToString(".") { (bytes[it].toInt() and 0xff).toString() }
    }
    val raw = address.hostAddress ?: address.toString()
    val head = raw.substringBefore('%')
    val tail = raw.substringAfter('%', "")
    if (tail.isEmpty() || tail == raw) return head
    val scope = tail.toIntOrNull()
        ?: address.scopeId.takeIf { it > 0 }
        ?: runCatching { NetworkInterface.getByName(tail)?.index }.getOrNull()
    return if (scope != null && scope > 0) "$head%$scope" else head
}

fun normalizeUserHost(input: String): String {
    val clean = input.trim().removePrefix("[").removeSuffix("]")
    if ('%' !in clean) return clean
    val address = clean.substringBefore('%')
    val scope = clean.substringAfter('%')
    val index = scope.toIntOrNull()
        ?: runCatching { NetworkInterface.getByName(scope)?.index }.getOrNull()
    return if (index != null && index > 0) "$address%$index" else address
}

/** Mirrors LocalSend's address_preference: global/ULA IPv6 > IPv4 > link-local IPv6. */
fun addressRank(host: String): Int {
    if (!isIpv6(host)) return 1
    val address = host.substringBefore('%')
    return if (address.startsWith("fe80:", ignoreCase = true) ||
        address.startsWith("ff", ignoreCase = true)
    ) 0 else 2
}

/** Short form for the UI; full addresses are still used for transfers. */
fun shortenHost(host: String): String {
    if (!isIpv6(host)) return host
    val address = host.substringBefore('%')
    val scope = host.substringAfter('%', "").takeIf { it != address }
    val last = address.substringAfterLast(':').ifEmpty { ":" }
    return "::$last" + if (!scope.isNullOrEmpty()) "%$scope" else ""
}

/**
 * Picks the address most likely to work in a browser link: a private IPv4,
 * then any IPv4, then ULA IPv6, then global IPv6. Browser pages are meant for
 * devices on the same Wi-Fi, where IPv4 is both shorter and more reliable.
 */
fun preferredBrowserHost(candidates: List<String>): String? {
    val ipv4 = candidates.filterNot(::isIpv6)
    ipv4.firstOrNull(::isPrivateAddress)?.let { return it }
    ipv4.firstOrNull()?.let { return it }
    val ipv6 = candidates.filter(::isIpv6)
    return ipv6.firstOrNull {
        val head = it.substringBefore('%')
        head.startsWith("fc", ignoreCase = true) || head.startsWith("fd", ignoreCase = true)
    } ?: ipv6.firstOrNull()
}

fun isPrivateAddress(host: String): Boolean {
    if (!isIpv6(host)) {
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        return parts[0] == 10 || (parts[0] == 172 && parts[1] in 16..31) ||
            (parts[0] == 192 && parts[1] == 168)
    }
    val hextet = host.substringBefore('%').substringBefore(':').toIntOrNull(16) ?: return false
    val first = (hextet shr 8) and 0xff
    // fc00::/7 (ULA) or 2000::/3 (global unicast)
    return (first and 0xfe) == 0xfc || (first and 0xe0) == 0x20
}
