package com.chikika.ultrasend

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.chikika.ultrasend.core.DEFAULT_PORT
import com.chikika.ultrasend.core.DownloadController
import com.chikika.ultrasend.core.DeviceIdentity
import com.chikika.ultrasend.core.addressRank
import com.chikika.ultrasend.core.isIpv6
import com.chikika.ultrasend.core.isPrivateAddress
import com.chikika.ultrasend.core.normalizeHost
import com.chikika.ultrasend.core.normalizeUserHost
import com.chikika.ultrasend.core.preferredBrowserHost
import com.chikika.ultrasend.core.DiscoveryService
import com.chikika.ultrasend.core.IdentityStore
import com.chikika.ultrasend.core.LocalSendServer
import com.chikika.ultrasend.core.PROTOCOL_VERSION
import com.chikika.ultrasend.core.PeerClient
import com.chikika.ultrasend.core.PeerContactKind
import com.chikika.ultrasend.core.PeerDevice
import com.chikika.ultrasend.core.PeerLogEntry
import com.chikika.ultrasend.core.RegisterDto
import com.chikika.ultrasend.core.WebReceiveServer
import com.chikika.ultrasend.core.WebShareServer
import com.chikika.ultrasend.data.FavoritesRepository
import com.chikika.ultrasend.data.HistoryRepository
import com.chikika.ultrasend.data.SettingsRepository
import com.chikika.ultrasend.data.TransferDirection
import com.chikika.ultrasend.data.TransferManager
import com.chikika.ultrasend.data.TransferLiveUpdate
import com.chikika.ultrasend.data.TransferNotifier
import com.chikika.ultrasend.data.TransferStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.NetworkInterface
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class ServerState(
    val running: Boolean = false,
    val port: Int = DEFAULT_PORT,
    val addresses: List<String> = emptyList(),
    val error: String? = null,
)

data class WebShareState(
    val url: String,
    val pairUrl: String,
    val code: String,
    val fileCount: Int,
    val port: Int,
    val reachableOverWifi: Boolean,
)

