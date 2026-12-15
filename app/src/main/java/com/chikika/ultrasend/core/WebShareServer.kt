package com.chikika.ultrasend.core

import android.content.Context
import android.net.Uri
import android.text.TextUtils
import android.util.Log
import com.chikika.ultrasend.R
import com.chikika.ultrasend.core.http.RequestRateLimiter
import com.chikika.ultrasend.core.http.WebLimits
import com.chikika.ultrasend.core.http.OneTimeTokens
import com.chikika.ultrasend.core.http.newPairingToken
import com.chikika.ultrasend.core.http.selectBrowserLanguage
import com.chikika.ultrasend.core.http.withBrowserLocale
import com.chikika.ultrasend.core.http.sessionCookie
import com.chikika.ultrasend.core.http.htmlPage
import com.chikika.ultrasend.core.http.parseCookies
import com.chikika.ultrasend.core.http.parseRequest
import com.chikika.ultrasend.core.http.respondEmpty
import com.chikika.ultrasend.core.http.serveConnections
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
    /** High-entropy, single-use token carried by the QR pairing link. */
    val pairToken: String = newPairingToken()

    private val tokenConsumers = OneTimeTokens()
    private val sessionTokens = ConcurrentHashMap<String, String>()

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Unhandled web server error", e)
        }
    )
    private val permits = Semaphore(8)
    private val approved = ConcurrentHashMap.newKeySet<String>()
    private val denied = ConcurrentHashMap.newKeySet<String>()
    private val pending = ConcurrentHashMap<String, BrowserAccessRequest>()
    private val limiter = RequestRateLimiter()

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
                scope.launch { serveConnections(server, scope, permits, ::handle) }
                scope.launch {
                    delay(WebLimits.TTL_MS)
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

    fun indexUrl(host: String): String = "http://${formatHostForUrl(host)}:$port/"

    fun pairUrl(host: String): String = "http://${formatHostForUrl(host)}:$port/pair?token=$pairToken"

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
        runCatching { socket?.close() }.onFailure { }
        socket = null
        sessionTokens.clear()
        pending.clear()
        publishPending()
        scope.cancel()
    }

    override fun close() = stop()

    private fun handle(client: Socket) {
        client.use { socket ->
            if (!limiter.allow(socket.inetAddress.hostAddress.orEmpty())) {
                runCatching { respondEmpty(socket.getOutputStream(), 429) }.onFailure { }
                return
            }
            try {
                socket.soTimeout = 30_000
                val clientIp = socket.inetAddress.hostAddress.orEmpty()
                val input = BufferedInputStream(socket.getInputStream())
                val output = socket.getOutputStream()
                val request = parseRequest(input, output) ?: return
                val method = request.method
                val path = request.path
                val query = request.query
                val headers = request.headers
                // Page text follows the browser's language, not the app's.
                val language = selectBrowserLanguage(headers["accept-language"])
                val pageContext = context.withBrowserLocale(language)
                if (method != "GET" && method != "HEAD") {
                    respondEmpty(output, 405)
                    return
                }
                val jar = parseCookies(headers["cookie"])
                val cookieClient = jar["ultrasend_client"]
                val clientId = cookieClient ?: UUID.randomUUID().toString()
                val cookies = StringBuilder()
                if (cookieClient == null) {
                    cookies.append(sessionCookie("ultrasend_client", clientId, 86400))
                }
                val sessionToken = jar["ultrasend_session"]
                val effectiveId = sessionToken?.let { sessionTokens[it] } ?: clientId

                // The QR link carries a one-time token; consuming it authorizes
                // this browser and issues an HttpOnly session cookie so the
                // token is never sent again. The 6-digit code remains manual.
                val token = query["token"]
                val tokenAccepted = token != null && tokenConsumers.consume(token)
                if (tokenAccepted) {
                    val newSession = newPairingToken()
                    sessionTokens[newSession] = clientId
                    cookies.append(sessionCookie("ultrasend_session", newSession, 86400))
                    approve(clientId)
                }
                val pairCode = query["code"]
                val codeAccepted = pairCode != null && pairCode == code
                if (codeAccepted) approve(clientId)
                val header = cookies.toString()
                val authorized = approved.contains(effectiveId) || approved.contains(clientId)

                when {
                    path == "/" -> {
                        if (authorized) {
                            respondHtml(output, 200, indexHtml(pageContext, language), header)
                        } else {
                            respondHtml(output, 200, pairingHtml(pageContext, language, clientId, null, false), header)
                        }
                    }
                    path == "/pair" -> {
                        when {
                            codeAccepted || tokenAccepted || authorized ->
                                respondRedirect(output, "/", header)
                            limiter.failCount(clientIp) > WebLimits.MAX_ATTEMPTS ->
                                respondHtml(output, 429, pairingHtml(pageContext, language, clientId, null, true), header)
                            else -> respondHtml(
                                output,
                                403,
                                pairingHtml(pageContext, language, clientId, pageContext.getString(R.string.web_pair_invalid), false),
                                header,
                            )
                        }
                    }
                    path == "/request" -> {
                        pending[clientId] = BrowserAccessRequest(clientId, headers["user-agent"].orEmpty())
                        publishPending()
                        respondRedirect(output, "/wait", header)
                    }
                    path == "/wait" -> {
                        when {
                            authorized -> respondRedirect(output, "/", header)
                            denied.contains(clientId) -> respondHtml(
                                output,
                                200,
                                pairingHtml(pageContext, language, clientId, pageContext.getString(R.string.web_pair_denied_hint), false),
                                header,
                            )
                            else -> respondHtml(output, 200, waitingHtml(pageContext, language), header)
                        }
                    }
                    path.startsWith("/f/") -> {
                        val id = path.removePrefix("/f/")
                        val file = files.firstOrNull { it.id == id }
                        if (file == null) {
                            respondEmpty(output, 404)
                        } else if (!authorized) {
                            respondRedirect(output, "/", header)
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

    private fun indexHtml(ctx: Context, lang: String): String {
        val title = ctx.getString(R.string.web_share_page_title)
        val heading = ctx.getString(
            R.string.web_share_page_heading,
            TextUtils.htmlEncode(senderAlias.ifBlank { ctx.getString(R.string.unknown_device) }),
        )
        val hint = ctx.getString(R.string.web_share_page_hint)
        val footer = ctx.getString(R.string.web_share_page_footer)
        val total = files.sumOf { it.size }
        val count = ctx.resources.getQuantityString(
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
            lang = lang,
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

    private fun pairingHtml(ctx: Context, lang: String, clientId: String, error: String?, tooMany: Boolean): String {
        val title = ctx.getString(R.string.web_pair_title)
        val hint = ctx.getString(R.string.web_pair_hint)
        val label = ctx.getString(R.string.web_pair_code)
        val connect = ctx.getString(R.string.web_pair_connect)
        val or = ctx.getString(R.string.web_pair_or)
        val request = ctx.getString(R.string.web_pair_request)
        val errorHtml = when {
            tooMany -> "<p class=\"error\">${TextUtils.htmlEncode(ctx.getString(R.string.web_pair_too_many))}</p>"
            error != null -> "<p class=\"error\">${TextUtils.htmlEncode(error)}</p>"
            else -> ""
        }
        return htmlPage(
            lang = lang,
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

    private fun waitingHtml(ctx: Context, lang: String): String {
        val title = ctx.getString(R.string.web_pair_waiting)
        val hint = ctx.getString(R.string.web_pair_refresh)
        return htmlPage(
            lang = lang,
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
    }
}
