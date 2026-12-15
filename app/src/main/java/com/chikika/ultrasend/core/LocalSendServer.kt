package com.chikika.ultrasend.core

import android.util.Log
import com.chikika.ultrasend.core.http.AuditLog
import com.chikika.ultrasend.core.http.RequestRateLimiter
import com.chikika.ultrasend.core.http.parseQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * Minimal HTTP/1.1 server for LocalSend protocol v2.2.
 *
 * Only the endpoints UltraSend needs are implemented. Every response closes the
 * connection; uploads are streamed straight into the receiver's target.
 */
class LocalSendServer(
    private val identity: () -> DeviceIdentity,
    private val localInfo: () -> RegisterDto,
    private val delegate: Delegate,
    private val downloads: DownloadController,
) {
    /** Security-relevant events from this server, newest last. */
    val auditLog = AuditLog { event ->
        Log.i(TAG, "audit ${event.status} ${event.method} ${event.path} from ${event.ip}: ${event.detail}")
    }

    interface Delegate {
        /** Optional PIN required for prepare-upload. */
        val pin: String?

        /**
         * Called on prepare-upload. Returns the IDs of accepted files, or null
         * to decline. An empty set means "nothing to transfer" (204).
         */
        suspend fun onPrepareUpload(request: IncomingFileRequest): Set<String>?

        /** Open the destination for an accepted upload. Null aborts with 500. */
        fun openUploadTarget(sessionId: String, file: FileDto): OutputStream?

        fun onUploadProgress(sessionId: String, fileId: String, bytes: Long)

        /**
         * [success] false means the partial destination was discarded.
         * [integrityFailure] is true when the size or SHA-256 check failed,
         * so the UI can report a verification error instead of a generic one.
         */
        fun onUploadFinished(sessionId: String, fileId: String, success: Boolean, integrityFailure: Boolean)

        fun onRegister(peer: PeerDevice)

        fun onSessionEnd(sessionId: String)

        /** A cancel for a session this server does not own (outgoing transfer). */
        fun onCancelReceived(sessionId: String)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionPermits = Semaphore(MAX_CONNECTIONS)
    private val sessionLock = Mutex()
    private val connections = ConcurrentHashMap.newKeySet<Socket>()
    private val pinFailures = ConcurrentHashMap<String, PinAttempts>()
    private val requestLimiter = RequestRateLimiter(maxPerMinute = MAX_REQUESTS_PER_MINUTE)

    private var acceptJob: Job? = null
    private var cleanupJob: Job? = null

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var pendingSessionId: String? = null
    private var pendingJob: Job? = null
    private var pendingSince: Long = 0
    private var active: UploadSession? = null

    /** The port the server is listening on, or 0 when stopped. */
    @Volatile
    var port: Int = 0
        private set

    @Volatile
    var isRunning: Boolean = false
        private set

    fun start(): Int {
        if (isRunning) return port
        val context = Tls.serverContext(identity())
        var lastError: Exception? = null
        for (candidate in DEFAULT_PORT until DEFAULT_PORT + 20) {
            for (bindAddress in listOf(InetAddress.getByName("::"), null)) {
                try {
                    val socket = context.serverSocketFactory.createServerSocket() as SSLServerSocket
                    socket.reuseAddress = true
                    socket.enabledProtocols = Tls.allowedProtocols(socket.supportedProtocols)
                    socket.needClientAuth = true
                    // Wildcard :: is dual-stack where bindv6only=0; the null
                    // fallback keeps IPv4-only devices working.
                    socket.bind(InetSocketAddress(bindAddress, candidate), 50)
                    serverSocket = socket
                    port = candidate
                    break
                } catch (e: Exception) {
                    lastError = e
                }
            }
            if (serverSocket != null) break
        }
        val socket = serverSocket ?: throw IllegalStateException("No free port", lastError)
        isRunning = true
        acceptJob = scope.launch { acceptLoop(socket) }
        cleanupJob = scope.launch { cleanupLoop() }
        Log.i(TAG, "Listening on https://*:${port}")
        return port
    }

    fun stop() {
        isRunning = false
        acceptJob?.cancel()
        cleanupJob?.cancel()
        acceptJob = null
        cleanupJob = null
        runCatching { serverSocket?.close() }.onFailure { }
        serverSocket = null
        connections.forEach { runCatching { it.close() }.onFailure { } }
        connections.clear()
        downloads.registry.clear()
        // Drop any session state so a restart does not answer 409 to a stale
        // peer for a session whose sockets are gone.
        scope.launch {
            var ended: String? = null
            sessionLock.withLock {
                active?.let { ended = it.id }
                active?.cancelled = true
                active = null
                pendingJob?.cancel()
                pendingJob = null
                pendingSessionId = null
            }
            ended?.let { delegate.onSessionEnd(it) }
        }
        Log.i(TAG, "Server stopped")
    }

    /**
     * Frees sessions whose sender vanished. A killed sender leaves no one to
     * upload the accepted files, and LocalSend only allows one session.
     */
    private suspend fun cleanupLoop() {
        while (isRunning) {
            delay(CLEANUP_INTERVAL_MS)
            var ended: String? = null
            var stalePending: Job? = null
            val now = System.currentTimeMillis()
            sessionLock.withLock {
                val current = active
                if (current != null && now - current.lastActivity > ACTIVE_IDLE_TIMEOUT_MS) {
                    current.cancelled = true
                    active = null
                    ended = current.id
                }
                if (pendingSessionId != null && now - pendingSince > DECISION_TIMEOUT_MS + 15_000) {
                    pendingSessionId = null
                    stalePending = pendingJob
                    pendingJob = null
                }
            }
            stalePending?.cancel()
            ended?.let { delegate.onSessionEnd(it) }
            downloads.registry.pruneExpired(DOWNLOAD_TTL_MS)
        }
    }

    private suspend fun acceptLoop(socket: ServerSocket) {
        while (isRunning) {
            // Take the permit before accepting so the backlog, not an unbounded
            // pile of coroutines, absorbs bursts of connections.
            connectionPermits.acquire()
            val client = try {
                socket.accept()
            } catch (e: Exception) {
                connectionPermits.release()
                if (isRunning) Log.w(TAG, "accept failed", e)
                break
            }
            connections.add(client)
            scope.launch {
                try {
                    handleClient(client)
                } finally {
                    connections.remove(client)
                    connectionPermits.release()
                }
            }
        }
    }

    private suspend fun handleClient(raw: Socket) {
        raw.use { socket ->
            try {
                socket.soTimeout = SOCKET_TIMEOUT_MS
                val ssl = socket as? SSLSocket
                ssl?.startHandshake()
                val fingerprint = ssl?.peerFingerprintOrNull()
                val input = BufferedInputStream(socket.getInputStream())
                val output = socket.getOutputStream()
                val head = readHead(input) ?: return
                dispatch(socket, head, input, output, fingerprint)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "connection error: ${e.message}")
            }
        }
    }

    private suspend fun dispatch(
        socket: Socket,
        head: RequestHead,
        input: InputStream,
        output: OutputStream,
        fingerprint: String?,
    ) {
        val path = head.target.substringBefore('?')
        val query = parseQuery(head.target.substringAfter('?', ""))
        val remoteIp = socket.inetAddress?.let(::normalizeHost) ?: ""
        Log.d(TAG, "${head.method} $path from $remoteIp")

        if (!requestLimiter.allow(remoteIp)) {
            auditLog.record(remoteIp, head.method, path, 429, "rate limit")
            respondEmpty(output, 429)
            return
        }

        if (head.headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
            // Only acknowledge bodies we are actually going to read; an
            // unknown route must go straight to 404.
            val readsBody = head.method == "POST" && path in BODY_PATHS
            if (readsBody) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray())
                output.flush()
            }
        }

        when {
            head.method == "GET" && path in INFO_PATHS -> {
                respondJson(output, 200, LsJson.encodeToString(RegisterDto.serializer(), localInfo()))
            }

            head.method == "POST" && path == PREFIX + "register" -> {
                val body = input.readBody(head) { it.readBytesLimited(MAX_JSON_BODY) }
                val dto = runCatching {
                    LsJson.decodeFromString(RegisterDto.serializer(), body.decodeToString())
                }.getOrNull()
                if (dto == null) {
                    respondEmpty(output, 400)
                    return
                }
                // On TLS a registration is only trusted when the claimed
                // fingerprint is the one the client certificate proves.
                if (fingerprint != null && dto.fingerprint.equals(fingerprint, ignoreCase = true)) {
                    delegate.onRegister(
                        PeerDevice(
                            fingerprint = fingerprint.uppercase(),
                            alias = dto.alias,
                            deviceModel = dto.deviceModel,
                            deviceType = dto.deviceType ?: "desktop",
                            host = remoteIp,
                            port = dto.port,
                            protocol = dto.protocol,
                        )
                    )
                    auditLog.record(remoteIp, head.method, path, 200, "registered ${dto.alias}")
                } else {
                    auditLog.record(remoteIp, head.method, path, 403, "fingerprint mismatch")
                }
                respondJson(output, 200, LsJson.encodeToString(RegisterDto.serializer(), localInfo()))
            }

            head.method == "POST" && path == PREFIX + "prepare-upload" -> {
                handlePrepareUpload(output, input, head, remoteIp, fingerprint, query)
            }

            head.method == "POST" && path == PREFIX + "upload" -> {
                handleUpload(output, input, head, remoteIp, fingerprint, query)
            }

            head.method == "POST" && path == PREFIX + "cancel" -> {
                handleCancel(output, query)
            }

            head.method == "POST" && path == PREFIX + "prepare-download" -> {
                handlePrepareDownload(output, remoteIp, query)
            }

            head.method == "GET" && path == PREFIX + "download" -> {
                handleDownload(output, remoteIp, query)
            }

            path == PREFIX + "show" -> {
                respondEmpty(output, 200)
            }

            else -> respondEmpty(output, 404)
        }
    }

    private suspend fun handlePrepareUpload(
        output: OutputStream,
        input: InputStream,
        head: RequestHead,
        remoteIp: String,
        fingerprint: String?,
        query: Map<String, String>,
    ) {
        val pin = delegate.pin
        val path = PREFIX + "prepare-upload"
        val pinAttempts = pinFailures.computeIfAbsent(remoteIp) { PinAttempts() }
        if (pinAttempts.locked()) {
            auditLog.record(remoteIp, "POST", path, 429, "pin locked")
            respondEmpty(output, 429)
            return
        }
        if (!pin.isNullOrEmpty() && query["pin"] != pin) {
            pinAttempts.recordFailure()
            auditLog.record(remoteIp, "POST", path, 401, "pin rejected")
            respondEmpty(output, 401)
            return
        }
        if (!pin.isNullOrEmpty()) pinAttempts.reset()

        val body = input.readBody(head) { it.readBytesLimited(MAX_JSON_BODY) }
        val request = runCatching {
            LsJson.decodeFromString(PrepareUploadRequestDto.serializer(), body.decodeToString())
        }.getOrNull()
        if (request == null || request.files.isEmpty()) {
            respondEmpty(output, 400)
            return
        }
        // A client certificate must match the fingerprint the sender claims.
        if (fingerprint != null && !request.info.fingerprint.equals(fingerprint, ignoreCase = true)) {
            auditLog.record(remoteIp, "POST", path, 403, "fingerprint mismatch")
            respondEmpty(output, 403)
            return
        }

        val sessionId = UUID.randomUUID().toString()
        val job = kotlinx.coroutines.currentCoroutineContext()[Job]
        sessionLock.withLock {
            if (pendingSessionId != null || active != null) {
                auditLog.record(remoteIp, "POST", path, 409, "busy")
                respondEmpty(output, 409)
                return
            }
            pendingSessionId = sessionId
            pendingJob = job
            pendingSince = System.currentTimeMillis()
        }

        val accepted: Set<String>? = try {
            withTimeoutOrNull(DECISION_TIMEOUT_MS) {
                delegate.onPrepareUpload(
                    IncomingFileRequest(
                        sessionId = sessionId,
                        sender = request.info,
                        senderIp = remoteIp,
                        senderFingerprint = fingerprint?.uppercase(),
                        files = request.files,
                    )
                )
            }
        } catch (e: CancellationException) {
            clearPending(sessionId, job)
            respondEmpty(output, 403)
            return
        } catch (e: Exception) {
            Log.w(TAG, "prepare-upload handler failed", e)
            null
        }

        val acceptedIds = accepted.orEmpty()
        if (accepted == null) {
            clearPending(sessionId, job)
            respondEmpty(output, 403)
            return
        }
        if (acceptedIds.isEmpty()) {
            clearPending(sessionId, job)
            respondEmpty(output, 204)
            return
        }

        val sessionFiles = request.files.filterKeys { it in acceptedIds }
        val tokens = sessionFiles.keys.associateWith { UUID.randomUUID().toString() }
        sessionLock.withLock {
            if (pendingSessionId == sessionId) {
                pendingSessionId = null
                pendingJob = null
                active = UploadSession(
                    id = sessionId,
                    senderIp = remoteIp,
                    senderFingerprint = fingerprint?.uppercase(),
                    files = sessionFiles,
                    tokens = tokens,
                    remaining = tokens.keys.toMutableSet(),
                    lastActivity = System.currentTimeMillis(),
                )
            }
        }
        val response = PrepareUploadResponseDto(sessionId = sessionId, files = tokens)
        auditLog.record(remoteIp, "POST", path, 200, "session $sessionId")
        respondJson(output, 200, LsJson.encodeToString(PrepareUploadResponseDto.serializer(), response))
    }

    private suspend fun handleUpload(
        output: OutputStream,
        input: InputStream,
        head: RequestHead,
        remoteIp: String,
        fingerprint: String?,
        query: Map<String, String>,
    ) {
        val sessionId = query["sessionId"]
        val fileId = query["fileId"]
        val token = query["token"]
        if (sessionId == null || fileId == null || token == null) {
            respondEmpty(output, 400)
            return
        }

        val session = sessionLock.withLock { active }
        if (session == null || session.id != sessionId) {
            respondEmpty(output, 403)
            return
        }
        if (session.cancelled) {
            respondEmpty(output, 403)
            return
        }
        // Only the peer that negotiated the session may upload its files.
        if (session.senderFingerprint != null &&
            !session.senderFingerprint.equals(fingerprint, ignoreCase = true)
        ) {
            respondEmpty(output, 403)
            return
        }
        if (session.files[fileId] == null || session.tokens[fileId] != token) {
            respondEmpty(output, 403)
            return
        }
        if (session.senderIp.isNotEmpty() && remoteIp.isNotEmpty() && session.senderIp != remoteIp) {
            respondEmpty(output, 403)
            return
        }
        if (fileId !in session.remaining) {
            respondEmpty(output, 403)
            return
        }

        val file = session.files.getValue(fileId)
        session.lastActivity = System.currentTimeMillis()
        val target = delegate.openUploadTarget(sessionId, file)
        if (target == null) {
            respondEmpty(output, 500)
            endSession(session, failed = true)
            return
        }

        var success = false
        var integrityFailure = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val bodyStream = when {
                head.isChunked -> ChunkedInputStream(input)
                head.contentLength() != null -> FixedLengthInputStream(input, head.contentLength()!!)
                else -> input
            }
            var copiedTotal = 0L
            copyBody(bodyStream, target, digest, { session.cancelled }) { copied ->
                copiedTotal = copied
                session.lastActivity = System.currentTimeMillis()
                delegate.onUploadProgress(sessionId, fileId, copied)
            }
            if (file.size > 0 && copiedTotal != file.size) {
                Log.w(TAG, "Size mismatch for ${file.fileName}: expected ${file.size}, got $copiedTotal")
                integrityFailure = true
                auditLog.record(remoteIp, "POST", PREFIX + "upload", 500, "size mismatch ${file.fileName}")
                respondEmpty(output, 500)
                return
            }
            val actual = digest.digest().toHex()
            if (file.sha256 != null && !file.sha256.equals(actual, ignoreCase = true)) {
                Log.w(TAG, "Checksum mismatch for ${file.fileName}")
                integrityFailure = true
                auditLog.record(remoteIp, "POST", PREFIX + "upload", 500, "checksum mismatch ${file.fileName}")
                respondEmpty(output, 500)
                return
            }
            success = true
            respondEmpty(output, 200)
        } catch (e: Exception) {
            Log.w(TAG, "upload failed: ${file.fileName}", e)
            runCatching { respondEmpty(output, 500) }.onFailure { }
        } finally {
            runCatching { target.close() }.onFailure { }
            delegate.onUploadFinished(sessionId, fileId, success, integrityFailure)
            if (success) {
                var ended = false
                sessionLock.withLock {
                    if (active?.id == sessionId) {
                        active?.remaining?.remove(fileId)
                        if (active?.remaining?.isEmpty() == true) {
                            active = null
                            ended = true
                        }
                    }
                }
                if (ended) delegate.onSessionEnd(sessionId)
            } else {
                // Report the aborted session to both sides: the receiver must
                // discard its pending destination instead of leaving a hidden
                // MediaStore row behind.
                endSession(session, failed = true)
            }
        }
    }

    private suspend fun endSession(session: UploadSession, failed: Boolean) {
        var ended = false
        sessionLock.withLock {
            if (active?.id == session.id) {
                active?.cancelled = true
                active = null
                ended = true
            }
        }
        if (failed) session.cancelled = true
        if (ended) delegate.onSessionEnd(session.id)
    }

    private suspend fun handleCancel(output: OutputStream, query: Map<String, String>) {
        val sessionId = query["sessionId"]
        if (sessionId == null) {
            respondEmpty(output, 400)
            return
        }
        var cancelledJob: Job? = null
        var ended = false
        sessionLock.withLock {
            if (pendingSessionId == sessionId) {
                pendingSessionId = null
                cancelledJob = pendingJob
                pendingJob = null
            } else if (active?.id == sessionId) {
                active?.cancelled = true
                active = null
                ended = true
            }
        }
        cancelledJob?.cancel()
        if (ended) {
            delegate.onSessionEnd(sessionId)
        } else {
            val notOurs = sessionLock.withLock { active == null && pendingSessionId == null }
            // Not ours: likely an outgoing transfer cancelled by the peer.
            if (notOurs) delegate.onCancelReceived(sessionId)
        }
        respondEmpty(output, 200)
    }

    // ---- LocalSend web-send download API ----

    private fun handlePrepareDownload(output: OutputStream, remoteIp: String, query: Map<String, String>) {
        val path = PREFIX + "prepare-download"
        val files = downloads.files()
        if (files.isEmpty()) {
            auditLog.record(remoteIp, "POST", path, 404, "no download offer")
            respondEmpty(output, 404)
            return
        }

        val requestedId = query["sessionId"]
        val reused = downloads.registry.findApproved(requestedId, remoteIp)
        if (reused != null) {
            auditLog.record(remoteIp, "POST", path, 200, "reuse ${reused.sessionId}")
            respondDownloadInfo(output, reused)
            return
        }

        val pin = delegate.pin
        if (!pin.isNullOrEmpty() && query["pin"] != pin) {
            val attempts = pinFailures.computeIfAbsent(remoteIp) { PinAttempts() }
            attempts.recordFailure()
            val status = if (attempts.locked()) 429 else 401
            auditLog.record(remoteIp, "POST", path, status, "pin rejected")
            respondEmpty(output, status)
            return
        }
        if (!pin.isNullOrEmpty()) pinFailures[remoteIp]?.reset()

        val session = downloads.registry.prepare(remoteIp, requestedId, files)
        auditLog.record(remoteIp, "POST", path, 200, "session ${session.sessionId}")
        respondDownloadInfo(output, session)
    }

    private fun respondDownloadInfo(output: OutputStream, session: DownloadSession) {
        val dto = PrepareDownloadResponseDto(localInfo(), session.sessionId, session.files)
        respondJson(output, 200, LsJson.encodeToString(PrepareDownloadResponseDto.serializer(), dto))
    }

    private fun handleDownload(output: OutputStream, remoteIp: String, query: Map<String, String>) {
        val path = PREFIX + "download"
        val sessionId = query["sessionId"]
        val fileId = query["fileId"]
        if (sessionId == null || fileId == null) {
            respondEmpty(output, 400)
            return
        }
        val session = downloads.registry.get(sessionId, remoteIp)
        if (session == null || !session.approved) {
            auditLog.record(remoteIp, "GET", path, 403, "unknown session")
            respondEmpty(output, 403)
            return
        }
        val file = session.files[fileId]
        if (file == null) {
            auditLog.record(remoteIp, "GET", path, 403, "unknown file")
            respondEmpty(output, 403)
            return
        }
        val stream = downloads.open(fileId)
        if (stream == null) {
            auditLog.record(remoteIp, "GET", path, 404, "cannot open file")
            respondEmpty(output, 404)
            return
        }
        downloads.registry.touch(sessionId)
        try {
            stream.use { input ->
                writeStreamHeader(output, file.size, downloadDisposition(file.fileName))
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
            auditLog.record(remoteIp, "GET", path, 200, fileId)
        } catch (e: Exception) {
            Log.w(TAG, "download failed: ${file.fileName}", e)
            auditLog.record(remoteIp, "GET", path, 500, fileId)
        }
    }

    private fun writeStreamHeader(output: OutputStream, size: Long, disposition: String) {
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/octet-stream\r\n")
            append("Content-Length: ").append(size).append("\r\n")
            append("Content-Disposition: ").append(disposition).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private suspend fun clearPending(sessionId: String, job: Job?) {
        sessionLock.withLock {
            if (pendingSessionId == sessionId) {
                pendingSessionId = null
                pendingJob = null
            }
        }
    }

    /** Aborts an active incoming session (called from the UI). */
    fun cancelSession(sessionId: String) {
        scope.launch {
            var ended = false
            sessionLock.withLock {
                if (active?.id == sessionId) {
                    active?.cancelled = true
                    active = null
                    ended = true
                }
            }
            if (ended) delegate.onSessionEnd(sessionId)
        }
    }

    private fun copyBody(
        input: InputStream,
        target: OutputStream,
        digest: MessageDigest,
        isCancelled: () -> Boolean,
        onProgress: (Long) -> Unit,
    ) {
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        while (true) {
            if (isCancelled()) throw java.io.IOException("Upload cancelled")
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            digest.update(buffer, 0, read)
            target.write(buffer, 0, read)
            total += read
            onProgress(total)
        }
        target.flush()
    }

    private fun respondJson(output: OutputStream, status: Int, json: String) {
        val body = json.toByteArray()
        writeResponse(output, status, "application/json", body)
    }

    private fun respondEmpty(output: OutputStream, status: Int) {
        writeResponse(output, status, null, ByteArray(0))
    }

    private fun writeResponse(output: OutputStream, status: Int, contentType: String?, body: ByteArray) {
        val header = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            if (contentType != null) append("Content-Type: ").append(contentType).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray())
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        204 -> "No Content"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        409 -> "Conflict"
        429 -> "Too Many Requests"
        500 -> "Internal Server Error"
        else -> "Status"
    }

    private data class RequestHead(
        val method: String,
        val target: String,
        val headers: Map<String, String>,
    ) {
        fun contentLength(): Long? = headers["content-length"]?.toLongOrNull()

        val isChunked: Boolean
            get() = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
    }

    private fun readHead(input: InputStream): RequestHead? {
        var total = 0
        fun line(): String? {
            val sb = StringBuilder()
            while (true) {
                val b = input.read()
                if (b < 0) return if (sb.isEmpty()) null else sb.toString()
                total++
                if (total > MAX_HEAD_BYTES) return null
                if (b == '\n'.code) {
                    if (sb.endsWith("\r")) sb.setLength(sb.length - 1)
                    return sb.toString()
                }
                sb.append(b.toChar())
            }
        }
        val requestLine = line() ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 3) return null
        val headers = LinkedHashMap<String, String>()
        while (true) {
            val header = line() ?: break
            if (header.isEmpty()) break
            val idx = header.indexOf(':')
            if (idx <= 0) continue
            headers[header.substring(0, idx).trim().lowercase()] = header.substring(idx + 1).trim()
        }
        return RequestHead(parts[0].uppercase(), parts[1], headers)
    }

    private fun InputStream.readBody(head: RequestHead, readAll: (InputStream) -> ByteArray): ByteArray {
        var stream: InputStream = this
        val length = head.contentLength()
        if (head.isChunked) stream = ChunkedInputStream(this)
        else if (length != null) stream = FixedLengthInputStream(this, length)
        return readAll(stream)
    }

    private fun InputStream.readBytesLimited(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() > limit) throw IllegalStateException("Body too large")
        }
        return out.toByteArray()
    }

    private class FixedLengthInputStream(private val inner: InputStream, length: Long) : InputStream() {
        private var remaining = length
        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = inner.read()
            if (b >= 0) remaining--
            return b
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val read = inner.read(b, off, toRead)
            if (read > 0) remaining -= read
            return read
        }
    }

    private class ChunkedInputStream(private val inner: InputStream) : InputStream() {
        private var remaining = 0L
        private var done = false

        private fun ensureChunk(): Boolean {
            if (done) return false
            if (remaining > 0) return true
            // Consume CRLF left after the previous chunk.
            var b = inner.read()
            if (b == '\r'.code) b = inner.read()
            if (b == '\n'.code) b = inner.read()
            if (b < 0) { done = true; return false }
            val size = StringBuilder()
            while (b != '\r'.code && b != '\n'.code && b >= 0) {
                if (b != ';'.code) size.append(b.toChar()) else {
                    // Skip chunk extension.
                    while (b != '\n'.code && b >= 0) b = inner.read()
                    break
                }
                b = inner.read()
            }
            if (b == '\r'.code) inner.read()
            val parsed = size.toString().trim().toLongOrNull(16) ?: 0L
            if (parsed == 0L) {
                // Trailer headers until an empty line.
                while (true) {
                    val line = StringBuilder()
                    var c = inner.read()
                    while (c >= 0 && c != '\n'.code) { if (c != '\r'.code) line.append(c.toChar()); c = inner.read() }
                    if (line.isEmpty()) break
                }
                done = true
                return false
            }
            remaining = parsed
            return true
        }

        override fun read(): Int {
            if (!ensureChunk()) return -1
            val b = inner.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (!ensureChunk()) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val read = inner.read(b, off, toRead)
            if (read > 0) remaining -= read
            return read
        }
    }

    companion object {
        private const val TAG = "LocalSendServer"
        private const val PREFIX = "/api/localsend/v2/"
        private val INFO_PATHS = setOf(PREFIX + "info", "/api/localsend/v1/info")
        private val BODY_PATHS = setOf(PREFIX + "register", PREFIX + "prepare-upload", PREFIX + "upload")
        private const val MAX_CONNECTIONS = 16
        private const val MAX_HEAD_BYTES = 64 * 1024
        private const val MAX_JSON_BODY = 2 * 1024 * 1024
        private const val SOCKET_TIMEOUT_MS = 120_000
        private const val DECISION_TIMEOUT_MS = 120_000L
        private const val ACTIVE_IDLE_TIMEOUT_MS = 90_000L
        private const val CLEANUP_INTERVAL_MS = 20_000L
        private const val BUFFER_SIZE = 64 * 1024
        private const val MAX_REQUESTS_PER_MINUTE = 600
        private const val DOWNLOAD_TTL_MS = 10 * 60_000L
    }
}

/** Sliding window of failed PIN attempts per sender address. */
private class PinAttempts {
    private var windowStart = 0L
    private var failures = 0

    @Synchronized
    fun locked(): Boolean {
        val now = System.currentTimeMillis()
        if (now - windowStart > PIN_FAILURE_WINDOW_MS) return false
        return failures >= PIN_MAX_FAILURES
    }

    @Synchronized
    fun recordFailure() {
        val now = System.currentTimeMillis()
        if (now - windowStart > PIN_FAILURE_WINDOW_MS) {
            windowStart = now
            failures = 0
        }
        failures++
    }

    @Synchronized
    fun reset() {
        failures = 0
        windowStart = 0
    }

    private companion object {
        // Mirrors LocalSendServer's constants; kept local so the window is
        // self-contained.
        const val PIN_MAX_FAILURES = 20
        const val PIN_FAILURE_WINDOW_MS = 10 * 60_000L
    }
}

private class UploadSession(
    val id: String,
    val senderIp: String,
    val senderFingerprint: String?,
    val files: Map<String, FileDto>,
    val tokens: Map<String, String>,
    val remaining: MutableSet<String>,
    @Volatile var lastActivity: Long = System.currentTimeMillis(),
    @Volatile var cancelled: Boolean = false,
)

