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
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File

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
) {
    val totalBytes: Long get() = files.sumOf { it.size }
    val isSend: Boolean get() = direction == "send"
}

/** Persisted transfer history, newest first. */
class HistoryRepository(context: Context) {

    private val file = File(context.filesDir, "history.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    fun add(entry: HistoryEntry) {
        if (_entries.value.any { it.id == entry.id }) return
        _entries.update { (listOf(entry) + it).take(MAX_ENTRIES) }
        persist()
    }

    fun remove(id: String) {
        _entries.update { list -> list.filterNot { it.id == id } }
        persist()
    }

    fun clear() {
        _entries.value = emptyList()
        persist()
    }

    private fun persist() {
        val snapshot = _entries.value
        scope.launch {
            runCatching { file.writeText(LsJson.encodeToString(snapshot)) }
                .onFailure { Log.w(TAG, "Cannot save history", it) }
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
