package com.chikika.ultrasend

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import com.chikika.ultrasend.core.DEFAULT_PORT
import com.chikika.ultrasend.core.DeviceIdentity
import com.chikika.ultrasend.core.DiscoveryService
import com.chikika.ultrasend.core.IdentityStore
import com.chikika.ultrasend.core.LocalSendServer
import com.chikika.ultrasend.core.PROTOCOL_VERSION
import com.chikika.ultrasend.core.PeerClient
import com.chikika.ultrasend.core.PeerDevice
import com.chikika.ultrasend.core.RegisterDto
import com.chikika.ultrasend.data.SettingsRepository
import com.chikika.ultrasend.data.TransferManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface

data class ServerState(
    val running: Boolean = false,
    val port: Int = DEFAULT_PORT,
    val addresses: List<String> = emptyList(),
    val error: String? = null,
)

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val identity: DeviceIdentity = IdentityStore.loadOrCreate(context.filesDir)
    val settings = SettingsRepository(context)
    val client = PeerClient(identity)

    private val _peers = MutableStateFlow<List<PeerDevice>>(emptyList())
    val peers: StateFlow<List<PeerDevice>> = _peers.asStateFlow()

    private val _serverState = MutableStateFlow(ServerState())
    val serverState: StateFlow<ServerState> = _serverState.asStateFlow()

    val transfers = TransferManager(
        context = context,
        identity = identity,
        settings = settings,
        client = client,
        localInfo = ::localInfo,
        onPeer = ::onPeer,
    )

    val server = LocalSendServer(identity, ::localInfo, transfers)
    val discovery = DiscoveryService(context, identity, ::localInfo, client, ::onPeer)

    @Volatile
    private var port: Int = 0

    @Volatile
    private var started = false

    fun localInfo(): RegisterDto = RegisterDto(
        alias = settings.alias.value,
        version = PROTOCOL_VERSION,
        deviceModel = settings.deviceModel,
        deviceType = "mobile",
        fingerprint = identity.fingerprint,
        port = port,
        protocol = "https",
        download = false,
    )

    fun start() {
        if (started) return
        started = true
        try {
            port = server.start()
            _serverState.value = ServerState(
                running = true,
                port = port,
                addresses = localAddresses(),
            )
            discovery.start()
        } catch (e: Exception) {
            _serverState.value = ServerState(running = false, error = e.message)
        }
        scope.launch {
            while (isActive) {
                delay(60_000)
                prunePeers()
            }
        }
    }

    fun announce() = discovery.announce()

    /** Adds a device by IP, bypassing multicast discovery. */
    fun addDevice(host: String, port: Int, onDone: (Boolean) -> Unit) {
        scope.launch {
            val result = client.register(host, port, "https", localInfo())
                ?: client.register(host, port, "http", localInfo())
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
                    host = host,
                    port = info.port,
                    protocol = info.protocol,
                )
            )
            onDone(true)
        }
    }

    fun cancelTransfer(transferId: String) {
        val session = transfers.transfers.value.firstOrNull { it.id == transferId } ?: return
        when {
            session.direction == com.chikika.ultrasend.data.TransferDirection.RECEIVE &&
                session.status == com.chikika.ultrasend.data.TransferStatus.WAITING -> transfers.respondToIncoming(null)
            session.direction == com.chikika.ultrasend.data.TransferDirection.RECEIVE &&
                session.sessionId != null -> {
                server.cancelSession(session.sessionId)
                transfers.markCancelled(transferId)
            }
            else -> transfers.cancelTransfer(transferId)
        }
    }

    private fun onPeer(peer: PeerDevice) {
        if (peer.fingerprint.equals(identity.fingerprint, ignoreCase = true)) return
        val current = _peers.value.associateBy { it.fingerprint }.toMutableMap()
        current[peer.fingerprint] = peer
        _peers.value = current.values.sortedByDescending { it.lastSeen }
        transfers.rememberPeer(peer)
    }

    private fun prunePeers() {
        val cutoff = System.currentTimeMillis() - PEER_TTL_MS
        _peers.value = _peers.value.filter { it.lastSeen >= cutoff }
    }

    fun localAddresses(): List<String> = localAddressesStatic()

    companion object {
        private const val PEER_TTL_MS = 5 * 60_000L

        fun localAddressesStatic(): List<String> {
            return runCatching {
                NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<Inet4Address>()
                    .filterNot { it.isLoopbackAddress }
                    .mapNotNull { it.hostAddress }
                    .distinct()
            }.getOrDefault(emptyList())
        }
    }
}