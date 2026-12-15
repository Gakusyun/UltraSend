package com.chikika.ultrasend.core.http

import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * High-entropy, single-use tokens for the browser channels.
 *
 * A pairing link carries a 43-character token instead of putting the 6-digit
 * code in a URL that is visible to every device on the LAN. The code is kept
 * as a manual fallback; the token is consumed on first use.
 */
fun newPairingToken(): String {
    val bytes = ByteArray(32)
    SecureRandom().nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

class OneTimeTokens {
    private val consumed = ConcurrentHashMap.newKeySet<String>()

    /** True only the first time a given token is presented. */
    fun consume(token: String): Boolean {
        if (token.length < 16) return false
        return consumed.add(token)
    }

    val size: Int get() = consumed.size
}

/**
 * Session cookie. `HttpOnly` keeps it away from page scripts; `SameSite=Lax`
 * blocks cross-site sending. No `Secure` flag: these pages are plain HTTP and
 * a Secure cookie would simply never be stored or sent.
 */
fun sessionCookie(name: String, token: String, maxAgeSeconds: Int): String =
    "Set-Cookie: $name=$token; Path=/; Max-Age=$maxAgeSeconds; HttpOnly; SameSite=Lax\r\n"
