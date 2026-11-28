package com.chikika.ultrasend.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.chikika.ultrasend.core.DeviceIdentity
import com.chikika.ultrasend.core.FileDto
import com.chikika.ultrasend.core.IncomingFileRequest
import com.chikika.ultrasend.core.LocalSendServer
import com.chikika.ultrasend.core.PeerClient
import com.chikika.ultrasend.core.PeerDevice
import com.chikika.ultrasend.core.PrepareResult
import com.chikika.ultrasend.core.PrepareUploadRequestDto
import com.chikika.ultrasend.core.RegisterDto
import com.chikika.ultrasend.core.UploadResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class TransferDirection { SEND, RECEIVE }
enum class TransferStatus { PREPARING, WAITING, ACTIVE, COMPLETED, DECLINED, FAILED, CANCELLED }
enum class TransferFileStatus { PENDING, ACTIVE, DONE, FAILED }

data class TransferFile(
    val id: String,
    val name: String,
    val size: Long,
    val progress: Long = 0,
    val status: TransferFileStatus = TransferFileStatus.PENDING,
)

data class TransferSession(
    val id: String,
    val direction: TransferDirection,
    val peerName: String,
    val peerFingerprint: String?,
    val status: TransferStatus,
    val files: List<TransferFile>,
    val error: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val sessionId: String? = null,
)

data class IncomingPrompt(
    val request: IncomingFileRequest,
    val responder: CompletableDeferred<Set<String>?>,
)

/**
 * Owns both sides of transfers: answers prepare-upload, stores incoming files,
 * prepares outgoing sessions and reports progress to the UI.
 */
