package com.chikika.ultrasend.data

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import com.chikika.ultrasend.BuildConfig
import com.chikika.ultrasend.R
import com.chikika.ultrasend.core.FileDto
import com.chikika.ultrasend.core.IncomingFileRequest
import com.chikika.ultrasend.core.LocalSendServer
import com.chikika.ultrasend.core.MAX_MESSAGE_PREVIEW_BYTES
import com.chikika.ultrasend.core.PeerClient
import com.chikika.ultrasend.core.PeerContactKind
import com.chikika.ultrasend.core.PeerDevice
import com.chikika.ultrasend.core.PrepareResult
import com.chikika.ultrasend.core.PrepareUploadRequestDto
import com.chikika.ultrasend.core.RegisterDto
import com.chikika.ultrasend.core.UploadResult
import com.chikika.ultrasend.core.extractMessagePreview
import com.chikika.ultrasend.core.newTextFileName
import com.chikika.ultrasend.core.sha256Hex
import com.chikika.ultrasend.util.sanitizeFileName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class IncomingPrompt(
    val request: IncomingFileRequest,
    val responder: CompletableDeferred<Set<String>?>,
    /** Non-null when this is an inline LocalSend text message. */
    val message: String? = null,
)

data class PinPrompt(
    val transferId: String,
    val peerName: String,
    val attempt: Int,
)

/**
 * One item to send. A normal file is backed by a content [uri]; an inline text
 * message is backed by in-memory [bytes] and carries the text in [preview].
 * Both go through the same prepare-upload/upload state machine.
 */
private data class OutgoingItem(
    val uri: Uri?,
    val bytes: ByteArray?,
    val name: String,
    val size: Long,
    val mime: String,
    val preview: String? = null,
) {
    val isMessage: Boolean get() = preview != null

    fun openStream(resolver: ContentResolver): InputStream? =
        bytes?.let { ByteArrayInputStream(it) } ?: uri?.let { resolver.openInputStream(it) }

    suspend fun checksum(client: PeerClient, resolver: ContentResolver): String? =
        bytes?.let(::sha256Hex) ?: uri?.let { client.sha256(resolver, it) }
}

/**
 * Owns both sides of transfers: answers prepare-upload, stores incoming files,
 * prepares outgoing sessions and reports progress to the UI.
 */
