package com.chikika.ultrasend.core

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.TlsVersion
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class RegisterResult(val info: RegisterDto, val certFingerprint: String?)

sealed interface PrepareResult {
    data class Accepted(val sessionId: String, val tokens: Map<String, String>) : PrepareResult
    data object NoContent : PrepareResult
    data object Declined : PrepareResult
    data object PinRequired : PrepareResult
    data object Busy : PrepareResult
    data class Failed(val message: String) : PrepareResult
}

sealed interface UploadResult {
    data object Success : UploadResult
    data object Cancelled : UploadResult
    data class Failed(val message: String) : UploadResult
}

/** HTTP client for LocalSend protocol v2.2, pinned to a peer certificate. */
class PeerClient(private val identity: () -> DeviceIdentity) {

    /**
     * One client per pinned fingerprint. Bounded so scanning or manually
     * adding many devices cannot grow thread pools without limit.
     */
    private val clients = object : LinkedHashMap<String, OkHttpClient>(16, 0.75f, true) {}

    private fun clientFor(expectedFingerprint: String?): OkHttpClient {
        val key = expectedFingerprint?.uppercase() ?: "-"
        return synchronized(clients) {
            clients[key] ?: buildClient(key).also {
                clients[key] = it
                while (clients.size > MAX_CLIENTS) {
                    val eldest = clients.entries.first()
                    clients.remove(eldest.key)
                    eldest.value.dispatcher.executorService.shutdown()
                    eldest.value.connectionPool.evictAll()
                }
            }
        }
    }

