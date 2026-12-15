package com.chikika.ultrasend.data

import android.content.Context
import android.util.Log
import com.chikika.ultrasend.core.LsJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File

enum class HistoryStatus { COMPLETED, PARTIAL, DECLINED, CANCELLED, FAILED }

@Serializable
data class HistoryFile(
    val name: String,
    val size: Long,
    val mime: String = "application/octet-stream",
    val savedUri: String? = null,
)

@Serializable
data class HistoryEntry(
    val id: String,
    val direction: String,
    val peerName: String,
    val peerFingerprint: String? = null,
    val status: String,
    val files: List<HistoryFile>,
    val timestamp: Long,
    val error: String? = null,
    /** Inline text of a message transfer, when this record is a message. */
    val message: String? = null,
) {
    val totalBytes: Long get() = files.sumOf { it.size }
    val isSend: Boolean get() = direction == "send"

    /** Parsed status, so UI code never compares raw strings. */
    val statusKind: HistoryStatus
        get() = when (status.lowercase()) {
            "completed" -> HistoryStatus.COMPLETED
            "partial" -> HistoryStatus.PARTIAL
            "declined" -> HistoryStatus.DECLINED
            "cancelled" -> HistoryStatus.CANCELLED
            else -> HistoryStatus.FAILED
        }
}

/** Persisted transfer history, newest first. */
class HistoryRepository(context: Context) {

    private val file = File(context.filesDir, "history.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()

    private val _entries = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    @Volatile
    private var loaded = false

    /**
     * Loads history from disk on first use. Called by the History screen, so a
     * session that never opens history does not pay the read, and background
     * restarts (which never show that screen) skip it entirely.
     */
    fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            loaded = true
        }
        // Reading files must not happen on the main thread.
        scope.launch {
            val disk = load()
            if (disk.isEmpty()) return@launch
            _entries.update { current ->
                (current + disk.filter { entry -> current.none { it.id == entry.id } })
                    .sortedByDescending { it.timestamp }
                    .take(MAX_ENTRIES)
            }
        }
    }

    fun add(entry: HistoryEntry) {
        if (_entries.value.any { it.id == entry.id }) return
        _entries.update { (listOf(entry) + it).take(MAX_ENTRIES) }
        persist()
    }

    fun clear() {
        _entries.value = emptyList()
        persist()
    }

    private fun persist() {
        scope.launch {
            writeLock.withLock {
                val snapshot = _entries.value
                runCatching { writeAtomically(file, LsJson.encodeToString(snapshot)) }
                    .onFailure { Log.w(TAG, "Cannot save history", it) }
            }
        }
    }

    private fun writeAtomically(target: File, text: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.writeText(text)
            tmp.delete()
        }
    }

    private fun load(): List<HistoryEntry> {
        if (!file.exists()) return emptyList()
        return runCatching {
            LsJson.decodeFromString<List<HistoryEntry>>(file.readText())
        }.getOrElse {
            Log.w(TAG, "Cannot load history", it)
            emptyList()
        }
    }

    companion object {
        private const val TAG = "HistoryRepository"
        private const val MAX_ENTRIES = 200
    }
}