class TransferManager(
    context: Context,
    private val settings: SettingsRepository,
    private val history: HistoryRepository,
    private val favorites: FavoritesRepository,
    private val client: PeerClient,
    private val localInfo: () -> RegisterDto,
    private val onPeer: (PeerDevice, PeerContactKind) -> Unit,
) : LocalSendServer.Delegate {

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Unhandled error in TransferManager", e)
        }
    )
    private val notifier = IncomingNotifier(appContext)

    private val _transfers = MutableStateFlow<List<TransferSession>>(emptyList())
    val transfers: StateFlow<List<TransferSession>> = _transfers.asStateFlow()

    private val _incoming = MutableStateFlow<IncomingPrompt?>(null)
    val incoming: StateFlow<IncomingPrompt?> = _incoming.asStateFlow()

    private val _pinPrompt = MutableStateFlow<PinPrompt?>(null)
    val pinPrompt: StateFlow<PinPrompt?> = _pinPrompt.asStateFlow()

    private val receiving = ConcurrentHashMap<String, ReceivingSession>()
    private val sendJobs = ConcurrentHashMap<String, Job>()
    private val sendSessions = ConcurrentHashMap<String, String>()
    private val pinAnswers = ConcurrentHashMap<String, CompletableDeferred<String?>>()
    private val peersByFingerprint = ConcurrentHashMap<String, PeerDevice>()
    private val browserUploads = ConcurrentHashMap<String, BrowserUpload>()
    private val recordedTransfers = ConcurrentHashMap.newKeySet<String>()
    private val lastProgressAt = ConcurrentHashMap<String, Long>()
    private val speedSamples = ConcurrentHashMap<String, SpeedSample>()

    override val pin: String?
        get() = settings.pin.value.takeIf { it.isNotBlank() }

    fun rememberPeer(peer: PeerDevice) {
        peersByFingerprint[peer.fingerprint] = peer
    }

    /** Exponential moving average of the transfer rate, updated at most every 500 ms. */
    private fun trackSpeed(transferId: String, bytes: Long): Long {
        val now = System.currentTimeMillis()
        val sample = speedSamples.getOrPut(transferId) { SpeedSample(bytes, now, 0) }
        // Parallel uploads report progress from several coroutines; serialize
        // the mutable sample so the EMA stays coherent.
        return synchronized(sample) {
            val elapsed = now - sample.at
            if (elapsed < 500) {
                sample.rate
            } else {
                val delta = bytes - sample.bytes
                val instant = if (delta > 0) delta * 1000 / elapsed else 0
                val rate = if (sample.rate == 0L) instant else (sample.rate * 2 + instant) / 3
                sample.bytes = bytes
                sample.at = now
                sample.rate = rate
                rate
            }.also { rate -> updateSession(transferId) { it.copy(speed = rate) } }
        }
    }

    // ---- incoming ----

    override suspend fun onPrepareUpload(request: IncomingFileRequest): Set<String>? {
        val shownFiles = request.files.values.sortedBy { it.fileName.lowercase() }
        // Mirrors LocalSend's isMessageRequestOf/extractMessagePreview: a
        // single text file with an inline preview is a message, not a file.
        val message = extractMessagePreview(request.files)
        val transferId = UUID.randomUUID().toString()
        addSession(
            TransferSession(
                id = transferId,
                direction = TransferDirection.RECEIVE,
                peerName = request.sender.alias,
                peerFingerprint = request.senderFingerprint,
                status = TransferStatus.WAITING,
                files = shownFiles.map {
                    TransferFile(it.id, it.fileName, it.size, it.fileType)
                },
                sessionId = request.sessionId,
                message = message,
            )
        )
        val fromFavorite = request.senderFingerprint?.let { favorites.contains(it) } == true
        // LocalSend disables quick-save and favorites auto-accept for messages,
        // so an inline message never lands in Downloads as a .txt file.
        val autoAccept = message == null &&
            (settings.quickSave.value || (fromFavorite && settings.autoAcceptFavorites.value))
        if (autoAccept && pin.isNullOrEmpty()) {
            receiving[request.sessionId] = ReceivingSession(
                id = request.sessionId,
                transferId = transferId,
                files = request.files,
            )
            updateSession(transferId) { it.copy(status = TransferStatus.ACTIVE) }
            return request.files.keys
        }
        val responder = CompletableDeferred<Set<String>?>()
        _incoming.value = IncomingPrompt(request, responder, message)
        val promptVisible = notifier.showIncoming(request, message)
        val decision = try {
            // Without a visible prompt (neither dialog nor notification) the
            // sender would otherwise hang for two minutes with no way to answer.
            withTimeoutOrNull(if (promptVisible) INCOMING_TIMEOUT_MS else INCOMING_TIMEOUT_NO_NOTIF_MS) {
                responder.await()
            }
        } finally {
            _incoming.value = null
            notifier.cancelIncoming(request.sessionId)
        }
        if (decision == null) {
            val declined = responder.isCompleted
            updateSession(transferId) {
                it.copy(
                    status = TransferStatus.DECLINED,
                    error = if (declined) TransferError.DECLINED else TransferError.NO_RESPONSE,
                )
            }
            return null
        }
        if (message != null) {
            // The text arrived in `preview`; accepting zero files makes the
            // server reply 204 and no upload/save happens. Force the empty set
            // even if a responder returned something (defensive).
            updateSession(transferId) {
                it.copy(
                    status = TransferStatus.COMPLETED,
                    files = it.files.map { file ->
                        file.copy(status = TransferFileStatus.DONE, progress = file.size)
                    },
                )
            }
            // A PIN guards a single session; the message path never reaches
            // finishReceiving(), so rotate it here.
            settings.refreshPin()
            return emptySet()
        }
        if (decision.isEmpty()) {
            updateSession(transferId) { it.copy(status = TransferStatus.DECLINED, error = TransferError.NO_FILES) }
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
        val totalDone = _transfers.value.firstOrNull { it.id == session.transferId }
            ?.files?.sumOf { it.progress } ?: bytes
        trackSpeed(session.transferId, totalDone)
    }

    override fun onUploadFinished(sessionId: String, fileId: String, success: Boolean, integrityFailure: Boolean) {
        val session = receiving[sessionId] ?: return
        val destination = session.pending.remove(fileId)
        val savedUri = destination?.let { finalizeDestination(it, success) }
        val size = session.files[fileId]?.size ?: 0
        updateFile(session.transferId, fileId) {
            it.copy(
                progress = if (success) size else it.progress,
                status = if (success) TransferFileStatus.DONE else TransferFileStatus.FAILED,
                savedUri = savedUri ?: it.savedUri,
            )
        }
        if (integrityFailure) {
            updateSession(session.transferId) { it.copy(error = TransferError.INTEGRITY) }
        }
        if (session.ended && session.pending.isEmpty()) {
            receiving.remove(sessionId, session)
            finishReceiving(session)
        }
    }

    override fun onSessionEnd(sessionId: String) {
        val session = receiving[sessionId] ?: return
        session.ended = true
        // An in-flight upload still owns its destination; let onUploadFinished
        // discard it and close the session instead of orphaning a pending
        // MediaStore entry here.
        if (session.pending.isEmpty()) {
            receiving.remove(sessionId, session)
            finishReceiving(session)
        }
    }

    private fun finishReceiving(session: ReceivingSession) {
        session.pending.values.forEach { runCatching { finalizeDestination(it, false) }.onFailure { } }
        session.pending.clear()
        updateSession(session.transferId) { transfer ->
            // A user-facing cancel wins over the per-file failure the aborted
            // stream leaves behind. Otherwise the outcome follows the files,
            // so a mixed result is PARTIAL rather than a false COMPLETED.
            transfer.copy(
                status = summarizeFiles(
                    transfer.files.map { it.status },
                    transfer.status == TransferStatus.CANCELLED,
                ).toTransferStatus()
            )
        }
        session.files.keys.forEach { lastProgressAt.remove("${session.id}/$it") }
        // A PIN only guards one incoming session.
        settings.refreshPin()
    }

    override fun onRegister(peer: PeerDevice) = onPeer(peer, PeerContactKind.INBOUND)

    override fun onCancelReceived(sessionId: String) {
        val transferId = sendSessions.remove(sessionId) ?: return
        sendJobs.remove(transferId)?.cancel()
        updateSession(transferId) {
            it.copy(status = TransferStatus.CANCELLED, error = TransferError.CANCELLED_BY_PEER)
        }
    }

    fun respondToIncoming(accepted: Set<String>?) = respondToIncoming(null, accepted)

    fun respondToIncoming(sessionId: String?, accepted: Set<String>?) {
        val prompt = _incoming.value ?: return
        if (sessionId != null && prompt.request.sessionId != sessionId) return
        if (!prompt.responder.isCompleted) prompt.responder.complete(accepted)
    }

    fun acceptIncoming(sessionId: String) {
        val prompt = _incoming.value ?: return
        if (prompt.request.sessionId != sessionId) return
        respondToIncoming(sessionId, prompt.request.files.keys)
    }

    fun declineIncoming(sessionId: String) = respondToIncoming(sessionId, null)

    fun cancelIncoming(sessionId: String) {
        val session = receiving.remove(sessionId) ?: return
        session.ended = true
        session.pending.values.forEach { runCatching { finalizeDestination(it, false) }.onFailure { } }
        session.pending.clear()
        updateSession(session.transferId) { it.copy(status = TransferStatus.CANCELLED) }
    }

    // ---- outgoing ----

    /** Starts an outgoing file transfer and returns its ID, or null if there are no files. */
    fun send(peer: PeerDevice, uris: List<Uri>, initialPin: String? = null): String? {
        if (uris.isEmpty()) return null
        // ContentResolver queries and descriptor opens must not run on the
        // caller's thread (a Compose click handler).
        return launchOutgoing(peer, initialPin) {
            uris.map { uri ->
                val (name, size) = client.fileMetadata(resolver, uri)
                OutgoingItem(
                    uri = uri,
                    bytes = null,
                    name = name,
                    size = size,
                    mime = resolver.getType(uri) ?: "application/octet-stream",
                )
            }
        }
    }

    /**
     * Sends a text message the LocalSend way: one `<uuid>.txt` file whose
     * UTF-8 bytes are uploaded normally and whose `preview` carries the text.
     * Above the inline limit the preview is omitted and the peer treats it as
     * a regular `.txt` file.
     */
    fun sendText(peer: PeerDevice, text: String, initialPin: String? = null): String? {
        if (text.isEmpty()) return null
        return launchOutgoing(peer, initialPin) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            listOf(
                OutgoingItem(
                    uri = null,
                    bytes = bytes,
                    name = newTextFileName(),
                    size = bytes.size.toLong(),
                    mime = "text/plain",
                    preview = text.takeIf { bytes.size <= MAX_MESSAGE_PREVIEW_BYTES },
                )
            )
        }
    }

    private fun launchOutgoing(
        peer: PeerDevice,
        initialPin: String?,
        buildItems: suspend () -> List<OutgoingItem>,
    ): String? {
        rememberPeer(peer)
        val transferId = UUID.randomUUID().toString()
        val job = scope.launch {
            val items = buildItems()
            if (items.isEmpty()) return@launch
            val files = items.map {
                TransferFile(
                    id = UUID.randomUUID().toString(),
                    name = it.name,
                    size = it.size,
                    mime = it.mime,
                )
            }
            addSession(
                TransferSession(
                    id = transferId,
                    direction = TransferDirection.SEND,
                    peerName = peer.alias,
                    peerFingerprint = peer.fingerprint,
                    status = TransferStatus.PREPARING,
                    files = files,
                    message = items.firstOrNull { it.isMessage }?.preview,
                )
            )
            try {
                runSend(transferId, peer, items, files, initialPin)
            } catch (e: CancellationException) {
                updateSession(transferId) { it.copy(status = TransferStatus.CANCELLED) }
                throw e
            } catch (e: Exception) {
                updateSession(transferId) { it.copy(status = TransferStatus.FAILED, error = TransferError.UNKNOWN) }
            }
        }
        sendJobs[transferId] = job
        job.invokeOnCompletion { sendJobs.remove(transferId) }
        return transferId
    }

    private suspend fun runSend(
        transferId: String,
        peer: PeerDevice,
        items: List<OutgoingItem>,
        files: List<TransferFile>,
        initialPin: String?,
    ) {
        val dtos = items.mapIndexed { index, item ->
            FileDto(
                id = files[index].id,
                fileName = item.name,
                size = item.size,
                fileType = item.mime,
                sha256 = item.checksum(client, resolver),
                preview = item.preview,
            )
        }.associateBy { it.id }
        val payload = PrepareUploadRequestDto(localInfo(), dtos)
        // A 204 means "no files accepted". For a message that is success: the
        // receiver already got the text in `preview`. For files it is a decline.
        val messageSent = items.any { it.isMessage }

        var pin = initialPin
        var attempt = 0
        while (true) {
            when (val result = client.prepareUpload(peer, payload, pin)) {
                is PrepareResult.PinRequired -> {
                    if (attempt >= MAX_PIN_ATTEMPTS) {
                        updateSession(transferId) {
                            it.copy(status = TransferStatus.FAILED, error = TransferError.PIN_REQUIRED)
                        }
                        return
                    }
                    updateSession(transferId) { it.copy(status = TransferStatus.WAITING_PIN) }
                    val answer = CompletableDeferred<String?>()
                    pinAnswers[transferId] = answer
                    _pinPrompt.value = PinPrompt(transferId, peer.alias, attempt)
                    val entered = try {
                        answer.await()
                    } finally {
                        if (_pinPrompt.value?.transferId == transferId) _pinPrompt.value = null
                        pinAnswers.remove(transferId)
                    }
                    if (entered.isNullOrBlank()) {
                        updateSession(transferId) { it.copy(status = TransferStatus.CANCELLED) }
                        return
                    }
                    pin = entered
                    attempt++
                    updateSession(transferId) { it.copy(status = TransferStatus.PREPARING) }
                }
                is PrepareResult.Declined -> {
                    updateSession(transferId) {
                        it.copy(status = TransferStatus.DECLINED, error = TransferError.DECLINED)
                    }
                    return
                }
                is PrepareResult.Busy -> {
                    updateSession(transferId) {
                        it.copy(status = TransferStatus.FAILED, error = TransferError.BUSY)
                    }
                    return
                }
                is PrepareResult.Failed -> {
                    updateSession(transferId) {
                        it.copy(status = TransferStatus.FAILED, error = TransferError.CONNECTION)
                    }
                    return
                }
                PrepareResult.NoContent -> {
                    if (messageSent) {
                        updateSession(transferId) {
                            it.copy(
                                status = TransferStatus.COMPLETED,
                                files = it.files.map { file ->
                                    file.copy(status = TransferFileStatus.DONE, progress = file.size)
                                },
                            )
                        }
                    } else {
                        updateSession(transferId) {
                            it.copy(status = TransferStatus.DECLINED, error = TransferError.NO_FILES)
                        }
                    }
                    return
                }
                is PrepareResult.Accepted -> {
                    uploadAccepted(transferId, peer, items, files, result)
                    return
                }
            }
        }
    }

    private suspend fun uploadAccepted(
        transferId: String,
        peer: PeerDevice,
        items: List<OutgoingItem>,
        files: List<TransferFile>,
        accepted: PrepareResult.Accepted,
    ) {
        sendSessions[accepted.sessionId] = transferId
        // The receiver may accept only a subset; keep items and files paired
        // and drop the rest so the UI does not report them as transferred.
        val pairs = items.zip(files).filter { (_, file) -> accepted.tokens.containsKey(file.id) }
        updateSession(transferId) {
            it.copy(
                status = TransferStatus.ACTIVE,
                sessionId = accepted.sessionId,
                files = pairs.map { (_, file) -> file },
            )
        }
        // Files of one accepted session upload in parallel. The receiver already
        // gives each file its own token and destination, so only the sender
        // needed to change. A semaphore keeps the connection count bounded.
        val permits = Semaphore(MAX_PARALLEL_UPLOADS)
        val results = coroutineScope {
            pairs.map { (item, file) ->
                async(Dispatchers.IO) {
                    permits.withPermit {
                        uploadOne(transferId, peer, accepted.sessionId, item, file, accepted.tokens.getValue(file.id))
                    }
                }
            }.awaitAll()
        }

        // Aggregate once so a single bad URI cannot hide the files that did
        // arrive: the session becomes PARTIAL instead of a misleading COMPLETED.
        when (summarizeUploads(results)) {
            TerminalOutcome.COMPLETED -> updateSession(transferId) { it.copy(status = TransferStatus.COMPLETED) }
            TerminalOutcome.PARTIAL -> updateSession(transferId) { it.copy(status = TransferStatus.PARTIAL) }
            TerminalOutcome.FAILED -> {
                updateSession(transferId) {
                    it.copy(status = TransferStatus.FAILED, error = TransferError.TRANSFER_FAILED)
                }
                runCatching { client.cancel(peer, accepted.sessionId) }.onFailure { }
            }
            TerminalOutcome.CANCELLED -> {
                updateSession(transferId) { it.copy(status = TransferStatus.CANCELLED) }
                runCatching { client.cancel(peer, accepted.sessionId) }.onFailure { }
            }
        }
    }

    /** Uploads one file and updates only that file's row. Never throws. */
    private suspend fun uploadOne(
        transferId: String,
        peer: PeerDevice,
        sessionId: String,
        item: OutgoingItem,
        file: TransferFile,
        token: String,
    ): UploadResult {
        val input = runCatching { item.openStream(resolver) }.getOrNull()
            ?: run {
                updateFile(transferId, file.id) { it.copy(status = TransferFileStatus.FAILED) }
                return UploadResult.Failed("Cannot open ${file.name}")
            }
        updateFile(transferId, file.id) { it.copy(status = TransferFileStatus.ACTIVE, progress = 0) }
        val result = input.use { stream ->
            runCatching {
                client.upload(
                    peer = peer,
                    sessionId = sessionId,
                    fileId = file.id,
                    token = token,
                    input = stream,
                    contentLength = file.size,
                    fileName = file.name,
                ) { copied ->
                    updateFile(transferId, file.id) { current ->
                        if (copied - current.progress >= PROGRESS_STEP || copied >= current.size) {
                            current.copy(progress = copied)
                        } else current
                    }
                    val totalDone = _transfers.value.firstOrNull { it.id == transferId }
                        ?.files?.sumOf { it.progress } ?: copied
                    trackSpeed(transferId, totalDone)
                }
            }.getOrElse { UploadResult.Failed(it.message ?: "Upload failed") }
        }
        updateFile(transferId, file.id) {
            when (result) {
                UploadResult.Success -> it.copy(status = TransferFileStatus.DONE, progress = file.size)
                else -> it.copy(status = TransferFileStatus.FAILED)
            }
        }
        return result
    }

    fun submitPin(pin: String) {
        val prompt = _pinPrompt.value ?: return
        pinAnswers[prompt.transferId]?.complete(pin)
    }

    fun cancelPin() {
        val prompt = _pinPrompt.value ?: return
        pinAnswers[prompt.transferId]?.complete(null)
    }

    fun cancelTransfer(transferId: String) {
        val session = _transfers.value.firstOrNull { it.id == transferId } ?: return
        sendJobs.remove(transferId)?.cancel()
        pinAnswers.remove(transferId)?.complete(null)
        if (_pinPrompt.value?.transferId == transferId) _pinPrompt.value = null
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

    /** Stops every in-flight transfer; used when the listener is shut down. */
    fun cancelActive() {
        _transfers.value.filter {
            it.status == TransferStatus.ACTIVE || it.status == TransferStatus.WAITING ||
                it.status == TransferStatus.PREPARING || it.status == TransferStatus.WAITING_PIN
        }.forEach { cancelTransfer(it.id) }
    }

    // ---- browser uploads (web receive) ----

    /**
     * Registers a pending browser upload and returns an opaque handle.
     * The destination is created by [openBrowserUpload] so the file only
     * appears once the request body actually arrives.
     */
    fun beginBrowserUpload(name: String, size: Long): String? {
        return try {
            val transferId = UUID.randomUUID().toString()
            val fileId = UUID.randomUUID().toString()
            val handle = "$transferId/$fileId"
            val file = TransferFile(
                id = fileId,
                name = name,
                size = size,
                mime = "application/octet-stream",
            )
            addSession(
                TransferSession(
                    id = transferId,
                    direction = TransferDirection.RECEIVE,
                    peerName = appContext.getString(R.string.browser_peer),
                    peerFingerprint = null,
                    status = TransferStatus.ACTIVE,
                    files = listOf(file),
                )
            )
            browserUploads[handle] = BrowserUpload(transferId, FileDto(fileId, name, size))
            handle
        } catch (e: Exception) {
            Log.w(TAG, "Cannot start browser upload for $name", e)
            null
        }
    }

    fun openBrowserUpload(handle: String, mime: String): Boolean {
        val upload = browserUploads[handle] ?: return false
        return try {
            val destination = createDestination(upload.file.copy(fileType = mime))
            upload.destination = destination
            updateFile(upload.transferId, upload.file.id) {
                it.copy(status = TransferFileStatus.ACTIVE, mime = mime)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Cannot open target for ${upload.file.fileName}", e)
            false
        }
    }

    fun writeBrowserUpload(handle: String, buffer: ByteArray, length: Int): Boolean {
        val upload = browserUploads[handle] ?: return false
        val output = upload.destination?.output ?: return false
        return try {
            output.write(buffer, 0, length)
            upload.written += length
            true
        } catch (e: Exception) {
            Log.w(TAG, "Browser upload write failed", e)
            false
        }
    }

    fun reportBrowserProgress(handle: String, bytes: Long) {
        val upload = browserUploads[handle] ?: return
        updateFile(upload.transferId, upload.file.id) { it.copy(progress = bytes) }
        val totalDone = _transfers.value.firstOrNull { it.id == upload.transferId }
            ?.files?.sumOf { it.progress } ?: bytes
        trackSpeed(upload.transferId, totalDone)
    }

    fun finishBrowserUpload(handle: String, success: Boolean): Boolean {
        val upload = browserUploads.remove(handle) ?: return false
        val destination = upload.destination
        val saved = destination?.let { finalizeDestination(it, success) }
        updateFile(upload.transferId, upload.file.id) {
            it.copy(
                progress = if (success) upload.file.size else it.progress,
                status = if (success) TransferFileStatus.DONE else TransferFileStatus.FAILED,
                savedUri = saved ?: it.savedUri,
            )
        }
        updateSession(upload.transferId) {
            it.copy(
                status = if (success) TransferStatus.COMPLETED else TransferStatus.FAILED,
                error = if (success) null else TransferError.TRANSFER_FAILED,
            )
        }
        return success
    }

    // ---- state ----

    private fun addSession(session: TransferSession) {
        _transfers.update { (listOf(session) + it).take(30) }
    }

    private fun updateSession(id: String, block: (TransferSession) -> TransferSession) {
        _transfers.update { list ->
            list.map { session -> if (session.id == id) block(session) else session }
        }
        _transfers.value.firstOrNull { it.id == id }?.let(::recordIfFinished)
    }

    private fun recordIfFinished(session: TransferSession) {
        val finished = when (session.status) {
            TransferStatus.COMPLETED,
            TransferStatus.PARTIAL,
            TransferStatus.DECLINED,
            TransferStatus.FAILED,
            TransferStatus.CANCELLED,
            -> true
            else -> false
        }
        if (!finished || session.files.isEmpty()) return
        speedSamples.remove(session.id)
        if (!recordedTransfers.add(session.id)) return
        history.add(
            HistoryEntry(
                id = session.id,
                direction = if (session.direction == TransferDirection.SEND) "send" else "receive",
                peerName = session.peerName,
                peerFingerprint = session.peerFingerprint,
                status = session.status.name.lowercase(),
                files = session.files.map {
                    HistoryFile(
                        name = it.name,
                        size = it.size,
                        mime = it.mime,
                        savedUri = it.savedUri,
                    )
                },
                timestamp = session.startedAt,
                error = session.error?.name?.lowercase(),
                message = session.message,
            )
        )
    }

    private fun updateFile(transferId: String, fileId: String, block: (TransferFile) -> TransferFile) {
        _transfers.update { list ->
            list.map { session ->
                if (session.id != transferId) return@map session
                session.copy(files = session.files.map { file -> if (file.id == fileId) block(file) else file })
            }
        }
    }

    private fun createDestination(file: FileDto): Destination {
        val name = sanitizeFileName(file.fileName)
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

    /** Returns the content URI of the saved file, if it was completed successfully. */
    private fun finalizeDestination(destination: Destination, success: Boolean): String? {
        runCatching { destination.output.close() }.onFailure { }
        val uri = destination.uri
        if (uri != null) {
            if (success) {
                val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                runCatching { resolver.update(uri, values, null, null) }.onFailure { }
                return uri.toString()
            }
            runCatching { resolver.delete(uri, null, null) }.onFailure { }
            return null
        }
        if (!success) {
            destination.file?.delete()
            return null
        }
        return destination.file?.let {
            runCatching {
                FileProvider.getUriForFile(
                    appContext,
                    "${BuildConfig.APPLICATION_ID}.files",
                    it,
                ).toString()
            }.getOrNull()
        }
    }


    private class ReceivingSession(
        val id: String,
        val transferId: String,
        val files: Map<String, FileDto>,
    ) {
        val pending = ConcurrentHashMap<String, Destination>()

        @Volatile
        var ended: Boolean = false
    }

    private class Destination(
        val uri: Uri?,
        val output: OutputStream,
        val file: File?,
    )

    private class SpeedSample(var bytes: Long, var at: Long, var rate: Long)

    private class BrowserUpload(
        val transferId: String,
        val file: FileDto,
    ) {
        @Volatile
        var destination: Destination? = null

        @Volatile
        var written: Long = 0
    }

    companion object {
        private const val TAG = "TransferManager"
        private const val PROGRESS_INTERVAL_MS = 200L
        private const val PROGRESS_STEP = 512L * 1024
        private const val MAX_PARALLEL_UPLOADS = 4
        private const val MAX_PIN_ATTEMPTS = 3
        private const val INCOMING_TIMEOUT_MS = 115_000L
        private const val INCOMING_TIMEOUT_NO_NOTIF_MS = 30_000L
    }
}
