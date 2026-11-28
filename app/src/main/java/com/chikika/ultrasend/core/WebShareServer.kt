package com.chikika.ultrasend.core

import android.content.Context
import android.net.Uri
import android.text.TextUtils
import android.util.Log
import com.chikika.ultrasend.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Plain-HTTP sharing for browsers.
 *
 * The recipient only needs `host:port`. The landing page asks for the 6-digit
 * code shown in the app, or the sender can approve the browser from the app.
 * The QR code points at a pre-authenticated pairing URL.
 */
class WebShareServer(
    private val context: Context,
    private val senderAlias: String,
    val files: List<ShareFile>,
    private val onPendingChanged: (List<BrowserAccessRequest>) -> Unit = {},
    private val onExpired: () -> Unit = {},
) : Closeable {

    data class ShareFile(
        val id: String,
        val name: String,
        val size: Long,
        val mime: String,
        val uri: Uri,
    )

    data class BrowserAccessRequest(
        val clientId: String,
        val userAgent: String,
        val time: Long = System.currentTimeMillis(),
    )

    val code: String = (100_000 + Random.nextInt(900_000)).toString()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val permits = Semaphore(8)
    private val approved = ConcurrentHashMap.newKeySet<String>()
    private val denied = ConcurrentHashMap.newKeySet<String>()
    private val pending = ConcurrentHashMap<String, BrowserAccessRequest>()
    private val attempts = ConcurrentHashMap<String, Int>()
    private val requestWindows = ConcurrentHashMap<String, LongArray>()

    @Volatile
    private var expiresAt: Long = 0

    fun remainingMillis(): Long = (expiresAt - System.currentTimeMillis()).coerceAtLeast(0)

    @Volatile
    private var socket: ServerSocket? = null

    @Volatile
    var port: Int = 0
        private set

    fun start(): Int {
        var lastError: Exception? = null
        for (candidate in FIRST_PORT until FIRST_PORT + 30) {
            try {
                val server = ServerSocket()
                server.reuseAddress = true
                server.bind(InetSocketAddress(candidate), 20)
                socket = server
                port = candidate
                expiresAt = System.currentTimeMillis() + TTL_MS
                scope.launch { acceptLoop(server) }
                scope.launch {
                    delay(TTL_MS)
                    stop()
                    onExpired()
                }
                Log.i(TAG, "Web share on http://0.0.0.0:$port/ code=$code")
                return candidate
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException("No free port for web share", lastError)
    }

    fun indexUrl(host: String): String = "http://$host:$port/"

    fun pairUrl(host: String): String = "http://$host:$port/pair?code=$code"

    fun approve(clientId: String) {
        pending.remove(clientId)
        denied.remove(clientId)
        approved.add(clientId)
        publishPending()
    }

    fun deny(clientId: String) {
        pending.remove(clientId)
        approved.remove(clientId)
        denied.add(clientId)
        publishPending()
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
        pending.clear()
        publishPending()
        scope.cancel()
    }

    override fun close() = stop()

    private suspend fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (e: Exception) {
                break
            }
            permits.withPermit {
                scope.launch { handle(client) }
            }
        }
    }

    private fun handle(client: Socket) {
        client.use { socket ->
            if (!allow(socket.inetAddress.hostAddress.orEmpty())) {
                runCatching { respondEmpty(socket.getOutputStream(), 429) }
                return
            }
            try {
                socket.soTimeout = 30_000
                val input = BufferedInputStream(socket.getInputStream())
                val output = socket.getOutputStream()
                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    respondEmpty(output, 400)
                    return
                }
                val method = parts[0].uppercase()
                val target = parts[1]
                val headers = LinkedHashMap<String, String>()
                while (true) {
                    val header = readLine(input) ?: break
                    if (header.isEmpty()) break
                    val index = header.indexOf(':')
                    if (index > 0) {
                        headers[header.substring(0, index).trim().lowercase()] =
                            header.substring(index + 1).trim()
                    }
                }
                if (method != "GET" && method != "HEAD") {
                    respondEmpty(output, 405)
                    return
                }
                val path = target.substringBefore('?')
                val query = parseQuery(target.substringAfter('?', ""))
                val cookieClient = parseCookies(headers["cookie"])["ultrasend_client"]
                val clientId = cookieClient ?: UUID.randomUUID().toString()
                val cookie = if (cookieClient == null) {
                    "Set-Cookie: ultrasend_client=$clientId; Path=/; Max-Age=86400; SameSite=Lax\r\n"
                } else ""
                val pairCode = query["code"]
                if (pairCode != null && pairCode == code) {
                    approve(clientId)
                }
                val authorized = approved.contains(clientId)

                when {
                    path == "/" -> {
                        if (authorized) {
                            respondHtml(output, 200, indexHtml(), cookie)
                        } else {
                            respondHtml(output, 200, pairingHtml(clientId, null, false), cookie)
                        }
                    }
                    path == "/pair" -> {
                        val submitted = pairCode ?: ""
                        when {
                            submitted == code -> respondRedirect(output, "/", cookie)
                            attempts.merge(clientId, 1, Int::plus)!! > MAX_ATTEMPTS ->
                                respondHtml(output, 429, pairingHtml(clientId, null, true), cookie)
                            else -> respondHtml(
                                output,
                                403,
                                pairingHtml(clientId, context.getString(R.string.web_pair_invalid), false),
                                cookie,
                            )
                        }
                    }
                    path == "/request" -> {
                        pending[clientId] = BrowserAccessRequest(clientId, headers["user-agent"].orEmpty())
                        publishPending()
                        respondRedirect(output, "/wait", cookie)
                    }
                    path == "/wait" -> {
                        when {
                            authorized -> respondRedirect(output, "/", cookie)
                            denied.contains(clientId) -> respondHtml(
                                output,
                                200,
                                pairingHtml(clientId, context.getString(R.string.web_pair_denied_hint), false),
                                cookie,
                            )
                            else -> respondHtml(output, 200, waitingHtml(), cookie)
                        }
                    }
                    path.startsWith("/f/") -> {
                        val id = path.removePrefix("/f/")
                        val file = files.firstOrNull { it.id == id }
                        if (file == null) {
                            respondEmpty(output, 404)
                        } else if (!authorized) {
                            respondRedirect(output, "/", cookie)
                        } else {
                            serveFile(output, file, method == "HEAD")
                        }
                    }
                    else -> respondEmpty(output, 404)
                }
            } catch (e: Exception) {
                Log.d(TAG, "web share connection closed: ${e.message}")
            }
        }
    }

    /** Sliding one-minute window per address. */
    private fun allow(address: String): Boolean {
        val now = System.currentTimeMillis()
        val window = requestWindows.computeIfAbsent(address) { LongArray(2) }
        synchronized(window) {
            if (now - window[0] > 60_000) {
                window[0] = now
                window[1] = 1
                return true
            }
            if (window[1] >= MAX_REQUESTS_PER_MINUTE) return false
            window[1]++
            return true
        }
    }

    private fun publishPending() {
        val list = pending.values.sortedBy { it.time }
        onPendingChanged(list)
    }

    private fun serveFile(output: OutputStream, file: ShareFile, headOnly: Boolean) {
        val input = runCatching { context.contentResolver.openInputStream(file.uri) }.getOrNull()
        if (input == null) {
            respondEmpty(output, 404)
            return
        }
        input.use { stream ->
            val asciiName = file.name
                .replace(Regex("[^\\x20-\\x7E]"), "_")
                .replace("\"", "_")
            val encodedName = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
            val header = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: ").append(sanitizeMime(file.mime)).append("\r\n")
                append("Content-Length: ").append(file.size).append("\r\n")
                append("Content-Disposition: attachment; filename=\"").append(asciiName)
                append("\"; filename*=UTF-8''").append(encodedName).append("\r\n")
                append("Cache-Control: no-store\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(header.toByteArray(Charsets.UTF_8))
            if (!headOnly) {
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
            }
            output.flush()
        }
    }

    private fun indexHtml(): String {
        val title = context.getString(R.string.web_share_page_title)
        val heading = context.getString(
            R.string.web_share_page_heading,
            TextUtils.htmlEncode(senderAlias.ifBlank { context.getString(R.string.unknown_device) }),
        )
        val hint = context.getString(R.string.web_share_page_hint)
        val footer = context.getString(R.string.web_share_page_footer)
        val total = files.sumOf { it.size }
        val count = context.resources.getQuantityString(
            R.plurals.web_share_file_count,
            files.size,
            files.size,
        )
        val rows = files.joinToString("\n") { file ->
            val name = TextUtils.htmlEncode(file.name)
            val mime = TextUtils.htmlEncode(sanitizeMime(file.mime))
            val size = formatBytes(file.size)
            """
            <a class="file" href="/f/${file.id}">
              <div class="meta"><span class="name">$name</span><span class="size">$size</span></div>
              <span class="type">$mime</span>
            </a>
            """.trimIndent()
        }
        return page(
            title = title,
            body = """
                <h1>$heading</h1>
                <p class="sub">$count · ${formatBytes(total)}</p>
                <p class="sub">$hint</p>
                $rows
                <footer>$footer</footer>
            """.trimIndent(),
            head = "",
        )
    }

    private fun pairingHtml(clientId: String, error: String?, tooMany: Boolean): String {
        val title = context.getString(R.string.web_pair_title)
        val hint = context.getString(R.string.web_pair_hint)
        val label = context.getString(R.string.web_pair_code)
        val connect = context.getString(R.string.web_pair_connect)
        val or = context.getString(R.string.web_pair_or)
        val request = context.getString(R.string.web_pair_request)
        val errorHtml = when {
            tooMany -> "<p class=\"error\">${TextUtils.htmlEncode(context.getString(R.string.web_pair_too_many))}</p>"
            error != null -> "<p class=\"error\">${TextUtils.htmlEncode(error)}</p>"
            else -> ""
        }
        return page(
            title = title,
            body = """
                <h1>$title</h1>
                <p class="sub">$hint</p>
                $errorHtml
                <form method="get" action="/pair" class="card">
                  <label for="code">$label</label>
                  <input id="code" name="code" inputmode="numeric" autocomplete="one-time-code"
                         pattern="[0-9]*" maxlength="6" placeholder="000000" autofocus>
                  <button type="submit">$connect</button>
                </form>
                <p class="or">$or</p>
                <a class="secondary" href="/request">$request</a>
            """.trimIndent(),
            head = "",
        )
    }

    private fun waitingHtml(): String {
        val title = context.getString(R.string.web_pair_waiting)
        val hint = context.getString(R.string.web_pair_refresh)
        return page(
            title = title,
            body = """
                <div class="card center">
                  <div class="spinner"></div>
                  <h1>$title</h1>
                  <p class="sub">$hint</p>
                </div>
            """.trimIndent(),
            head = "<meta http-equiv=\"refresh\" content=\"2;url=/wait\">",
        )
    }

    private fun page(title: String, body: String, head: String): String {
        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>$title</title>
              $head
              <style>
                :root { color-scheme: light dark; --bg:#f7f8f4; --fg:#1b1d19; --muted:#5d6158; --card:#ffffff; --line:#e2e5dc; --accent:#4f6b3a; --on-accent:#ffffff; }
                @media (prefers-color-scheme: dark) {
                  :root { --bg:#111310; --fg:#eef0e8; --muted:#a9aea2; --card:#1c1f1a; --line:#2b2f28; --accent:#b5d39a; --on-accent:#1d2a13; }
                }
                * { box-sizing: border-box; }
                body { margin:0; padding:24px; font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; background:var(--bg); color:var(--fg); }
                main { max-width:640px; margin:0 auto; }
                h1 { font-size:28px; line-height:1.15; margin:0 0 8px; letter-spacing:-0.5px; }
                .sub { color:var(--muted); margin:0 0 16px; }
                .card { background:var(--card); border:1px solid var(--line); border-radius:28px; padding:20px; margin:16px 0; }
                .center { text-align:center; }
                label { display:block; font-size:13px; color:var(--muted); margin-bottom:8px; }
                input { width:100%; padding:16px; font-size:28px; letter-spacing:8px; text-align:center; border-radius:18px; border:1px solid var(--line); background:transparent; color:var(--fg); }
                button { width:100%; margin-top:12px; padding:16px; font-size:16px; font-weight:600; border:0; border-radius:999px; background:var(--accent); color:var(--on-accent); }
                .or { text-align:center; color:var(--muted); margin:12px 0; }
                .secondary { display:block; text-align:center; padding:14px; border-radius:999px; border:1px solid var(--line); color:var(--fg); text-decoration:none; }
                .file { display:block; padding:16px; margin-bottom:10px; background:var(--card); border-radius:24px; color:inherit; text-decoration:none; border:1px solid var(--line); }
                .meta { display:flex; justify-content:space-between; gap:12px; }
                .name { font-weight:600; overflow-wrap:anywhere; }
                .size { color:var(--muted); white-space:nowrap; }
                .type { color:var(--muted); font-size:12px; }
                .error { color:#c0392b; background:rgba(192,57,43,.1); padding:12px 16px; border-radius:16px; }
                footer { color:var(--muted); font-size:12px; margin-top:24px; text-align:center; }
                .spinner { width:44px; height:44px; margin:8px auto 16px; border-radius:50%; border:5px solid var(--line); border-top-color:var(--accent); animation:spin 1s linear infinite; }
                @keyframes spin { to { transform:rotate(360deg); } }
              </style>
            </head>
            <body><main>$body</main></body>
            </html>
        """.trimIndent()
    }

    private fun respondHtml(output: OutputStream, status: Int, html: String, extraHeaders: String) {
        val body = html.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status ${reason(status)}\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            extraHeaders +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(body)
        output.flush()
    }

    private fun respondEmpty(output: OutputStream, status: Int) {
        val header = "HTTP/1.1 $status ${reason(status)}\r\n" +
            "Content-Length: 0\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun respondRedirect(output: OutputStream, location: String, extraHeaders: String) {
        val header = "HTTP/1.1 302 Found\r\nLocation: $location\r\n" +
            "Content-Length: 0\r\n" +
            extraHeaders +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun readLine(input: InputStream): String? {
        val builder = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (builder.isEmpty()) null else builder.toString()
            if (builder.length > 8192) return null
            if (b == '\n'.code) {
                if (builder.endsWith("\r")) builder.setLength(builder.length - 1)
                return builder.toString()
            }
            builder.append(b.toChar())
        }
    }

    private fun parseCookies(header: String?): Map<String, String> {
        if (header.isNullOrBlank()) return emptyMap()
        return header.split(';').mapNotNull { part ->
            val index = part.indexOf('=')
            if (index <= 0) null else part.substring(0, index).trim() to part.substring(index + 1).trim()
        }.toMap()
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { part ->
            val index = part.indexOf('=')
            if (index <= 0) null else {
                runCatching {
                    URLDecoder.decode(part.substring(0, index), "UTF-8") to
                        URLDecoder.decode(part.substring(index + 1), "UTF-8")
                }.getOrNull()
            }
        }.toMap()
    }

    private fun sanitizeMime(mime: String): String =
        if (mime.contains('/')) mime else "application/octet-stream"

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        302 -> "Found"
        400 -> "Bad Request"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        429 -> "Too Many Requests"
        else -> "Status"
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = -1
        while (value >= 1024 && index < units.lastIndex) {
            value /= 1024
            index++
        }
        return String.format(Locale.US, if (value >= 100 || index == 0) "%.0f %s" else "%.1f %s", value, units[index])
    }

    companion object {
        private const val TAG = "WebShareServer"
        private const val FIRST_PORT = 53318
        private const val MAX_ATTEMPTS = 20
        private const val MAX_REQUESTS_PER_MINUTE = 60
        private const val TTL_MS = 10 * 60_000L
    }
}
