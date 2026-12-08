package com.chikika.ultrasend.appfunctions

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionElementNotFoundException
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionNotSupportedException
import androidx.appfunctions.AppFunctionPermissionRequiredException
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import androidx.appfunctions.AppFunctionUriValueConstraint
import com.chikika.ultrasend.MainActivity
import com.chikika.ultrasend.UltraSendApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

/** Identity and listener status of this UltraSend device. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class DeviceInfo(
    /** The name shown to other devices on the local network. */
    val alias: String,
    /** The hardware model reported to other devices. */
    val deviceModel: String,
    /** Device category: mobile, desktop, web, headless or server. */
    val deviceType: String,
    /** Uppercase SHA-256 certificate fingerprint that identifies this device. */
    val fingerprint: String,
    /** LocalSend protocol version used by this device. */
    val protocolVersion: String,
    /** Whether the background receiving listener is running. */
    val receivingEnabled: Boolean,
    /** TCP port used for incoming transfers, or 0 when the listener is off. */
    val port: Int,
    /** IPv4 addresses of this device on the local network. */
    val addresses: List<String>,
)

/** A device discovered on the local network that can exchange files. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class NearbyDevice(
    /** The name the device reports for itself. */
    val alias: String,
    /** Uppercase SHA-256 certificate fingerprint that identifies the device. */
    val fingerprint: String,
    /** Device category: mobile, desktop, web, headless or server. */
    val deviceType: String,
    /** IPv4 host address of the device. */
    val host: String,
    /** TCP port used for LocalSend transfers. */
    val port: Int,
    /** Whether the user has starred this device as a favorite. */
    val isFavorite: Boolean,
    /** When the device was last seen on the network. */
    val lastSeen: Instant,
)

/** Devices currently visible on the local network. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class NearbyDeviceList(
    /** The visible devices, most recently seen first. */
    val devices: List<NearbyDevice>,
)

/** One completed, declined, cancelled or failed file transfer. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class TransferRecord(
    /** Transfer ID; match it with the ID returned by sendFileToPeer. */
    val id: String,
    /** Either send or receive. */
    val direction: String,
    /** The name of the other device. */
    val peerName: String,
    /** Transfer status: COMPLETED, DECLINED, CANCELLED or FAILED. */
    val status: String,
    /** When the transfer happened. */
    val timestamp: Instant,
    /** Combined size of the transferred files in bytes. */
    val totalBytes: Long,
    /** Names of the files in this transfer. */
    val fileNames: List<String>,
    /** Error message when the transfer failed, otherwise null. */
    val error: String?,
)

/** Recent file transfers recorded by UltraSend. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class TransferHistory(
    /** Transfers ordered from newest to oldest. */
    val transfers: List<TransferRecord>,
)

/** Confirmation that an outgoing transfer has been queued. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class SendResult(
    /** ID of the new transfer; use getRecentTransfers to check its outcome. */
    val transferId: String,
    /** Name of the destination device. */
    val peerAlias: String,
    /** Number of files handed to the transfer. */
    val fileCount: Int,
)

/**
 * Exposes UltraSend's safe, read-oriented capabilities to on-device AI agents.
 *
 * The generated service is declared in AndroidManifest.xml; only one service
 * may handle the platform AppFunctionService action before API 36.
 */
@RequiresApi(36)
@AppFunctionServiceEntryPoint(
    serviceName = "UltraSendAppFunctionService",
    appFunctionXmlFileName = "ultrasend_app_function_service",
)
abstract class BaseUltraSendAppFunctionService : AppFunctionService() {
    private val container by lazy { UltraSendApp.container(applicationContext) }

