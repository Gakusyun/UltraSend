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
 * peer certificate fingerprint. IPv4 and LocalSend's IPv6 extension run in
 * parallel; a failure on either family never disables the other.
 */
class DiscoveryService(
    context: Context,
    private val identity: () -> DeviceIdentity,
    private val localInfo: () -> RegisterDto,
    private val client: PeerClient,
    private val onPeer: (PeerDevice, PeerContactKind) -> Unit,
    private val onMulticast: (String, String) -> Unit,
) {
    private class Binding(
        val socket: MulticastSocket,
        val group: InetAddress,
        val interfaces: List<NetworkInterface>,
    )

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Unhandled discovery error", e)
        }
    )
    private var bindings: List<Binding> = emptyList()
    private val receiveJobs = mutableListOf<Job>()
    private var multicastLock: WifiManager.MulticastLock? = null

    @Volatile
    private var running = false

    @Volatile
    private var announceJob: Job? = null

    private val lastRegister = HashMap<String, Long>()

    fun start() {
        if (running) return
        acquireLock()
        val opened = openSockets()
        if (opened.isEmpty()) {
            Log.w(TAG, "Could not open multicast sockets")
            releaseLock()
            return
        }
        running = true
        bindings = opened
        opened.forEach { binding ->
            receiveJobs += scope.launch { receiveLoop(binding) }
        }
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

    private fun multicastInterfaces(): List<NetworkInterface> =
        NetworkInterface.getNetworkInterfaces().toList().filter {
            runCatching { it.isUp && it.supportsMulticast() && !it.isLoopback }.getOrDefault(false)
        }

    private fun openSockets(): List<Binding> {
        val result = mutableListOf<Binding>()
        val interfaces = multicastInterfaces()
        // IPv4 baseline.
        runCatching {
            val group = InetAddress.getByName(MULTICAST_GROUP)
            val socket = MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(DEFAULT_PORT))
                timeToLive = 1
                loopbackMode = true
            }
            var joined = false
            for (ni in interfaces) {
                joined = runCatching { socket.joinGroup(InetSocketAddress(group, DEFAULT_PORT), ni) }
                    .isSuccess || joined
            }
            if (!joined) runCatching { socket.joinGroup(group) }.onFailure { }
            Log.i(TAG, "IPv4 multicast ready on ${interfaces.size} interfaces")
            result += Binding(socket, group, interfaces)
        }.onFailure { Log.w(TAG, "IPv4 multicast socket failed", it) }

        // LocalSend's IPv6 extension: bind :: with reuse so it can coexist
        // with the IPv4 socket, and join the group once per interface index.
        runCatching {
            val group = InetAddress.getByName(MULTICAST_GROUP_V6)
            val socket = MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("::"), DEFAULT_PORT))
                loopbackMode = true
            }
            val usable = interfaces.filter { runCatching { it.index > 0 }.getOrDefault(false) }
            var joined = false
            for (ni in usable) {
                joined = runCatching { socket.joinGroup(InetSocketAddress(group, DEFAULT_PORT), ni) }
                    .isSuccess || joined
            }
            if (joined) {
                Log.i(TAG, "IPv6 multicast ready on ${usable.size} interfaces")
                result += Binding(socket, group, usable)
            } else {
                socket.close()
            }
        }.onFailure { Log.w(TAG, "IPv6 multicast socket failed", it) }

        return result
    }

    private suspend fun receiveLoop(binding: Binding) {
        val buffer = ByteArray(64 * 1024)
        while (running) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                binding.socket.receive(packet)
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
            val address = packet.address ?: continue
            Log.d(TAG, "multicast from ${normalizeHost(address)} on ${binding.group.hostAddress}")
            val host = normalizeHost(address)
            onMulticast(message.fingerprint, host)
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
                    version = info.version,
                ),
                PeerContactKind.OUTBOUND,
            )
        }
    }

    fun announce() {
        val json = runCatching {
            LsJson.encodeToString(MulticastMessageDto.serializer(), localInfo().toMulticast())
        }.getOrNull() ?: return
        val bytes = json.toByteArray(Charsets.UTF_8)
        for (binding in bindings) {
            val targets = binding.interfaces.ifEmpty { multicastInterfaces() }
            for (ni in targets) {
                runCatching {
                    binding.socket.networkInterface = ni
                    binding.socket.send(DatagramPacket(bytes, bytes.size, binding.group, DEFAULT_PORT))
                }.onFailure { Log.d(TAG, "announce failed on ${ni.name}: ${it.message}") }
            }
        }
    }

    fun stop() {
        running = false
        receiveJobs.forEach { it.cancel() }
        receiveJobs.clear()
        announceJob?.cancel()
        announceJob = null
        bindings.forEach { runCatching { it.socket.close() }.onFailure { } }
        bindings = emptyList()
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
