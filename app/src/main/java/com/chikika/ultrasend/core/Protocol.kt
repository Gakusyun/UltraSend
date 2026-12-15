package com.chikika.ultrasend.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val PROTOCOL_VERSION = "2.2"
const val DEFAULT_PORT = 53317
const val MULTICAST_GROUP = "224.0.0.167"
/** LocalSend extension: IPv6 discovery runs in parallel with the IPv4 group. */
const val MULTICAST_GROUP_V6 = "ff12::fd3a:e420"

/**
 * LocalSend carries short text messages inline in `FileDto.preview` instead of
 * uploading a file. Above this size the preview is omitted and the text falls
 * back to an ordinary `.txt` transfer. Mirrors `maxMessagePreviewBytes` in
 * LocalSend's `message_preview.dart`.
 */
const val MAX_MESSAGE_PREVIEW_BYTES = 16 * 1024

/** True for `text/` MIME prefixes and the legacy `text` enum value. */
fun isTextMime(mime: String): Boolean =
    mime.equals("text", ignoreCase = true) || mime.startsWith("text/", ignoreCase = true)

/** A message request is a single text file that carries an inline preview. */
fun isMessageRequest(files: Map<String, FileDto>): Boolean =
    files.size == 1 && files.values.first().let { isTextMime(it.fileType) && it.preview != null }

/**
 * Returns the inline message only when both the transferred size and the
 * preview fit in the inline limit. Larger/older peers' messages are treated as
 * regular `.txt` files, matching LocalSend's `extractMessagePreview`.
 */
fun extractMessagePreview(files: Map<String, FileDto>): String? {
    if (!isMessageRequest(files)) return null
    val file = files.values.first()
    val preview = file.preview ?: return null
    if (file.size > MAX_MESSAGE_PREVIEW_BYTES) return null
    if (preview.length * 3 > MAX_MESSAGE_PREVIEW_BYTES &&
        preview.toByteArray(Charsets.UTF_8).size > MAX_MESSAGE_PREVIEW_BYTES
    ) return null
    return preview
}

/**
 * Whether a received message can safely be offered as an "open link" action.
 * LocalSend accepts any absolute URI; we restrict to http/https so untrusted
 * text cannot launch `intent:`/`javascript:`/`file:` targets.
 */
fun isHttpLink(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
    val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return false
    if (!uri.isAbsolute) return false
    return uri.scheme.equals("http", ignoreCase = true) ||
        uri.scheme.equals("https", ignoreCase = true)
}

/** LocalSend names inline messages `<uuid>.txt`. */
fun newTextFileName(): String = "${java.util.UUID.randomUUID()}.txt"

val LsJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    isLenient = true
}

@Serializable
data class RegisterDto(
    val alias: String,
    val version: String = PROTOCOL_VERSION,
    val deviceModel: String? = null,
    val deviceType: String? = null,
    val fingerprint: String,
    val port: Int,
    val protocol: String = "https",
    val download: Boolean = false,
)

@Serializable
data class FileDto(
    val id: String,
    val fileName: String,
    val size: Long,
    val fileType: String = "application/octet-stream",
    val sha256: String? = null,
    val preview: String? = null,
    val metadata: Map<String, String>? = null,
)

@Serializable
data class PrepareUploadRequestDto(
    val info: RegisterDto,
    val files: Map<String, FileDto>,
)

@Serializable
data class PrepareUploadResponseDto(
    val sessionId: String,
    val files: Map<String, String>,
)

/** Response to `POST /api/localsend/v2/prepare-download` (no request body). */
@Serializable
data class PrepareDownloadResponseDto(
    val info: RegisterDto,
    val sessionId: String,
    val files: Map<String, FileDto>,
)

/** `Content-Disposition` for the download endpoint, matching LocalSend's encoding. */
fun downloadDisposition(fileName: String): String {
    val safe = fileName.replace('/', '-').replace('\\', '-')
    val encoded = java.net.URLEncoder.encode(safe, "UTF-8").replace("+", "%20")
    return "attachment; filename=\"$encoded\""
}

@Serializable
data class MulticastMessageDto(
    val alias: String,
    val version: String = PROTOCOL_VERSION,
    val deviceModel: String? = null,
    val deviceType: String? = null,
    val fingerprint: String,
    val port: Int,
    val protocol: String = "https",
    val download: Boolean = false,
)

@Serializable
data class IncomingFileRequest(
    val sessionId: String,
    val sender: RegisterDto,
    val senderIp: String,
    val senderFingerprint: String?,
    val files: Map<String, FileDto>,
)

/** A device seen on the network and reachable over HTTP(S). */
data class PeerDevice(
    val fingerprint: String,
    val alias: String,
    val deviceModel: String?,
    val deviceType: String,
    val host: String,
    val port: Int,
    val protocol: String,
    val version: String = PROTOCOL_VERSION,
    val lastSeen: Long = System.currentTimeMillis(),
)

enum class PeerContactKind { OUTBOUND, INBOUND, MULTICAST }

/** A retained observation of how a peer was contacted (kept in memory only). */
data class PeerLogEntry(
    val at: Long,
    val kind: PeerContactKind,
    val protocol: String,
    val host: String,
)