    /**
     * Reports this device's identity, LocalSend protocol version and receiving status.
     *
     * Use this when the user asks for the name or fingerprint of this device.
     * @return The current device identity and listener status.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getDeviceInfo(): DeviceInfo = withContext(Dispatchers.IO) {
        val info = container.localInfo()
        val state = container.serverState.value
        DeviceInfo(
            alias = info.alias,
            deviceModel = info.deviceModel ?: "",
            deviceType = info.deviceType ?: "mobile",
            fingerprint = info.fingerprint,
            protocolVersion = info.version,
            receivingEnabled = state.running,
            port = state.port,
            addresses = state.addresses,
        )
    }

    /**
     * Lists nearby LocalSend devices that this device can exchange files with.
     *
     * Discovery is local-network only; call this while UltraSend is receiving.
     * @return The currently visible devices, most recently seen first.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun listNearbyDevices(): NearbyDeviceList = withContext(Dispatchers.IO) {
        val favorites = container.favorites.favorites.value
        NearbyDeviceList(
            devices = container.peers.value.map { peer ->
                NearbyDevice(
                    alias = peer.alias,
                    fingerprint = peer.fingerprint,
                    deviceType = peer.deviceType,
                    host = peer.host,
                    port = peer.port,
                    isFavorite = peer.fingerprint.uppercase() in favorites,
                    lastSeen = Instant.ofEpochMilli(peer.lastSeen),
                )
            }
        )
    }

    /**
     * Shows recent file transfers sent or received by UltraSend, newest first.
     *
     * @param limit Maximum number of transfers to return; 0 means the latest 20.
     * @return Recent transfers with direction, status, files and total size.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getRecentTransfers(limit: Int = 0): TransferHistory = withContext(Dispatchers.IO) {
        val count = if (limit <= 0) 20 else limit.coerceAtMost(100)
        container.history.ensureLoaded()
        TransferHistory(
            transfers = container.history.entries.value.take(count).map { entry ->
                TransferRecord(
                    id = entry.id,
                    direction = entry.direction,
                    peerName = entry.peerName,
                    status = entry.status,
                    timestamp = Instant.ofEpochMilli(entry.timestamp),
                    totalBytes = entry.totalBytes,
                    fileNames = entry.files.map { it.name },
                    error = entry.error,
                )
            }
        )
    }

    /**
     * Sends one file to a nearby UltraSend or LocalSend device.
     *
     * UltraSend has no broad storage access: the caller must grant it temporary
     * read access to the file with FLAG_GRANT_READ_URI_PERMISSION before calling,
     * and keep that grant until the transfer finishes. Call listNearbyDevices
     * first to get the destination fingerprint. Call once per file to send several.
     *
     * @param peerFingerprint Fingerprint of the destination device from listNearbyDevices.
     * @param fileUri A content:// Uri the caller has granted read access to UltraSend for.
     * @return Confirmation with the new transfer ID; use getRecentTransfers to check its outcome.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun sendFileToPeer(
        peerFingerprint: String,
        @AppFunctionUriValueConstraint(allowedSchemes = ["content"])
        fileUri: Uri,
    ): SendResult = withContext(Dispatchers.IO) {
        sendToPeer(peerFingerprint, listOf(fileUri))
    }

    /**
     * Sends several files to one nearby UltraSend or LocalSend device.
     *
     * The caller must grant UltraSend temporary read access with
     * FLAG_GRANT_READ_URI_PERMISSION for every Uri before calling, and keep the
     * grants until the transfer finishes. Call listNearbyDevices first to get
     * the destination fingerprint.
     *
     * @param peerFingerprint Fingerprint of the destination device from listNearbyDevices.
     * @param fileUris content:// Uris the caller has granted read access to UltraSend for.
     * @return Confirmation with the new transfer ID; use getRecentTransfers to check its outcome.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun sendFilesToPeer(peerFingerprint: String, fileUris: List<Uri>): SendResult =
        withContext(Dispatchers.IO) {
            sendToPeer(peerFingerprint, fileUris)
        }

    private fun sendToPeer(peerFingerprint: String, fileUris: List<Uri>): SendResult {
        if (!container.serverState.value.running) {
            throw AppFunctionNotSupportedException(
                "UltraSend's receiving service is off. Turn it on in UltraSend settings before sending."
            )
        }
        val peer = container.peers.value.firstOrNull {
            it.fingerprint.equals(peerFingerprint, ignoreCase = true)
        } ?: throw AppFunctionElementNotFoundException(
            "No nearby device matches that fingerprint. Call listNearbyDevices to get a valid one."
        )
        if (fileUris.isEmpty()) {
            throw AppFunctionInvalidArgumentException("At least one file URI is required.")
        }
        val resolver = applicationContext.contentResolver
        fileUris.forEach { uri ->
            if (uri.scheme != "content") {
                throw AppFunctionInvalidArgumentException(
                    "File URIs must use content:// instead of ${uri.scheme ?: "no"} scheme."
                )
            }
            val descriptor = try {
                resolver.openAssetFileDescriptor(uri, "r")
            } catch (e: SecurityException) {
                throw AppFunctionPermissionRequiredException(
                    "UltraSend cannot read $uri. Before calling, grant read access with " +
                        "grantUriPermission(\"com.chikika.ultrasend\", uri, " +
                        "FLAG_GRANT_READ_URI_PERMISSION) and keep it until the transfer ends."
                )
            } catch (e: Exception) {
                throw AppFunctionInvalidArgumentException(
                    "Cannot open $uri: ${e.message ?: e.javaClass.simpleName}"
                )
            }
            if (descriptor == null) {
                throw AppFunctionInvalidArgumentException("No file found at $uri.")
            }
            descriptor.close()
        }
        val transferId = container.transfers.send(peer, fileUris)
            ?: throw AppFunctionInvalidArgumentException("No files to send.")
        return SendResult(transferId = transferId, peerAlias = peer.alias, fileCount = fileUris.size)
    }

    /**
     * Changes the device name that UltraSend shows to other devices on the network.
     *
     * @param name The new device name. Must not be blank.
     * @return The device name that was saved.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun setDeviceName(name: String): String = withContext(Dispatchers.IO) {
        if (name.isBlank()) {
            throw AppFunctionInvalidArgumentException("Device name must not be blank.")
        }
        container.settings.setAlias(name)
        container.settings.alias.value
    }

    /**
     * Opens the UltraSend app so the user can send or receive files in its UI.
     *
     * @return A PendingIntent that launches UltraSend.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun openApp(): PendingIntent = withContext(Dispatchers.IO) {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        PendingIntent.getActivity(
            applicationContext,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
