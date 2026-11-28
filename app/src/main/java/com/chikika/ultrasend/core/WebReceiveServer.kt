package com.chikika.ultrasend.core

import android.content.Context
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
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Plain-HTTP receive page for browsers.
 *
 * The sender opens the address, optionally enters the PIN, then drops files.
 * Uploads stream straight into the regular receive path, so they show up as
 * normal incoming transfers and land in Downloads/UltraSend.
 */
class WebReceiveServer(
    private val context: Context,
    private val alias: String,
    private val pinProvider: () -> String?,
    private val autoAccept: () -> Boolean,
    private val sink: UploadSink,
    private val onExpired: () -> Unit = {},
) : Closeable {

    /** A file the browser is uploading or has uploaded. */
    data class ReceivedFile(
        val id: String,
        val name: String,
        val size: Long,
        val received: Long,
        val state: State,
        val owner: String,
        val time: Long = System.currentTimeMillis(),
    ) {
        enum class State { UPLOADING, DONE, FAILED, REJECTED }
    }

    /** Approval request shown in the app when auto-accept is off. */
    data class UploadRequest(
        val id: String,
        val name: String,
        val size: Long,
        val userAgent: String,
    )

    interface UploadSink {
        /** Asks the user (or auto-accepts) and returns null when denied. */
        fun requestUploadSync(request: UploadRequest): String?
        fun open(handle: String, name: String, mime: String, size: Long): Boolean
        fun write(handle: String, buffer: ByteArray, length: Int): Boolean
        fun progress(handle: String, bytes: Long)
        /** Returns true when the file was stored completely. */
        fun finish(handle: String, success: Boolean): Boolean
    }

    val code: String = (100_000 + Random.nextInt(900_000)).toString()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val permits = Semaphore(6)
    private val authorized = ConcurrentHashMap.newKeySet<String>()
    private val attempts = ConcurrentHashMap<String, Int>()
    private val received = ConcurrentHashMap<String, ReceivedFile>()
    private val requestWindows = ConcurrentHashMap<String, LongArray>()
    private val activeUploads = java.util.concurrent.atomic.AtomicInteger(0)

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
        for (candidate in FIRST_PORT until FIRST_PORT + 20) {
            try {
                val server = ServerSocket()
                server.reuseAddress = true
                server.bind(InetSocketAddress(candidate), 20)
                socket = server
                port = candidate
                expiresAt = System.currentTimeMillis() + TTL_MS
                scope.launch { acceptLoop(server) }
                scope.launch { expiryLoop() }
                Log.i(TAG, "Web receive on http://0.0.0.0:$port")
                return candidate
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException("No free port for web receive", lastError)
    }

    fun url(host: String): String = "http://$host:$port/"

    fun stop() {
        runCatching { socket?.close() }
        socket = null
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
            permits.withPermit { scope.launch { handle(client) } }
        }
    }

    private suspend fun expiryLoop() {
        while (socket != null) {
            delay(5_000)
            if (remainingMillis() <= 0 && activeUploads.get() == 0) {
                stop()
                onExpired()
                return
            }
        }
    }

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

    private fun handle(client: Socket) {
        client.use { socket ->
            if (!allow(socket.inetAddress.hostAddress.orEmpty())) {
                runCatching { respondEmpty(socket.getOutputStream(), 429) }
                return
            }
            try {
                socket.soTimeout = 60_000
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
                val path = target.substringBefore('?')
                val query = parseQuery(target.substringAfter('?', ""))
                val cookies = parseCookies(headers["cookie"])
                val existing = cookies["ultrasend_receive"]
                val clientId = existing ?: UUID.randomUUID().toString()
                val cookie = if (existing == null) {
                    "Set-Cookie: ultrasend_receive=$clientId; Path=/; Max-Age=86400; SameSite=Lax\r\n"
                } else ""
                val pin = pinProvider()
                val unlocked = pin.isNullOrEmpty() || authorized.contains(clientId)
                if (!pin.isNullOrEmpty() && query["pin"] == pin) authorized.add(clientId)

                when {
                    method == "GET" && path == "/" -> {
                        if (unlocked) {
                            respondHtml(output, 200, pageHtml(), cookie)
                        } else {
                            respondHtml(output, 200, pinHtml(null), cookie)
                        }
                    }
                    method == "GET" && path == "/pin" -> {
                        val submitted = query["pin"].orEmpty()
                        val tooMany = attempts.merge(clientId, 1, Int::plus)!! > MAX_ATTEMPTS
                        when {
                            tooMany -> respondHtml(output, 429, pinHtml(context.getString(R.string.web_receive_too_many)), cookie)
                            submitted == pin -> respondRedirect(output, "/", cookie)
                            else -> respondHtml(output, 403, pinHtml(context.getString(R.string.web_pair_invalid)), cookie)
                        }
                    }
                    method == "GET" && path == "/received" -> respondJson(output, receivedJson(clientId), cookie)
                    method == "POST" && path == "/upload" -> {
                        if (!unlocked) {
                            respondEmpty(output, 401)
                            return
                        }
                        handleUpload(output, input, headers, query, clientId)
                    }
                    else -> respondEmpty(output, 404)
                }
            } catch (e: Exception) {
                Log.d(TAG, "web receive connection closed: ${e.message}")
            }
        }
    }

    private fun handleUpload(
        output: OutputStream,
        input: InputStream,
        headers: Map<String, String>,
        query: Map<String, String>,
        clientId: String,
    ) {
        val rawName = query["name"]?.takeIf { it.isNotBlank() } ?: "file_"
        val name = sanitize(rawName)
        val mime = headers["content-type"]?.takeIf { it.contains('/') } ?: "application/octet-stream"
        val length = headers["content-length"]?.toLongOrNull()
        if (length == null || length < 0) {
            respondJson(output, "{\"ok\":false,\"error\":\"length\"}", status = 411)
            return
        }
        val id = UUID.randomUUID().toString()
        activeUploads.incrementAndGet()
        try {
            handleUploadBody(output, input, name, mime, length, id, clientId, headers)
        } finally {
            activeUploads.decrementAndGet()
        }
    }

    private fun handleUploadBody(
        output: OutputStream,
        input: InputStream,
        name: String,
        mime: String,
        length: Long,
        id: String,
        clientId: String,
        headers: Map<String, String>,
    ) {
        val request = UploadRequest(id, name, length, headers["user-agent"].orEmpty())
        received[id] = ReceivedFile(id, name, length, 0, ReceivedFile.State.UPLOADING, clientId)
        val handle = sink.requestUploadSync(request)
        if (handle == null) {
            received[id] = received[id]!!.copy(state = ReceivedFile.State.REJECTED)
            respondJson(output, "{\"ok\":false,\"error\":\"rejected\"}", status = 403)
            return
        }
        if (!sink.open(handle, name, mime, length)) {
            received[id] = received[id]!!.copy(state = ReceivedFile.State.FAILED)
            respondJson(output, "{\"ok\":false,\"error\":\"storage\"}", status = 507)
            return
        }
        var read = 0L
        var complete = false
        val buffer = ByteArray(64 * 1024)
        var lastReport = 0L
        try {
            while (read < length) {
                val chunk = input.read(buffer, 0, minOf(buffer.size.toLong(), length - read).toInt())
                if (chunk < 0) break
                if (!sink.write(handle, buffer, chunk)) break
                read += chunk
                if (read - lastReport >= PROGRESS_STEP || read >= length) {
                    lastReport = read
                    sink.progress(handle, read)
                    received[id] = received[id]!!.copy(received = read)
                }
            }
            complete = read == length
        } catch (e: Exception) {
            Log.d(TAG, "upload interrupted after $read/$length bytes: ${e.message}")
        } finally {
            val ok = sink.finish(handle, complete)
            received[id] = received[id]!!.copy(
                received = read,
                state = if (ok) ReceivedFile.State.DONE else ReceivedFile.State.FAILED,
            )
            Log.i(TAG, "browser upload ${if (ok) "ok" else "failed"}: $name ($read/$length) from $clientId")
        }
        if (complete) {
            // The PIN guards a single upload; force a fresh code next time.
            authorized.clear()
            attempts.clear()
            respondJson(output, "{\"ok\":true,\"id\":\"$id\"}")
        } else {
            respondJson(output, "{\"ok\":false,\"error\":\"incomplete\"}", status = 500)
        }
    }

    /** Only files uploaded by this browser; past transfers stay private. */
    private fun receivedJson(clientId: String): String {
        val items = received.values.filter { it.owner == clientId }.sortedByDescending { it.time }
        val body = items.joinToString(",") { file ->
            "{\"id\":\"${file.id}\",\"name\":\"${jsonEscape(file.name)}\",\"size\":${file.size}," +
                "\"received\":${file.received},\"state\":\"${file.state.name.lowercase()}\"}"
        }
        return "{\"files\":[$body]}"
    }

    private fun pageHtml(): String {
        val title = context.getString(R.string.web_receive_page_title)
        val heading = context.getString(
            R.string.web_receive_page_heading,
            TextUtils.htmlEncode(alias.ifBlank { context.getString(R.string.unknown_device) }),
        )
        val hint = context.getString(R.string.web_receive_page_hint)
        val pick = context.getString(R.string.web_receive_pick)
        val drop = context.getString(R.string.web_receive_drop)
        val sending = context.getString(R.string.web_receive_uploading)
        val done = context.getString(R.string.web_receive_done)
        val failed = context.getString(R.string.web_receive_failed)
        val rejected = context.getString(R.string.web_receive_rejected)
        val footer = context.getString(R.string.web_share_page_footer)
        return page(
            title = title,
            body = """
                <h1>$heading</h1>
                <p class="sub">$hint</p>
                <label class="drop" id="drop">
                  <input id="picker" type="file" multiple hidden>
                  <span class="drop-title">$pick</span>
                  <span class="drop-sub">$drop</span>
                </label>
                <div id="queue"></div>
                <h2 id="received-title" class="hidden">$done</h2>
                <div id="received"></div>
                <footer>$footer</footer>
            """.trimIndent(),
            head = "",
            script = """
                const labels = { sending: '$sending', done: '$done', failed: '$failed', rejected: '$rejected' };
                const picker = document.getElementById('picker');
                const drop = document.getElementById('drop');
                const queue = document.getElementById('queue');
                const received = document.getElementById('received');
                const title = document.getElementById('received-title');

                function human(n) {
                  if (n < 1024) return n + ' B';
                  const units = ['KB', 'MB', 'GB', 'TB'];
                  let v = n, i = -1;
                  while (v >= 1024 && i < units.length - 1) { v /= 1024; i++; }
                  return (v >= 100 ? v.toFixed(0) : v.toFixed(1)) + ' ' + units[i];
                }

                function row(name) {
                  const el = document.createElement('div');
                  el.className = 'upload';
                  el.innerHTML = '<div class="meta"><span class="name"></span><span class="size"></span></div>' +
                    '<div class="bar"><i></i></div>';
                  el.querySelector('.name').textContent = name;
                  queue.appendChild(el);
                  return el;
                }

                function upload(file) {
                  return new Promise((resolve) => {
                    const el = row(file.name);
                    const bar = el.querySelector('.bar i');
                    const size = el.querySelector('.size');
                    size.textContent = labels.sending;
                    const xhr = new XMLHttpRequest();
                    xhr.open('POST', '/upload?name=' + encodeURIComponent(file.name));
                    xhr.setRequestHeader('Content-Type', file.type || 'application/octet-stream');
                    xhr.upload.onprogress = (e) => {
                      if (!e.lengthComputable) return;
                      const pct = Math.round(e.loaded * 100 / e.total);
                      bar.style.width = pct + '%';
                      size.textContent = human(e.loaded) + ' / ' + human(e.total);
                    };
                    xhr.onload = () => {
                      if (xhr.status >= 200 && xhr.status < 300) {
                        bar.style.width = '100%';
                        el.classList.add('ok');
                        size.textContent = labels.done;
                        resolve(true);
                      } else {
                        el.classList.add('bad');
                        size.textContent = xhr.status === 403 ? labels.rejected : labels.failed;
                        resolve(false);
                      }
                    };
                    xhr.onerror = () => {
                      el.classList.add('bad');
                      size.textContent = labels.failed;
                      resolve(false);
                    };
                    xhr.send(file);
                  });
                }

                async function uploadAll(files) {
                  for (const file of files) {
                    await upload(file);
                    setTimeout(() => refreshReceived(), 400);
                  }
                }

                picker.addEventListener('change', () => {
                  if (picker.files.length) uploadAll([...picker.files]);
                  picker.value = '';
                });
                ['dragenter', 'dragover'].forEach((type) =>
                  drop.addEventListener(type, (e) => { e.preventDefault(); drop.classList.add('over'); }));
                ['dragleave', 'drop'].forEach((type) =>
                  drop.addEventListener(type, (e) => { e.preventDefault(); drop.classList.remove('over'); }));
                drop.addEventListener('drop', (e) => {
                  if (e.dataTransfer.files.length) uploadAll([...e.dataTransfer.files]);
                });

                async function refreshReceived() {
                  try {
                    const res = await fetch('/received', { cache: 'no-store' });
                    const data = await res.json();
                    const files = data.files.filter((f) => f.state === 'done');
                    title.classList.toggle('hidden', files.length === 0);
                    received.innerHTML = '';
                    for (const f of files) {
                      const el = document.createElement('div');
                      el.className = 'file';
                      el.innerHTML = '<div class="meta"><span class="name"></span><span class="size"></span></div>';
                      el.querySelector('.name').textContent = f.name;
                      el.querySelector('.size').textContent = human(f.size);
                      received.appendChild(el);
                    }
                  } catch (e) { /* ignore */ }
                }
                refreshReceived();
            """.trimIndent(),
        )
    }

    private fun pinHtml(error: String?): String {
        val title = context.getString(R.string.web_receive_pin_title)
        val hint = context.getString(R.string.web_receive_pin_hint)
        val label = context.getString(R.string.web_pair_code)
        val connect = context.getString(R.string.web_pair_connect)
        val errorHtml = error?.let {
            "<p class=\"error\">${TextUtils.htmlEncode(it)}</p>"
        }.orEmpty()
        return page(
            title = title,
            body = """
                <h1>$title</h1>
                <p class="sub">$hint</p>
                $errorHtml
                <form method="get" action="/pin" class="card">
                  <label for="pin">$label</label>
                  <input id="pin" name="pin" inputmode="numeric" autocomplete="one-time-code"
                         pattern="[0-9]*" maxlength="6" placeholder="000000" autofocus>
                  <button type="submit">$connect</button>
                </form>
            """.trimIndent(),
            head = "",
            script = "",
        )
    }

    private fun page(title: String, body: String, head: String, script: String): String {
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
                h2 { font-size:18px; margin:24px 0 8px; }
                .sub { color:var(--muted); margin:0 0 16px; }
                .card { background:var(--card); border:1px solid var(--line); border-radius:28px; padding:20px; margin:16px 0; }
                label { display:block; font-size:13px; color:var(--muted); margin-bottom:8px; }
                input { width:100%; padding:16px; font-size:28px; letter-spacing:8px; text-align:center; border-radius:18px; border:1px solid var(--line); background:transparent; color:var(--fg); }
                button { width:100%; margin-top:12px; padding:16px; font-size:16px; font-weight:600; border:0; border-radius:999px; background:var(--accent); color:var(--on-accent); }
                .drop { display:flex; flex-direction:column; align-items:center; gap:6px; padding:44px 20px; margin:0 0 20px; border:2px dashed var(--line); border-radius:28px; cursor:pointer; text-align:center; }
                .drop.over { border-color:var(--accent); background:rgba(79,107,58,.08); }
                .drop-title { font-size:18px; font-weight:600; color:var(--fg); }
                .drop-sub { font-size:13px; color:var(--muted); }
                .upload, .file { padding:14px 16px; margin-bottom:10px; background:var(--card); border:1px solid var(--line); border-radius:20px; }
                .upload.ok { border-color:var(--accent); }
                .upload.bad { border-color:#c0392b; }
                .meta { display:flex; justify-content:space-between; gap:12px; }
                .name { font-weight:600; overflow-wrap:anywhere; }
                .size { color:var(--muted); white-space:nowrap; font-size:13px; }
                .bar { height:6px; border-radius:999px; background:var(--line); margin-top:10px; overflow:hidden; }
                .bar i { display:block; height:100%; width:0; background:var(--accent); transition:width .2s; }
                .error { color:#c0392b; background:rgba(192,57,43,.1); padding:12px 16px; border-radius:16px; }
                .hidden { display:none; }
                footer { color:var(--muted); font-size:12px; margin-top:24px; text-align:center; }
              </style>
            </head>
            <body><main>$body</main><script>$script</script></body>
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

    private fun respondJson(
        output: OutputStream,
        json: String,
        extraHeaders: String = "",
        status: Int = 200,
    ) {
        val body = json.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status ${reason(status)}\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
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

    private fun sanitize(name: String): String {
        val cleaned = name.replace('/', '_').replace('\\', '_')
            .filter { it.code >= 0x20 && it.code != 0x7F }
            .trim()
            .take(180)
        return cleaned.ifEmpty { "file_${System.currentTimeMillis()}" }
    }

    private fun jsonEscape(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        302 -> "Found"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        411 -> "Length Required"
        429 -> "Too Many Requests"
        500 -> "Internal Server Error"
        507 -> "Insufficient Storage"
        else -> "Status"
    }

    companion object {
        private const val TAG = "WebReceiveServer"
        private const val FIRST_PORT = 53360
        private const val MAX_ATTEMPTS = 20
        private const val MAX_REQUESTS_PER_MINUTE = 60
        private const val TTL_MS = 10 * 60_000L
        private const val PROGRESS_STEP = 256L * 1024
    }
}
