package com.qwenz.treex.net

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

/**
 * The shared folder as web pages, for a browser on another device: look around, download,
 * and, unless read-only, upload. Every request needs the password.
 *
 * Uploads are PUT requests from the page's script. A page from another site cannot send one
 * here without asking first, which this server never agrees to.
 */
class WebServer(
    port: Int,
    private val jail: Jail,
    private val user: String,
    private val password: String,
    private val readOnly: Boolean,
) : Server(port, clients = 32) {

    private class Request(val method: String, val path: String, val headers: Map<String, String>)

    override fun serve(client: Socket) {
        client.soTimeout = 30_000
        val input = BufferedInputStream(client.getInputStream())
        val output = client.getOutputStream()
        val request = read(input) ?: return
        try {
            if (!allowed(request.headers["authorization"])) {
                // Slows down guessing.
                if (request.headers["authorization"] != null) Thread.sleep(700)
                reply(output, "401 Unauthorized", "Нужны логин и пароль", "WWW-Authenticate: Basic realm=\"Treex\", charset=\"UTF-8\"")
                return
            }
            when (request.method) {
                "GET", "HEAD" -> get(request, output)
                "PUT" -> put(request, input, output)
                else -> reply(output, "405 Method Not Allowed", "Так нельзя")
            }
        } catch (error: IOException) {
            reply(output, "404 Not Found", error.message ?: "Не получилось")
        }
    }

    private fun read(input: InputStream): Request? {
        var left = 16_384
        fun line(): String? {
            val bytes = java.io.ByteArrayOutputStream()
            while (true) {
                val byte = input.read()
                if (byte < 0 || left-- <= 0) return null
                if (byte == '\n'.code) return bytes.toString("UTF-8").trimEnd('\r')
                bytes.write(byte)
            }
        }
        val first = line()?.split(' ') ?: return null
        if (first.size != 3) return null
        val headers = HashMap<String, String>()
        while (true) {
            val header = line() ?: return null
            if (header.isEmpty()) break
            headers[header.substringBefore(':').trim().lowercase()] = header.substringAfter(':', "").trim()
        }
        val raw = first[1].substringBefore('?')
        val path = runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrNull() ?: return null
        return Request(first[0], path, headers)
    }

    private fun allowed(header: String?): Boolean {
        val expected = "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray())
        return header != null && java.security.MessageDigest.isEqual(header.toByteArray(), expected.toByteArray())
    }

    private fun head(output: OutputStream, status: String, type: String, length: Long, vararg extra: String) {
        val lines = listOf(
            "HTTP/1.1 $status", "Content-Type: $type", "Content-Length: $length", "Connection: close",
            "X-Content-Type-Options: nosniff", "Cache-Control: no-store",
        ) + extra
        output.write((lines.joinToString("\r\n") + "\r\n\r\n").toByteArray())
    }

    private fun reply(output: OutputStream, status: String, text: String, vararg extra: String) {
        val body = text.toByteArray()
        head(output, status, "text/plain; charset=utf-8", body.size.toLong(), *extra)
        output.write(body)
        output.flush()
    }

    private fun get(request: Request, output: OutputStream) {
        val file = jail.resolve(request.path)
        when {
            !file.exists() -> reply(output, "404 Not Found", "Нет такого файла")
            file.isDirectory -> {
                val body = page(file).toByteArray()
                head(
                    output, "200 OK", "text/html; charset=utf-8", body.size.toLong(),
                    "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'",
                )
                if (request.method == "GET") output.write(body)
                output.flush()
            }
            else -> send(file, request, output)
        }
    }

    private fun send(file: File, request: Request, output: OutputStream) {
        val length = file.length()
        // Only kinds that cannot carry scripts open in the browser; everything else is saved.
        val shown = shownTypes[file.extension.lowercase()]
        val name = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
        val disposition = "Content-Disposition: ${if (shown == null) "attachment" else "inline"}; filename*=UTF-8''$name"
        // One range is enough to seek in a video.
        val range = request.headers["range"]?.let { Regex("bytes=(\\d*)-(\\d*)").matchEntire(it) }
        var from = 0L
        var to = length - 1
        if (range != null) {
            val (start, end) = range.destructured
            if (start.isNotEmpty()) {
                from = start.toLongOrNull() ?: length
                if (end.isNotEmpty()) to = minOf(to, end.toLongOrNull() ?: to)
            } else if (end.isNotEmpty()) {
                from = maxOf(0, length - (end.toLongOrNull() ?: 0))
            }
            if (from > to) {
                head(output, "416 Range Not Satisfiable", "text/plain", 0, "Content-Range: bytes */$length")
                return
            }
        }
        val count = maxOf(0, to - from + 1)
        val extra = listOfNotNull(disposition, "Accept-Ranges: bytes", range?.let { "Content-Range: bytes $from-$to/$length" })
        val status = if (range == null) "200 OK" else "206 Partial Content"
        RandomAccessFile(file, "r").use { source ->
            head(output, status, shown ?: "application/octet-stream", count, *extra.toTypedArray())
            if (request.method == "HEAD") return
            source.seek(from)
            val buffer = ByteArray(128 * 1024)
            var left = count
            while (left > 0) {
                val read = source.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (read < 0) break
                output.write(buffer, 0, read)
                left -= read
            }
        }
        output.flush()
    }

    /** Never replaces: a taken name gets a number. */
    private fun put(request: Request, input: InputStream, output: OutputStream) {
        if (readOnly) return reply(output, "403 Forbidden", "Сервер только на чтение")
        val origin = request.headers["origin"]
        if (origin != null && origin.substringAfter("//") != request.headers["host"]) {
            return reply(output, "403 Forbidden", "Запрос с чужой страницы")
        }
        val length = request.headers["content-length"]?.toLongOrNull()
            ?: return reply(output, "411 Length Required", "Нужна длина")
        val wanted = jail.resolve(request.path)
        val folder = wanted.parentFile
        if (wanted == jail.root || folder == null || !folder.isDirectory) return reply(output, "404 Not Found", "Нет такой папки")
        val part = File.createTempFile(".upload", ".part", folder)
        try {
            part.outputStream().use { target ->
                val buffer = ByteArray(128 * 1024)
                var left = length
                while (left > 0) {
                    val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (read < 0) throw IOException("Загрузка прервалась")
                    target.write(buffer, 0, read)
                    left -= read
                }
            }
            var free = wanted
            var number = 2
            while (free.exists()) {
                val extension = if (wanted.extension.isEmpty()) "" else "." + wanted.extension
                free = File(folder, "${wanted.name.removeSuffix(extension)} ($number)$extension")
                number++
            }
            if (!part.renameTo(free)) throw IOException("Не удалось сохранить")
        } finally {
            part.delete()
        }
        reply(output, "201 Created", "Загружено")
    }

    private fun page(folder: File): String {
        val here = jail.virtual(folder)
        fun link(path: String) = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val files = folder.listFiles().orEmpty()
            .filter { it.name != ".TreexTrash" }
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        val rows = StringBuilder()
        if (folder != jail.root) rows.append("<a href=\"${link(jail.virtual(folder.parentFile!!))}\"><b>← Назад</b></a>")
        for (file in files) {
            val path = link(jail.virtual(file))
            val mark = if (file.isDirectory) "📁" else "📄"
            val size = if (file.isDirectory) "" else readable(file.length())
            rows.append("<a href=\"$path\"><span>$mark ${escape(file.name)}</span><small>$size</small></a>")
        }
        if (files.isEmpty()) rows.append("<p>Пусто</p>")
        val upload = if (readOnly) "" else
            """<label>Загрузить файлы<input type="file" multiple hidden></label><p id="s"></p>
<script>
document.querySelector('input').onchange = async function () {
  const state = document.getElementById('s'), base = location.pathname.replace(/\/?$/, '/');
  for (const file of this.files) {
    state.textContent = 'Загружаю ' + file.name + '…';
    const answer = await fetch(base + encodeURIComponent(file.name), {method: 'PUT', body: file});
    if (!answer.ok) { state.textContent = file.name + ': ' + await answer.text(); return; }
  }
  location.reload();
};
</script>"""
        return """<!doctype html><html lang="ru"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Treex</title><style>
:root{color-scheme:light dark}body{font:16px system-ui,sans-serif;max-width:720px;margin:0 auto;padding:16px}
h1{font-size:20px;overflow-wrap:anywhere}a{display:flex;justify-content:space-between;gap:12px;padding:12px 4px;
border-bottom:1px solid #8884;text-decoration:none;color:inherit;overflow-wrap:anywhere}small{opacity:.6;white-space:nowrap}
label{display:inline-block;margin:8px 0;padding:10px 18px;border-radius:99px;background:#0a7aff;color:#fff;cursor:pointer}
</style></head><body><h1>Treex ${escape(here)}</h1>$upload$rows</body></html>"""
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun readable(size: Long): String = when {
        size < 1024 -> "$size Б"
        size < 1024 * 1024 -> "${size / 1024} КБ"
        size < 1024L * 1024 * 1024 -> "${size / 1024 / 1024} МБ"
        else -> "%.1f ГБ".format(size / 1024.0 / 1024 / 1024)
    }

    private companion object {
        val shownTypes = mapOf(
            "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "gif" to "image/gif", "webp" to "image/webp",
            "mp4" to "video/mp4", "webm" to "video/webm", "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "ogg" to "audio/ogg",
            "wav" to "audio/wav", "flac" to "audio/flac", "pdf" to "application/pdf",
            "txt" to "text/plain; charset=utf-8", "log" to "text/plain; charset=utf-8", "md" to "text/plain; charset=utf-8",
        )
    }
}