class TransferManager(
    context: Context,
    identity: DeviceIdentity,
    private val settings: SettingsRepository,
    private val client: PeerClient,
    private val localInfo: () -> RegisterDto,
    private val onPeer: (PeerDevice) -> Unit,
) : LocalSendServer.Delegate {

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _transfers = MutableStateFlow<List<TransferSession>>(emptyList())
    val transfers: StateFlow<List<TransferSession>> = _transfers.asStateFlow()

    private val _incoming = MutableStateFlow<IncomingPrompt?>(null)
    val incoming: StateFlow<IncomingPrompt?> = _incoming.asStateFlow()

    private val receiving = ConcurrentHashMap<String, ReceivingSession>()
    private val sendJobs = ConcurrentHashMap<String, Job>()
    private val sendSessions = ConcurrentHashMap<String, String>() // remote session id -> transfer id
    private val peersByFingerprint = ConcurrentHashMap<String, PeerDevice>()
    private val lastProgressAt = ConcurrentHashMap<String, Long>()

    override val pin: String?
        get() = settings.pin.value.takeIf { it.isNotBlank() }

    fun rememberPeer(peer: PeerDevice) {
        peersByFingerprint[peer.fingerprint] = peer
    }

    // ---- incoming ----

    override suspend fun onPrepareUpload(request: IncomingFileRequest): Set<String>? {
        val shownFiles = request.files.values.sortedBy { it.fileName.lowercase() }
        val transferId = UUID.randomUUID().toString()
        addSession(
            TransferSession(
                id = transferId,
                direction = TransferDirection.RECEIVE,
                peerName = request.sender.alias,
                peerFingerprint = request.senderFingerprint,
                status = TransferStatus.WAITING,
                files = shownFiles.map { TransferFile(it.id, it.fileName, it.size) },
                sessionId = request.sessionId,
            )
        )
        if (settings.quickSave.value && pin.isNullOrEmpty()) {
            receiving[request.sessionId] = ReceivingSession(
                id = request.sessionId,
                transferId = transferId,
                files = request.files,
            )
            updateSession(transferId) { it.copy(status = TransferStatus.ACTIVE) }
            return request.files.keys
        }
        val responder = CompletableDeferred<Set<String>?>()
        _incoming.value = IncomingPrompt(request, responder)
        val decision = try {
            withTimeoutOrNull(115_000) { responder.await() }
        } finally {
            _incoming.value = null
        }
        if (decision == null) {
            val declined = responder.isCompleted
            updateSession(transferId) {
                it.copy(
                    status = TransferStatus.DECLINED,
                    error = if (declined) "Declined" else "Timed out",
                )
            }
            return null
        }
        if (decision.isEmpty()) {
            updateSession(transferId) { it.copy(status = TransferStatus.DECLINED, error = "No files selected") }
            return emptySet()
        }
        receiving[request.sessionId] = ReceivingSession(
            id = request.sessionId,
            transferId = transferId,
            files = request.files.filterKeys { it in decision },
        )
        updateSession(transferId) { it.copy(status = TransferStatus.ACTIVE) }
        return decision
    }

    override fun openUploadTarget(sessionId: String, file: FileDto): OutputStream? {
        val session = receiving[sessionId] ?: return null
        return try {
            val destination = createDestination(file)
            session.pending[file.id] = destination
            updateFile(session.transferId, file.id) { it.copy(status = TransferFileStatus.ACTIVE) }
            destination.output
        } catch (e: Exception) {
            Log.w(TAG, "Cannot open target for ${file.fileName}", e)
            null
        }
    }

    override fun onUploadProgress(sessionId: String, fileId: String, bytes: Long) {
        val session = receiving[sessionId] ?: return
        val key = "$sessionId/$fileId"
        val now = System.currentTimeMillis()
        val last = lastProgressAt[key] ?: 0
        val total = session.files[fileId]?.size ?: 0
        if (now - last < PROGRESS_INTERVAL_MS && bytes < total) return
        lastProgressAt[key] = now
        updateFile(session.transferId, fileId) { it.copy(progress = bytes) }
    }

    override fun onUploadFinished(sessionId: String, fileId: String, success: Boolean) {
        val session = receiving[sessionId] ?: return
        val destination = session.pending.remove(fileId)
        destination?.let { finalizeDestination(it, success) }
        val size = session.files[fileId]?.size ?: 0
        updateFile(session.transferId, fileId) {
            it.copy(
                progress = if (success) size else it.progress,
                status = if (success) TransferFileStatus.DONE else TransferFileStatus.FAILED,
            )
        }
    }

    override fun onSessionEnd(sessionId: String) {
        val session = receiving.remove(sessionId) ?: return
        session.pending.values.forEach { runCatching { it.output.close() } }
        session.pending.clear()
        updateSession(session.transferId) { transfer ->
            val allDone = transfer.files.all { it.status == TransferFileStatus.DONE }
            val anyFailed = transfer.files.any { it.status == TransferFileStatus.FAILED }
            transfer.copy(
                status = when {
                    allDone -> TransferStatus.COMPLETED
                    anyFailed -> TransferStatus.FAILED
                    else -> TransferStatus.CANCELLED
                }
            )
        }
    }

    override fun onRegister(peer: PeerDevice) = onPeer(peer)

    override fun onCancelReceived(sessionId: String) {
        val transferId = sendSessions.remove(sessionId) ?: return
        sendJobs.remove(transferId)?.cancel()
        updateSession(transferId) { it.copy(status = TransferStatus.CANCELLED, error = "Cancelled by peer") }
    }

    fun respondToIncoming(accepted: Set<String>?) {
        val prompt = _incoming.value ?: return
        if (!prompt.responder.isCompleted) prompt.responder.complete(accepted)
    }

    fun cancelIncoming(sessionId: String) {
        val session = receiving.remove(sessionId) ?: return
        session.pending.values.forEach { runCatching { it.output.close() } }
        session.pending.clear()
        updateSession(session.transferId) { it.copy(status = TransferStatus.CANCELLED) }
    }

    // ---- outgoing ----

    fun send(peer: PeerDevice, uris: List<Uri>, pin: String? = null) {
        if (uris.isEmpty()) return
        rememberPeer(peer)
        val transferId = UUID.randomUUID().toString()
        val files = uris.map { uri ->
            val (name, size) = client.fileMetadata(resolver, uri)
            TransferFile(UUID.randomUUID().toString(), name, size)
        }
        addSession(
            TransferSession(
                id = transferId,
                direction = TransferDirection.SEND,
                peerName = peer.alias,
                peerFingerprint = peer.fingerprint,
                status = TransferStatus.PREPARING,
                files = files,
            )
        )
        val job = scope.launch {
            try {
                runSend(transferId, peer, uris, files, pin)
            } catch (e: CancellationException) {
                updateSession(transferId) { it.copy(status = TransferStatus.CANCELLED) }
                throw e
            } catch (e: Exception) {
                updateSession(transferId) { it.copy(status = TransferStatus.FAILED, error = e.message) }
            }
        }
        sendJobs[transferId] = job
        job.invokeOnCompletion { sendJobs.remove(transferId) }
    }

    private suspend fun runSend(transferId: String, peer: PeerDevice, uris: List<Uri>, files: List<TransferFile>, pin: String?) {
        val dtos = files.mapIndexed { index, file ->
            FileDto(
                id = file.id,
                fileName = file.name,
                size = file.size,
                fileType = resolver.getType(uris[index]) ?: "application/octet-stream",
            )
        }.associateBy { it.id }
        val result = client.prepareUpload(peer, PrepareUploadRequestDto(localInfo(), dtos), pin = pin)
        when (result) {
            is PrepareResult.Declined -> {
                updateSession(transferId) { it.copy(status = TransferStatus.DECLINED, error = "Declined by peer") }
                return
            }
            is PrepareResult.Busy -> {
                updateSession(transferId) { it.copy(status = TransferStatus.FAILED, error = "Peer is busy") }
                return
            }
            is PrepareResult.PinRequired -> {
                updateSession(transferId) { it.copy(status = TransferStatus.FAILED, error = "PIN required") }
                return
            }
            is PrepareResult.Failed -> {
                updateSession(transferId) { it.copy(status = TransferStatus.FAILED, error = result.message) }
                return
            }
            PrepareResult.NoContent -> {
                updateSession(transferId) { it.copy(status = TransferStatus.COMPLETED) }
                return
            }
            is PrepareResult.Accepted -> {
                sendSessions[result.sessionId] = transferId
                updateSession(transferId) { it.copy(status = TransferStatus.ACTIVE, sessionId = result.sessionId) }
                for ((index, file) in files.withIndex()) {
                    val token = result.tokens[file.id] ?: continue
                    val input = runCatching { resolver.openInputStream(uris[index]) }.getOrNull()
                    if (input == null) {
                        updateFile(transferId, file.id) { it.copy(status = TransferFileStatus.FAILED) }
                        continue
                    }
                    updateFile(transferId, file.id) { it.copy(status = TransferFileStatus.ACTIVE, progress = 0) }
                    val upload = client.upload(
                        peer = peer,
                        sessionId = result.sessionId,
                        fileId = file.id,
                        token = token,
                        input = input,
                        contentLength = file.size,
                        fileName = file.name,
                    ) { copied ->
                        updateFile(transferId, file.id) { current ->
                            if (copied - current.progress >= PROGRESS_STEP || copied >= current.size) {
                                current.copy(progress = copied)
                            } else current
                        }
                    }
                    when (upload) {
                        UploadResult.Success -> updateFile(transferId, file.id) {
                            it.copy(status = TransferFileStatus.DONE, progress = file.size)
                        }
                        UploadResult.Cancelled -> {
                            updateSession(transferId) { it.copy(status = TransferStatus.CANCELLED) }
                            runCatching { client.cancel(peer, result.sessionId) }
                            return
                        }
                        is UploadResult.Failed -> {
                            updateFile(transferId, file.id) { it.copy(status = TransferFileStatus.FAILED) }
                            updateSession(transferId) { it.copy(status = TransferStatus.FAILED, error = upload.message) }
                            return
                        }
                    }
                }
                updateSession(transferId) { it.copy(status = TransferStatus.COMPLETED) }
            }
        }
    }

    fun cancelTransfer(transferId: String) {
        val session = _transfers.value.firstOrNull { it.id == transferId } ?: return
        sendJobs.remove(transferId)?.cancel()
        if (session.direction == TransferDirection.SEND) {
            val remoteSession = session.sessionId
            val peer = session.peerFingerprint?.let { peersByFingerprint[it] }
            if (remoteSession != null && peer != null) {
                scope.launch { client.cancel(peer, remoteSession) }
            }
        } else if (session.sessionId != null) {
            cancelIncoming(session.sessionId)
        }
        updateSession(transferId) { it.copy(status = TransferStatus.CANCELLED) }
    }

    fun markCancelled(transferId: String) {
        updateSession(transferId) { it.copy(status = TransferStatus.CANCELLED) }
    }

    fun clearFinished() {
        _transfers.value = _transfers.value.filter {
            it.status == TransferStatus.ACTIVE || it.status == TransferStatus.WAITING || it.status == TransferStatus.PREPARING
        }
    }

    // ---- state ----

    private fun addSession(session: TransferSession) {
        _transfers.value = (listOf(session) + _transfers.value).take(30)
    }

    private fun updateSession(id: String, block: (TransferSession) -> TransferSession) {
        _transfers.value = _transfers.value.map { if (it.id == id) block(it) else it }
    }

    private fun updateFile(transferId: String, fileId: String, block: (TransferFile) -> TransferFile) {
        _transfers.value = _transfers.value.map { session ->
            if (session.id != transferId) return@map session
            session.copy(files = session.files.map { file -> if (file.id == fileId) block(file) else file })
        }
    }

    private fun createDestination(file: FileDto): Destination {
        val name = sanitize(file.fileName)
        val mime = file.fileType.takeIf { it.contains('/') } ?: "application/octet-stream"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/UltraSend")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore insert failed")
            val output = resolver.openOutputStream(uri) ?: throw IllegalStateException("Cannot open $uri")
            Destination(uri, output, null)
        } else {
            val dir = File(appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "UltraSend")
            dir.mkdirs()
            var target = File(dir, name)
            var counter = 1
            val base = name.substringBeforeLast('.', name)
            val ext = name.substringAfterLast('.', "").let { if (it.isEmpty() || it == name) "" else ".$it" }
            while (target.exists()) {
                target = File(dir, "$base (${counter++})$ext")
            }
            Destination(null, FileOutputStream(target), target)
        }
    }

    private fun finalizeDestination(destination: Destination, success: Boolean) {
        runCatching { destination.output.close() }
        val uri = destination.uri
        if (uri != null) {
            if (success) {
                val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                runCatching { resolver.update(uri, values, null, null) }
            } else {
                runCatching { resolver.delete(uri, null, null) }
            }
        } else if (!success) {
            destination.file?.delete()
        }
    }

    private fun sanitize(name: String): String {
        val cleaned = name.replace('/', '_').replace('\\', '_')
            .filter { it.code >= 0x20 && it.code != 0x7F }
            .trim()
            .take(180)
        return cleaned.ifEmpty { "file_${System.currentTimeMillis()}" }
    }

    private class ReceivingSession(
        val id: String,
        val transferId: String,
        val files: Map<String, FileDto>,
    ) {
        val pending = ConcurrentHashMap<String, Destination>()
    }

    private class Destination(
        val uri: Uri?,
        val output: OutputStream,
        val file: File?,
    )

    companion object {
        private const val TAG = "TransferManager"
        private const val PROGRESS_INTERVAL_MS = 100L
        private const val PROGRESS_STEP = 128L * 1024
    }
}