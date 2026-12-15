package com.chikika.ultrasend.core

import java.util.concurrent.ConcurrentHashMap

/**
 * State for the LocalSend web-send download API.
 *
 * LocalSend keeps one download session per client IP and lets the client
 * re-fetch an accepted session by passing its `sessionId` back (a browser
 * refresh must not ask for the PIN/decision again). The map is concurrent
 * because the download route is explicitly designed for parallel GETs.
 */
data class DownloadSession(
    val sessionId: String,
    val clientIp: String,
    val files: Map<String, FileDto>,
    val approved: Boolean,
    @Volatile var lastActivity: Long,
)

class DownloadSessionRegistry(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val byId = ConcurrentHashMap<String, DownloadSession>()
    private val byIp = ConcurrentHashMap<String, String>()

    /** An accepted session for this IP may be reused without PIN or decision. */
    fun findApproved(sessionId: String?, clientIp: String): DownloadSession? {
        if (sessionId.isNullOrBlank()) return null
        val session = byId[sessionId] ?: return null
        if (session.clientIp != clientIp || !session.approved) return null
        session.lastActivity = clock()
        return session
    }

    /** Creates (or replaces) the single session for [clientIp]. */
    fun prepare(clientIp: String, requestedId: String?, files: Map<String, FileDto>): DownloadSession {
        removeByIp(clientIp)
        val session = DownloadSession(
            sessionId = requestedId?.takeIf { it.isNotBlank() } ?: clientIp,
            clientIp = clientIp,
            files = files,
            approved = true,
            lastActivity = clock(),
        )
        byId[session.sessionId] = session
        byIp[clientIp] = session.sessionId
        return session
    }

    fun get(sessionId: String, clientIp: String): DownloadSession? {
        val session = byId[sessionId] ?: return null
        if (session.clientIp != clientIp) return null
        return session
    }

    fun touch(sessionId: String) {
        byId[sessionId]?.lastActivity = clock()
    }

    fun removeByIp(clientIp: String) {
        byIp.remove(clientIp)?.let { byId.remove(it) }
    }

    fun pruneExpired(ttlMs: Long) {
        val now = clock()
        byId.entries.removeIf { now - it.value.lastActivity > ttlMs }
        byIp.entries.removeIf { !byId.containsKey(it.value) }
    }

    fun clear() {
        byId.clear()
        byIp.clear()
    }

    val size: Int get() = byId.size
}