    private fun buildClient(key: String): OkHttpClient {
        val (context, trust) = Tls.clientContext(identity(), key.takeIf { it != "-" })
        return OkHttpClient.Builder()
            .sslSocketFactory(context.socketFactory, trust)
            .hostnameVerifier { _, _ -> true }
            .connectionSpecs(
                listOf(
                    ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                        .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
                        .build(),
                )
            )
            .dns(ScopedHostDns)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(150, TimeUnit.SECONDS)
            .writeTimeout(0, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private fun plainClient(): OkHttpClient = synchronized(clients) {
        clients["http"] ?: OkHttpClient.Builder()
            .dns(ScopedHostDns)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(150, TimeUnit.SECONDS)
            .writeTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
            .also { client ->
                clients["http"] = client
                while (clients.size > MAX_CLIENTS) {
                    val eldest = clients.entries.first()
                    clients.remove(eldest.key)
                    eldest.value.dispatcher.executorService.shutdown()
                    eldest.value.connectionPool.evictAll()
                }
            }
    }

    suspend fun register(
        host: String,
        port: Int,
        protocol: String,
        payload: RegisterDto,
    ): RegisterResult? = withContext(Dispatchers.IO) {
        val https = protocol.equals("https", ignoreCase = true)
        val client = if (https) clientFor(null) else plainClient()
        val request = Request.Builder()
            .url(baseUrl(host, port, protocol) + "/register")
            .post(LsJson.encodeToString(RegisterDto.serializer(), payload).toRequestBody(JSON))
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.d(TAG, "register to $host:$port -> ${response.code}")
                    return@withContext null
                }
                val body = response.body.string()
                val info = LsJson.decodeFromString(RegisterDto.serializer(), body)
                val certFingerprint = if (https) {
                    response.handshake?.peerCertificates?.firstOrNull()?.let {
                        sha256Hex(it.encoded)
                    }
                } else {
                    null
                }
                if (https && certFingerprint != null &&
                    !info.fingerprint.equals(certFingerprint, ignoreCase = true)
                ) {
                    Log.w(TAG, "register: info fingerprint does not match certificate")
                    return@withContext null
                }
                RegisterResult(info, certFingerprint)
            }
        }.onFailure { Log.d(TAG, "register failed: ${it.message}") }.getOrNull()
    }

    suspend fun prepareUpload(
        peer: PeerDevice,
        payload: PrepareUploadRequestDto,
        pin: String?,
    ): PrepareResult = withContext(Dispatchers.IO) {
        val url = baseUrl(peer.host, peer.port, peer.protocol) + "/prepare-upload" +
            if (!pin.isNullOrEmpty()) "?pin=" + Uri.encode(pin) else ""
        val request = Request.Builder()
            .url(url)
            .post(LsJson.encodeToString(PrepareUploadRequestDto.serializer(), payload).toRequestBody(JSON))
            .build()
        runCatching {
            clientFor(peer.fingerprint).newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> {
                        val body = response.body.string()
                        val dto = LsJson.decodeFromString(PrepareUploadResponseDto.serializer(), body)
                        PrepareResult.Accepted(dto.sessionId, dto.files)
                    }
                    204 -> PrepareResult.NoContent
                    401 -> PrepareResult.PinRequired
                    429 -> PrepareResult.Busy
                    403 -> PrepareResult.Declined
                    409 -> PrepareResult.Busy
                    else -> PrepareResult.Failed("HTTP ${response.code}")
                }
            }
        }.getOrElse { e ->
            PrepareResult.Failed(e.message ?: "Connection failed")
        }
    }

    suspend fun upload(
        peer: PeerDevice,
        sessionId: String,
        fileId: String,
        token: String,
        input: InputStream,
        contentLength: Long,
        fileName: String,
        onProgress: (Long) -> Unit,
    ): UploadResult = withContext(Dispatchers.IO) {
        val url = baseUrl(peer.host, peer.port, peer.protocol) + "/upload" +
            "?sessionId=" + Uri.encode(sessionId) +
            "&fileId=" + Uri.encode(fileId) +
            "&token=" + Uri.encode(token)
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = contentLength
            override fun writeTo(sink: BufferedSink) {
                input.use { stream ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        sink.write(buffer, 0, read)
                        total += read
                        onProgress(total)
                    }
                }
            }
        }
        val request = Request.Builder().url(url).post(body).build()
        val call = clientFor(peer.fingerprint).newCall(request)
        val handle = kotlinx.coroutines.currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { response ->
                if (response.code == 200) {
                    UploadResult.Success
                } else {
                    Log.w(TAG, "upload $fileName failed: HTTP ${response.code}")
                    UploadResult.Failed("HTTP ${response.code}")
                }
            }
        } catch (e: Exception) {
            if (call.isCanceled()) UploadResult.Cancelled
            else UploadResult.Failed(e.message ?: "Upload failed")
        } finally {
            handle?.dispose()
        }
    }

    suspend fun cancel(peer: PeerDevice, sessionId: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(baseUrl(peer.host, peer.port, peer.protocol) + "/cancel?sessionId=" + Uri.encode(sessionId))
                    .post(ByteArray(0).toRequestBody(null))
                    .build()
                clientFor(peer.fingerprint).newCall(request).execute().close()
            }
        }
    }

    /** Streams a URI through SHA-256 so outgoing FileDto carries a checksum. */
    suspend fun sha256(resolver: ContentResolver, uri: Uri): String? = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        val stream = runCatching { resolver.openInputStream(uri) }.getOrNull() ?: return@withContext null
        stream.use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) digest.update(buffer, 0, read)
            }
        }
        digest.digest().toHex()
    }

    fun fileMetadata(resolver: ContentResolver, uri: Uri): Pair<String, Long> {
        var name = "file"
        var size = -1L
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: name
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
        if (size < 0) {
            size = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: 0L
        }
        return name to size
    }

    private fun baseUrl(host: String, port: Int, protocol: String): String {
        val scheme = if (protocol.equals("https", ignoreCase = true)) "https" else "http"
        val formattedHost = formatHostForUrl(host)
        return "$scheme://$formattedHost:$port/api/localsend/v2"
    }

    companion object {
        private const val TAG = "PeerClient"
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private const val MAX_CLIENTS = 16
    }
}
