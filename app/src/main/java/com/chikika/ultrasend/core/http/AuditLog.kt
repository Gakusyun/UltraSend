package com.chikika.ultrasend.core.http

import java.util.ArrayDeque

data class AuditEvent(
    val at: Long,
    val ip: String,
    val method: String,
    val path: String,
    val status: Int,
    val detail: String = "",
)

/** Small in-memory ring of security-relevant local-server events. */
class AuditLog(
    private val capacity: Int = 200,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onRecord: (AuditEvent) -> Unit = {},
) {
    private val events = ArrayDeque<AuditEvent>()

    @Synchronized
    fun record(ip: String, method: String, path: String, status: Int, detail: String = "") {
        val event = AuditEvent(clock(), ip, method, path, status, detail)
        events.addLast(event)
        while (events.size > capacity) events.removeFirst()
        onRecord(event)
    }

    @Synchronized
    fun snapshot(): List<AuditEvent> = events.toList()

    @Synchronized
    fun clear() = events.clear()

    val size: Int @Synchronized get() = events.size
}
