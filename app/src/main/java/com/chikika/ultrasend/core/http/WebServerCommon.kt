package com.chikika.ultrasend.core.http

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/** Constants shared by the two plain-HTTP browser servers. */
object WebLimits {
    const val MAX_ATTEMPTS = 20
    const val MAX_REQUESTS_PER_MINUTE = 60
    const val RATE_WINDOW_MS = 60_000L
    const val MAX_TRACKED_ADDRESSES = 512
    const val TTL_MS = 10 * 60_000L
}

data class HttpRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
)

/**
 * Parses the request line and headers. A malformed request line gets a 400
 * here; an EOF before any request line returns null so the caller just closes.
 */
fun parseRequest(input: InputStream, output: OutputStream): HttpRequest? {
    val requestLine = readLine(input) ?: return null
    val parts = requestLine.split(' ')
    if (parts.size < 2) {
        respondEmpty(output, 400)
        return null
    }
    val headers = LinkedHashMap<String, String>()
    while (true) {
        val header = readLine(input) ?: break
        if (header.isEmpty()) break
        val index = header.indexOf(':')
        if (index > 0) {
            headers[header.substring(0, index).trim().lowercase()] =
                header.substring(index + 1).trim()
        }
    }
    val target = parts[1]
    return HttpRequest(
        method = parts[0].uppercase(),
        path = target.substringBefore('?'),
        query = parseQuery(target.substringAfter('?', "")),
        headers = headers,
    )
}

/** Per-address sliding-window throttle plus a failed-code counter. */
class RequestRateLimiter(
    private val maxPerMinute: Int = WebLimits.MAX_REQUESTS_PER_MINUTE,
    private val windowMs: Long = WebLimits.RATE_WINDOW_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val attempts = ConcurrentHashMap<String, Int>()
    private val requestWindows = ConcurrentHashMap<String, LongArray>()

    fun allow(address: String): Boolean {
        val now = clock()
        if (requestWindows.size > WebLimits.MAX_TRACKED_ADDRESSES) {
            requestWindows.entries.removeIf { (_, window) ->
                synchronized(window) { now - window[0] > windowMs }
            }
            attempts.keys.removeIf { !requestWindows.containsKey(it) }
        }
        val window = requestWindows.computeIfAbsent(address) { LongArray(2) }
        synchronized(window) {
            if (now - window[0] > windowMs) {
                window[0] = now
                window[1] = 1
                return true
            }
            if (window[1] >= maxPerMinute) return false
            window[1]++
            return true
        }
    }

    /** Increments and returns the failure count; used by the pairing/PIN pages. */
    fun failCount(address: String): Int = attempts.merge(address, 1, Int::plus)!!

    fun failedCount(address: String): Int = attempts[address] ?: 0

    fun resetFailures(address: String) {
        attempts.remove(address)
    }
}

/** Accepts clients under a concurrency cap; stops quietly when the server closes. */
suspend fun serveConnections(
    server: ServerSocket,
    scope: CoroutineScope,
    permits: Semaphore,
    handle: suspend (Socket) -> Unit,
) {
    while (!server.isClosed) {
        permits.acquire()
        val client = try {
            server.accept()
        } catch (e: Exception) {
            permits.release()
            break
        }
        scope.launch {
            try {
                handle(client)
            } finally {
                permits.release()
            }
        }
    }
}
