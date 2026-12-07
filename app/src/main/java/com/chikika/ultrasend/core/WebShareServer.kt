package com.chikika.ultrasend.core

import android.content.Context
import android.net.Uri
import android.text.TextUtils
import android.util.Log
import com.chikika.ultrasend.R
import com.chikika.ultrasend.core.http.htmlLang
import com.chikika.ultrasend.core.http.htmlPage
import com.chikika.ultrasend.core.http.parseCookies
import com.chikika.ultrasend.core.http.parseQuery
import com.chikika.ultrasend.core.http.readLine
import com.chikika.ultrasend.core.http.respondEmpty
import com.chikika.ultrasend.core.http.respondHtml
import com.chikika.ultrasend.core.http.respondRedirect
import com.chikika.ultrasend.core.http.sanitizeMime
import com.chikika.ultrasend.util.formatBytes
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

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

    val code: String = (100_000 + SecureRandom().nextInt(900_000)).toString()

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Unhandled web server error", e)
        }
    )
    private val permits = Semaphore(8)
    private val approved = ConcurrentHashMap.newKeySet<String>()
    private val denied = ConcurrentHashMap.newKeySet<String>()
    private val pending = ConcurrentHashMap<String, BrowserAccessRequest>()
    private val attempts = ConcurrentHashMap<String, Int>()
    private val requestWindows = ConcurrentHashMap<String, LongArray>()

    @Volatile
    private var expiresAt: Long = 0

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
            permits.acquire()
            val client = try {
                server.accept()
            } catch (e: Exception) {
                permits.release()
                break
            }
            scope.launch {
                try {
                    handle(client)
                } finally {
                    permits.release()
                }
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
                val clientIp = socket.inetAddress.hostAddress.orEmpty()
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
                            attempts.merge(clientIp, 1, Int::plus)!! > MAX_ATTEMPTS ->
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
        if (requestWindows.size > MAX_TRACKED_ADDRESSES) {
            requestWindows.entries.removeIf { (_, window) ->
                synchronized(window) { now - window[0] > RATE_WINDOW_MS }
            }
            attempts.keys.removeIf { !requestWindows.containsKey(it) }
        }
        val window = requestWindows.computeIfAbsent(address) { LongArray(2) }
        synchronized(window) {
            if (now - window[0] > RATE_WINDOW_MS) {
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
        return htmlPage(
            lang = htmlLang(context),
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
        return htmlPage(
            lang = htmlLang(context),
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
        return htmlPage(
            lang = htmlLang(context),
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

    companion object {
        private const val TAG = "WebShareServer"
        private const val FIRST_PORT = 53318
        private const val MAX_ATTEMPTS = 20
        private const val MAX_REQUESTS_PER_MINUTE = 60
        private const val RATE_WINDOW_MS = 60_000L
        private const val MAX_TRACKED_ADDRESSES = 512
        private const val TTL_MS = 10 * 60_000L
    }
}
