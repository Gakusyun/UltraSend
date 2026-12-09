package com.chikika.ultrasend.core

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface

/**
 * UDP multicast discovery. Announcements are one-way; every device that hears
 * one answers with an HTTP register request, which also establishes the
 * peer certificate fingerprint.
 */
class DiscoveryService(
    context: Context,
    private val identity: () -> DeviceIdentity,
    private val localInfo: () -> RegisterDto,
    private val client: PeerClient,
    private val onPeer: (PeerDevice) -> Unit,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Unhandled discovery error", e)
        }
    )
    private var socket: MulticastSocket? = null
    private var receiveJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var interfaces: List<NetworkInterface> = emptyList()

    @Volatile
    private var running = false

    @Volatile
    private var announceJob: Job? = null

    private val lastRegister = HashMap<String, Long>()

    fun start() {
        if (running) return
        acquireLock()
        val net = openSocket()
        if (net == null) {
            Log.w(TAG, "Could not open multicast socket")
            releaseLock()
            return
        }
        running = true
        receiveJob = scope.launch { receiveLoop(net) }
        announceJob = scope.launch {
            while (isActive) {
                announce()
                delay(ANNOUNCE_INTERVAL_MS)
            }
        }
        announce()
    }

    private fun acquireLock() {
        if (multicastLock != null) return
        runCatching {
            val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            multicastLock = wifi.createMulticastLock("ultrasend-discovery").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.onFailure { Log.w(TAG, "multicast lock failed", it) }
    }

    private fun releaseLock() {
        multicastLock?.release()
        multicastLock = null
    }

    private fun openSocket(): MulticastSocket? {
        return runCatching {
            val group = InetAddress.getByName(MULTICAST_GROUP)
            val s = MulticastSocket(null)
            s.reuseAddress = true
            s.bind(InetSocketAddress(DEFAULT_PORT))
            s.timeToLive = 1
            s.loopbackMode = true
            val candidates = NetworkInterface.getNetworkInterfaces().toList().filter {
                runCatching { it.isUp && it.supportsMulticast() && !it.isLoopback }.getOrDefault(false)
            }
            interfaces = candidates
            var joined = false
            for (ni in candidates) {
                val ok = runCatching {
                    s.joinGroup(InetSocketAddress(group, DEFAULT_PORT), ni)
                }.isSuccess
                joined = joined || ok
            }
            if (!joined) {
                runCatching { s.joinGroup(group) }.onFailure { }
            }
            socket = s
            s
        }.onFailure { Log.w(TAG, "multicast socket failed", it) }.getOrNull()
    }

    private suspend fun receiveLoop(s: MulticastSocket) {
        val buffer = ByteArray(64 * 1024)
        while (running) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                s.receive(packet)
            } catch (e: Exception) {
                if (running) Log.d(TAG, "receive stopped: ${e.message}")
                break
            }
            val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
            val message = runCatching {
                LsJson.decodeFromString(MulticastMessageDto.serializer(), text)
            }.getOrNull() ?: continue
            if (message.fingerprint.equals(identity().fingerprint, ignoreCase = true)) continue
            if (!message.version.startsWith("2.")) continue
            val host = packet.address?.hostAddress ?: continue
            registerPeer(host, message)
        }
    }

    private fun registerPeer(host: String, message: MulticastMessageDto) {
        val now = System.currentTimeMillis()
        // Debounce by the packet's source address, not the self-reported
        // fingerprint, so a spoofed announcement cannot suppress a real peer.
        synchronized(lastRegister) {
            val last = lastRegister[host] ?: 0
            if (now - last < REGISTER_DEBOUNCE_MS) return
            lastRegister[host] = now
        }
        scope.launch {
            val result = client.register(host, message.port, message.protocol, localInfo()) ?: return@launch
            val info = result.info
            onPeer(
                PeerDevice(
                    fingerprint = (result.certFingerprint ?: info.fingerprint).uppercase(),
                    alias = info.alias,
                    deviceModel = info.deviceModel,
                    deviceType = info.deviceType ?: "desktop",
                    host = host,
                    port = info.port,
                    protocol = info.protocol,
                )
            )
        }
    }

    fun announce() {
        val s = socket ?: return
        runCatching {
            val json = LsJson.encodeToString(MulticastMessageDto.serializer(), localInfo().toMulticast())
            val bytes = json.toByteArray(Charsets.UTF_8)
            val group = InetAddress.getByName(MULTICAST_GROUP)
            val targets = interfaces.ifEmpty {
                // InetAddress.getLocalHost() throws UnknownHostException on many
                // Android builds, which used to crash the announce coroutine.
                NetworkInterface.getNetworkInterfaces().toList().filter {
                    runCatching { it.isUp && it.supportsMulticast() && !it.isLoopback }.getOrDefault(false)
                }
            }
            for (ni in targets) {
                runCatching {
                    s.networkInterface = ni
                    val packet = DatagramPacket(bytes, bytes.size, group, DEFAULT_PORT)
                    s.send(packet)
                }.onFailure { }
            }
        }.onFailure { Log.d(TAG, "announce failed: ${it.message}") }
    }

    fun stop() {
        running = false
        receiveJob?.cancel()
        announceJob?.cancel()
        receiveJob = null
        announceJob = null
        socket?.close()
        socket = null
        releaseLock()
    }

    private fun RegisterDto.toMulticast() = MulticastMessageDto(
        alias = alias,
        version = version,
        deviceModel = deviceModel,
        deviceType = deviceType,
        fingerprint = fingerprint,
        port = port,
        protocol = protocol,
        download = download,
    )

    companion object {
        private const val TAG = "Discovery"
        private const val ANNOUNCE_INTERVAL_MS = 30_000L
        private const val REGISTER_DEBOUNCE_MS = 2_000L
    }
}