data class WebReceiveState(
    val url: String,
    val port: Int,
    val reachableOverWifi: Boolean,
    val pinRequired: Boolean,
)

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Unhandled error in AppContainer", e)
        }
    )
    private val lifecycleLock = Mutex()

    // Key generation and disk IO run on the IO thread when the identity is
    // first needed, never on the Application.onCreate thread.
    private val identity: DeviceIdentity by lazy { IdentityStore.loadOrCreate(appContext) }
    private val _fingerprint = MutableStateFlow("")
    val fingerprint: StateFlow<String> = _fingerprint.asStateFlow()
    val settings = SettingsRepository(context)
    val history = HistoryRepository(context)
    val favorites = FavoritesRepository(context)
    private val transferNotifier = TransferNotifier(appContext)
    private val liveUpdate = TransferLiveUpdate(appContext)
    val client = PeerClient(::identity)

    private val _peers = MutableStateFlow<List<PeerDevice>>(emptyList())
    val peers: StateFlow<List<PeerDevice>> = _peers.asStateFlow()

    /** Retained per-device contact observations, capped like LocalSend's discovery store. */
    private val _peerLogs = MutableStateFlow<Map<String, List<PeerLogEntry>>>(emptyMap())
    val peerLogs: StateFlow<Map<String, List<PeerLogEntry>>> = _peerLogs.asStateFlow()

    private val _serverState = MutableStateFlow(ServerState())
    val serverState: StateFlow<ServerState> = _serverState.asStateFlow()

    /** Files handed to us by ACTION_SEND / ACTION_SEND_MULTIPLE. */
    private val _pendingShare = MutableStateFlow<List<Uri>>(emptyList())
    val pendingShare: StateFlow<List<Uri>> = _pendingShare.asStateFlow()

    /** Plain text handed to us by ACTION_SEND (text/plain). */
    private val _pendingSharedText = MutableStateFlow<String?>(null)
    val pendingSharedText: StateFlow<String?> = _pendingSharedText.asStateFlow()

    private val _webShare = MutableStateFlow<WebShareState?>(null)
    val webShare: StateFlow<WebShareState?> = _webShare.asStateFlow()

    private val _webSharePending = MutableStateFlow<List<WebShareServer.BrowserAccessRequest>>(emptyList())
    val webSharePending: StateFlow<List<WebShareServer.BrowserAccessRequest>> = _webSharePending.asStateFlow()

    private var webShareServer: WebShareServer? = null

    private val _webReceive = MutableStateFlow<WebReceiveState?>(null)
    val webReceive: StateFlow<WebReceiveState?> = _webReceive.asStateFlow()

    private val _browserUploadPending = MutableStateFlow<List<WebReceiveServer.UploadRequest>>(emptyList())
    val browserUploadPending: StateFlow<List<WebReceiveServer.UploadRequest>> = _browserUploadPending.asStateFlow()

    private val browserAnswers = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    private var webReceiveServer: WebReceiveServer? = null

    val transfers = TransferManager(
        context = context,
        settings = settings,
        history = history,
        favorites = favorites,
        client = client,
        localInfo = ::localInfo,
        onPeer = ::onPeer,
    )

    /** Serves LocalSend's web-send download API from the files offered by web share. */
    private val downloads = DownloadController(appContext.contentResolver) {
        webShareServer?.files.orEmpty()
    }

    val server = LocalSendServer(::identity, ::localInfo, transfers, downloads)
    val discovery = DiscoveryService(context, ::identity, ::localInfo, client, ::onPeer, ::onMulticast)

    @Volatile
    private var port: Int = 0

    @Volatile
    private var started = false

    private var monitorJob: Job? = null
    private var pruneJob: Job? = null

    fun localInfo(): RegisterDto = RegisterDto(
        alias = settings.alias.value,
        version = PROTOCOL_VERSION,
        deviceModel = settings.deviceModel.value,
        deviceType = settings.deviceType.value,
        fingerprint = identity.fingerprint,
        port = port,
        protocol = "https",
        download = downloads.hasOffer(),
    )

    /** Loads the identity off the main thread. Called only when the service is on. */
    fun prepareIdentity() {
        scope.launch { _fingerprint.value = identity.fingerprint }
    }

    fun start() {
        synchronized(this) {
            if (started) return
            started = true
        }
        // Loading identity here means it is only paid for when the service is on.
        prepareIdentity()
        if (needsLocalNetworkPermission()) {
            // Android 17+ local network protection blocks every LAN socket until
            // the user grants ACCESS_LOCAL_NETWORK from the Activity. Keep the
            // start intent so the permission callback can finish it.
            Log.i(TAG, "Local network permission not granted; deferring listener start")
            return
        }
        requestStartInternal()
    }

    /**
     * True only on API 37+ when the platform actually declares ACCESS_LOCAL_NETWORK
     * and it has not been granted. Older versions, and ROMs where the split
     * permission was never materialised, have no local network restriction and
     * must be allowed to start without a runtime grant.
     */
    fun needsLocalNetworkPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 37) return false
        val declared = try {
            appContext.packageManager.getPermissionInfo(LOCAL_NETWORK_PERMISSION, 0) != null
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
        return declared && ContextCompat.checkSelfPermission(
            appContext, LOCAL_NETWORK_PERMISSION
        ) != PackageManager.PERMISSION_GRANTED
    }

    /**
     * Called from MainActivity after the ACCESS_LOCAL_NETWORK result. A grant
     * completes a start that was deferred because permission was missing.
     */
    fun onLocalNetworkPermissionResult(granted: Boolean) {
        if (!granted) return
        val wantStart = synchronized(this) { started }
        if (wantStart) requestStartInternal()
    }

    private fun requestStartInternal() {
        // Serialise start/stop on one lock so a fast toggle cannot apply them
        // out of order (stop landing after the new start and closing its socket).
        scope.launch {
            lifecycleLock.withLock {
                if (started && port == 0) startInternal()
            }
        }
    }

    private fun startInternal() {
        try {
            port = server.start()
            _serverState.value = ServerState(
                running = true,
                port = port,
                addresses = localAddresses(),
            )
            discovery.start()
        } catch (e: Exception) {
            Log.w(TAG, "Cannot start listener", e)
            _serverState.value = ServerState(running = false, error = e.message)
        }
        pruneJob?.cancel()
        pruneJob = scope.launch {
            while (isActive) {
                delay(10_000)
                prunePeers()
            }
        }
        if (monitorJob == null) {
            monitorJob = scope.launch {
                combine(
                    transfers.transfers,
                    transfers.incoming,
                    serverState,
                ) { sessions, incoming, state ->
                    transferNotifier.update(sessions)
                    liveUpdate.update(sessions, incoming, state)
                }.collect { }
            }
        }
    }

    fun announce() {
        scope.launch { discovery.announce() }
    }

    /** Stops every listener; the container can be started again later. */
    fun stop() {
        synchronized(this) {
            if (!started) return
            started = false
        }
        scope.launch {
            lifecycleLock.withLock {
                if (!started) stopInternal()
            }
        }
    }

    private fun stopInternal() {
        pruneJob?.cancel()
        pruneJob = null
        runCatching { discovery.stop() }.onFailure { }
        runCatching { server.stop() }.onFailure { }
        transfers.cancelActive()
        stopWebShareInternal()
        stopWebReceiveInternal()
        port = 0
        _peers.value = emptyList()
        _serverState.value = ServerState(running = false)
        transferNotifier.clear()
    }

    /** Applies the settings toggle and persists it so a restart honours it. */
    fun setServiceEnabled(enabled: Boolean) {
        settings.setServiceEnabled(enabled)
        if (enabled) {
            start()
        } else {
            stop()
            _fingerprint.value = ""
        }
    }

    /** Adds a device by IP, bypassing multicast discovery. */
    fun addDevice(host: String, port: Int, onDone: (Boolean) -> Unit) {
        val address = normalizeUserHost(host)
        scope.launch {
            val result = client.register(address, port, "https", localInfo())
                ?: client.register(address, port, "http", localInfo())
            if (result == null) {
                onDone(false)
                return@launch
            }
            val info = result.info
            onPeer(
                PeerDevice(
                    fingerprint = (result.certFingerprint ?: info.fingerprint).uppercase(),
                    alias = info.alias,
                    deviceModel = info.deviceModel,
                    deviceType = info.deviceType ?: "mobile",
                    host = address,
                    port = info.port,
                    protocol = info.protocol,
                    version = info.version,
                ),
                PeerContactKind.OUTBOUND,
            )
            onDone(true)
        }
    }

    fun acceptIncoming(sessionId: String) = transfers.acceptIncoming(sessionId)

    fun declineIncoming(sessionId: String) = transfers.declineIncoming(sessionId)

    fun cancelTransfer(transferId: String) {
        val session = transfers.transfers.value.firstOrNull { it.id == transferId } ?: return
        when {
            session.direction == TransferDirection.RECEIVE &&
                (session.status == TransferStatus.WAITING || session.status == TransferStatus.WAITING_PIN) ->
                transfers.respondToIncoming(session.sessionId, null)
            session.direction == TransferDirection.RECEIVE && session.sessionId != null -> {
                server.cancelSession(session.sessionId)
                transfers.markCancelled(transferId)
            }
            else -> transfers.cancelTransfer(transferId)
        }
    }

    // ---- share intent ----

    fun offerSharedUris(uris: List<Uri>) {
        if (uris.isNotEmpty()) _pendingShare.value = uris
    }

    fun consumeSharedUris() {
        _pendingShare.value = emptyList()
    }

    fun offerSharedText(text: String) {
        if (text.isNotBlank()) _pendingSharedText.value = text
    }

    fun consumeSharedText() {
        _pendingSharedText.value = null
    }

    // ---- browser sharing ----

    fun startWebShare(uris: List<Uri>, onResult: (Boolean) -> Unit = {}) {
        if (uris.isEmpty()) {
            onResult(false)
            return
        }
        scope.launch {
            stopWebShareInternal()
            stopWebReceiveInternal()
            val files = uris.mapNotNull { uri ->
                val (name, size) = runCatching { client.fileMetadata(appContext.contentResolver, uri) }
                    .getOrNull() ?: return@mapNotNull null
                WebShareServer.ShareFile(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    size = size,
                    mime = runCatching { appContext.contentResolver.getType(uri) }.getOrNull()
                        ?: "application/octet-stream",
                    uri = uri,
                )
            }
            if (files.isEmpty()) {
                onResult(false)
                return@launch
            }
            val server = WebShareServer(
                context = appContext,
                senderAlias = settings.alias.value,
                files = files,
                onPendingChanged = { _webSharePending.value = it },
                onExpired = {
                    _webShare.value = null
                    _webSharePending.value = emptyList()
                },
            )
            try {
                val webPort = server.start()
                webShareServer = server
                val addresses = localAddressesStatic()
                val host = preferredBrowserHost(addresses)
                val resolvedHost = host ?: "127.0.0.1"
                _webShare.value = WebShareState(
                    url = server.indexUrl(resolvedHost),
                    pairUrl = server.pairUrl(resolvedHost),
                    code = server.code,
                    fileCount = files.size,
                    port = webPort,
                    reachableOverWifi = host != null && isPrivate(host),
                )
                // The `download` capability flag just changed; re-announce so
                // peers do not wait for the next 30 s multicast interval.
                announce()
                onResult(true)
            } catch (e: Exception) {
                server.stop()
                _webShare.value = null
                onResult(false)
            }
        }
    }

    fun stopWebShare() {
        scope.launch { stopWebShareInternal() }
    }

    fun approveBrowser(clientId: String) {
        webShareServer?.approve(clientId)
    }

    fun denyBrowser(clientId: String) {
        webShareServer?.deny(clientId)
    }

    private fun stopWebShareInternal() {
        webShareServer?.stop()
        webShareServer = null
        downloads.clear()
        _webShare.value = null
        _webSharePending.value = emptyList()
        announce()
    }

    // ---- web receive (browser -> phone) ----

    private val browserSink = object : WebReceiveServer.UploadSink {
        override suspend fun requestUpload(request: WebReceiveServer.UploadRequest): String? {
            if (!settings.autoAcceptBrowser.value) {
                val answer = CompletableDeferred<Boolean>()
                browserAnswers[request.id] = answer
                _browserUploadPending.value = _browserUploadPending.value + request
                val approved = try {
                    withTimeoutOrNull(BROWSER_APPROVAL_TIMEOUT_MS) { answer.await() } ?: false
                } finally {
                    browserAnswers.remove(request.id)
                    _browserUploadPending.value = _browserUploadPending.value.filterNot { it.id == request.id }
                }
                if (!approved) return null
            }
            return transfers.beginBrowserUpload(request.name, request.size)
        }

        override fun open(handle: String, name: String, mime: String, size: Long): Boolean =
            transfers.openBrowserUpload(handle, mime)

        override fun write(handle: String, buffer: ByteArray, length: Int): Boolean =
            transfers.writeBrowserUpload(handle, buffer, length)

        override fun progress(handle: String, bytes: Long) = transfers.reportBrowserProgress(handle, bytes)

        override fun finish(handle: String, success: Boolean): Boolean =
            transfers.finishBrowserUpload(handle, success)
    }

    fun startWebReceive() {
        scope.launch {
            stopWebReceiveInternal()
            stopWebShareInternal()
            val server = WebReceiveServer(
                context = appContext,
                alias = settings.alias.value,
                pinProvider = { settings.pin.value.takeIf { it.isNotBlank() } },
                sink = browserSink,
                onExpired = {
                    _webReceive.value = null
                    _browserUploadPending.value = emptyList()
                    settings.refreshPin()
                },
            )
            try {
                val webPort = server.start()
                webReceiveServer = server
                val addresses = localAddressesStatic()
                val host = preferredBrowserHost(addresses)
                _webReceive.value = WebReceiveState(
                    url = server.url(host ?: "127.0.0.1"),
                    port = webPort,
                    reachableOverWifi = host != null && isPrivate(host),
                    pinRequired = settings.pin.value.isNotBlank(),
                )
            } catch (e: Exception) {
                server.stop()
                _webReceive.value = null
            }
        }
    }

    fun stopWebReceive() {
        scope.launch { stopWebReceiveInternal() }
    }

    fun approveBrowserUpload(id: String) {
        browserAnswers[id]?.complete(true)
    }

    fun denyBrowserUpload(id: String) {
        browserAnswers[id]?.complete(false)
    }

    private fun stopWebReceiveInternal() {
        webReceiveServer?.stop()
        webReceiveServer = null
        _webReceive.value = null
        _browserUploadPending.value = emptyList()
        settings.refreshPin()
    }

    private fun onPeer(peer: PeerDevice, kind: PeerContactKind) {
        if (peer.fingerprint.equals(identity.fingerprint, ignoreCase = true)) return
        val current = _peers.value.associateBy { it.fingerprint }.toMutableMap()
        // Keep the better address of a multi-homed peer: global IPv6 > IPv4 >
        // link-local IPv6. A late link-local announcement must not replace a
        // working IPv4 route (LocalSend's get_ranked_channels does the same).
        val existing = current[peer.fingerprint]
        val best = if (existing != null && addressRank(existing.host) > addressRank(peer.host)) {
            existing.copy(lastSeen = maxOf(existing.lastSeen, peer.lastSeen))
        } else {
            peer
        }
        current[peer.fingerprint] = best
        _peers.value = current.values.sortedByDescending { it.lastSeen }
        transfers.rememberPeer(best)
        recordPeerLog(
            peer.fingerprint,
            PeerLogEntry(
                at = System.currentTimeMillis(),
                kind = kind,
                protocol = peer.protocol.uppercase(),
                host = peer.host,
            ),
        )
    }

    /** Records a received multicast announcement against the announcing device. */
    fun onMulticast(fingerprint: String, host: String) {
        val key = fingerprint.uppercase()
        if (key.equals(identity.fingerprint, ignoreCase = true)) return
        recordPeerLog(
            key,
            PeerLogEntry(
                at = System.currentTimeMillis(),
                kind = PeerContactKind.MULTICAST,
                protocol = "",
                host = host,
            ),
        )
    }

    private fun recordPeerLog(fingerprint: String, entry: PeerLogEntry) {
        val retained = (_peerLogs.value[fingerprint].orEmpty() + entry).takeLast(MAX_PEER_LOGS)
        _peerLogs.value = _peerLogs.value + (fingerprint to retained)
    }

    private fun prunePeers() {
        val cutoff = System.currentTimeMillis() - PEER_TTL_MS
        _peers.value = _peers.value.filter { it.lastSeen >= cutoff }
    }

    /** Addresses shown in the UI: IPv4 only, matching the LocalSend status card. */
    fun localAddresses(): List<String> = localAddressesStatic().filterNot(::isIpv6)

    companion object {
        private const val TAG = "AppContainer"
        const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
        private const val PEER_TTL_MS = 40_000L
        private const val MAX_PEER_LOGS = 100
        private const val BROWSER_APPROVAL_TIMEOUT_MS = 60_000L

        fun localAddressesStatic(): List<String> {
            return runCatching {
                NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .filterNot { it.isLoopbackAddress }
                    // Link-local IPv6 needs a scope the peer cannot know, so it
                    // is never advertised (LocalSend does the same).
                    .filterNot { address ->
                        address is java.net.Inet6Address && address.isLinkLocalAddress
                    }
                    .map(::normalizeHost)
                    .distinct()
            }.getOrDefault(emptyList())
        }

        private fun isPrivate(address: String): Boolean = isPrivateAddress(address)
    }
}