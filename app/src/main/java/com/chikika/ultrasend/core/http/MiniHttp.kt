package com.chikika.ultrasend.core.http

import android.content.Context
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder

fun readLine(input: InputStream): String? {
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

fun parseCookies(header: String?): Map<String, String> {
    if (header.isNullOrBlank()) return emptyMap()
    return header.split(';').mapNotNull { part ->
        val index = part.indexOf('=')
        if (index <= 0) null else part.substring(0, index).trim() to part.substring(index + 1).trim()
    }.toMap()
}

fun parseQuery(query: String): Map<String, String> {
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

fun reason(status: Int): String = when (status) {
    200 -> "OK"
    302 -> "Found"
    400 -> "Bad Request"
    401 -> "Unauthorized"
    403 -> "Forbidden"
    404 -> "Not Found"
    405 -> "Method Not Allowed"
    411 -> "Length Required"
    413 -> "Payload Too Large"
    429 -> "Too Many Requests"
    500 -> "Internal Server Error"
    507 -> "Insufficient Storage"
    else -> "Status"
}

fun sanitizeMime(mime: String): String {
    if (mime.isEmpty() || mime.any { it.code !in 0x20..0x7E }) return "application/octet-stream"
    return if (mime.contains('/')) mime else "application/octet-stream"
}

fun htmlLang(context: Context): String {
    val locale = context.resources.configuration.locales[0] ?: return "en"
    return locale.toLanguageTag().ifBlank { "en" }
}

fun respondHtml(output: OutputStream, status: Int, html: String, extraHeaders: String) {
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

fun respondJson(output: OutputStream, json: String, extraHeaders: String = "", status: Int = 200) {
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

fun respondEmpty(output: OutputStream, status: Int) {
    val header = "HTTP/1.1 $status ${reason(status)}\r\n" +
        "Content-Length: 0\r\nConnection: close\r\n\r\n"
    output.write(header.toByteArray(Charsets.UTF_8))
    output.flush()
}

fun respondRedirect(output: OutputStream, location: String, extraHeaders: String) {
    val header = "HTTP/1.1 302 Found\r\nLocation: $location\r\n" +
        "Content-Length: 0\r\n" +
        extraHeaders +
        "Connection: close\r\n\r\n"
    output.write(header.toByteArray(Charsets.UTF_8))
    output.flush()
}

private val STYLE = """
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
    .center { text-align:center; }
    label { display:block; font-size:13px; color:var(--muted); margin-bottom:8px; }
    input { width:100%; padding:16px; font-size:28px; letter-spacing:8px; text-align:center; border-radius:18px; border:1px solid var(--line); background:transparent; color:var(--fg); }
    button { width:100%; margin-top:12px; padding:16px; font-size:16px; font-weight:600; border:0; border-radius:999px; background:var(--accent); color:var(--on-accent); }
    .or { text-align:center; color:var(--muted); margin:12px 0; }
    .secondary { display:block; text-align:center; padding:14px; border-radius:999px; border:1px solid var(--line); color:var(--fg); text-decoration:none; }
    .upload, .file { padding:14px 16px; margin-bottom:10px; background:var(--card); border:1px solid var(--line); border-radius:20px; }
    .file { display:block; padding:16px; margin-bottom:10px; background:var(--card); border-radius:24px; color:inherit; text-decoration:none; border:1px solid var(--line); }
    .meta { display:flex; justify-content:space-between; gap:12px; }
    .name { font-weight:600; overflow-wrap:anywhere; }
    .size { color:var(--muted); white-space:nowrap; }
    .type { color:var(--muted); font-size:12px; }
    .error { color:#c0392b; background:rgba(192,57,43,.1); padding:12px 16px; border-radius:16px; }
    footer { color:var(--muted); font-size:12px; margin-top:24px; text-align:center; }
    .spinner { width:44px; height:44px; margin:8px auto 16px; border-radius:50%; border:5px solid var(--line); border-top-color:var(--accent); animation:spin 1s linear infinite; }
    @keyframes spin { to { transform:rotate(360deg); } }
    .drop { display:flex; flex-direction:column; align-items:center; gap:6px; padding:44px 20px; margin:0 0 20px; border:2px dashed var(--line); border-radius:28px; cursor:pointer; text-align:center; }
    .drop.over { border-color:var(--accent); background:rgba(79,107,58,.08); }
    .drop-title { font-size:18px; font-weight:600; color:var(--fg); }
    .drop-sub { font-size:13px; color:var(--muted); }
    .upload.ok { border-color:var(--accent); }
    .upload.bad { border-color:#c0392b; }
    .bar { height:6px; border-radius:999px; background:var(--line); margin-top:10px; overflow:hidden; }
    .bar i { display:block; height:100%; width:0; background:var(--accent); transition:width .2s; }
    .hidden { display:none; }
""".trimIndent()

fun htmlPage(
    lang: String,
    title: String,
    body: String,
    head: String,
    script: String = "",
    extraCss: String = "",
): String = buildString {
    append("<!doctype html>\n")
    append("<html lang=\"").append(lang).append("\">\n")
    append("<head>\n")
    append("  <meta charset=\"utf-8\">\n")
    append("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
    append("  <title>").append(title).append("</title>\n")
    if (head.isNotEmpty()) append("  ").append(head).append("\n")
    append("  <style>\n")
    append(STYLE)
    if (extraCss.isNotBlank()) append("\n").append(extraCss.trim())
    append("\n  </style>\n")
    append("</head>\n")
    append("<body><main>").append(body).append("</main>")
    if (script.isNotEmpty()) append("<script>").append(script).append("</script>")
    append("</body>\n")
    append("</html>")
}
