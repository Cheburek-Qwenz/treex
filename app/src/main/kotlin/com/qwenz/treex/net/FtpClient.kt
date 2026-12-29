package com.qwenz.treex.net

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class Remote(val name: String, val isDirectory: Boolean, val size: Long, val modified: Long)

/** A blocking FTP client in passive mode. Use one call at a time, off the main thread. */
class FtpClient(private val host: String, port: Int, user: String, password: String) : Closeable {
    private val control = Socket()
    private val input by lazy { control.getInputStream().buffered() }

    init {
        try {
            control.connect(InetSocketAddress(host, port), 15_000)
            control.soTimeout = 30_000
            expect(reply(), 220)
            val answer = command("USER $user")
            if (answer.first == 331) expect(command("PASS $password"), 230) else expect(answer, 230)
            command("OPTS UTF8 ON")
            expect(command("TYPE I"), 200)
        } catch (error: Exception) {
            control.close()
            throw error
        }
    }

    private fun readLine(): String {
        val bytes = java.io.ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            if (next < 0) throw IOException("Сервер закрыл соединение")
            if (next == '\n'.code) return bytes.toString("UTF-8").trimEnd('\r')
            if (bytes.size() > 16_384) throw IOException("Слишком длинный ответ сервера")
            bytes.write(next)
        }
    }

    private fun reply(): Pair<Int, String> {
        val first = readLine()
        val code = first.take(3).toIntOrNull() ?: throw IOException("Это не FTP-сервер")
        // A reply of several lines ends with the same code followed by a space.
        if (first.getOrNull(3) == '-') while (!readLine().startsWith("$code ")) Unit
        return code to first.drop(4)
    }

    private fun command(line: String): Pair<Int, String> {
        // A line break inside a name would smuggle in a second command.
        if ('\r' in line || '\n' in line) throw IOException("Недопустимое имя")
        control.getOutputStream().apply {
            write("$line\r\n".toByteArray())
            flush()
        }
        return reply()
    }

    private fun expect(reply: Pair<Int, String>, vararg codes: Int) {
        if (reply.first !in codes) throw IOException("Сервер ответил: ${reply.first} ${reply.second}")
    }

    private fun passive(): Socket {
        var answer = command("EPSV")
        val port = if (answer.first == 229) {
            answer.second.substringAfter("(|||").substringBefore('|').toIntOrNull()
        } else {
            answer = command("PASV")
            expect(answer, 227)
            val numbers = answer.second.substringAfter('(').substringBefore(')').split(',').mapNotNull { it.trim().toIntOrNull() }
            if (numbers.size == 6) numbers[4] * 256 + numbers[5] else null
        } ?: throw IOException("Не понял ответ сервера")
        // The address in the reply is ignored: data comes from the same host, never a third one.
        return Socket().apply {
            connect(InetSocketAddress(host, port), 15_000)
            soTimeout = 60_000
        }
    }

    private fun <T> data(line: String, block: (Socket) -> T): T {
        val socket = passive()
        val result = socket.use {
            expect(command(line), 125, 150)
            block(it)
        }
        expect(reply(), 226, 250)
        return result
    }

    fun list(path: String): List<Remote> {
        val entries = try {
            data("MLSD $path") { it.getInputStream().reader().readLines() }.mapNotNull(::parseMlsd)
        } catch (error: IOException) {
            if (error.message?.contains("50") != true) throw error
            data("LIST $path") { it.getInputStream().reader().readLines() }.mapNotNull(::parseList)
        }
        return entries.sortedWith(compareByDescending<Remote> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    private fun safe(name: String) = name.isNotEmpty() && name != "." && name != ".." && '/' !in name

    private fun parseMlsd(line: String): Remote? {
        val name = line.substringAfter(' ', "")
        val facts = line.substringBefore(' ').split(';').filter { '=' in it }
            .associate { it.substringBefore('=').lowercase() to it.substringAfter('=') }
        val type = facts["type"]?.lowercase()
        if (!safe(name) || type == "cdir" || type == "pdir") return null
        val modified = runCatching {
            LocalDateTime.parse(facts["modify"]!!.take(14), DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                .toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrDefault(0)
        return Remote(name, type == "dir", facts["size"]?.toLongOrNull() ?: 0, modified)
    }

    private fun parseList(line: String): Remote? {
        val parts = line.trim().split(Regex("\\s+"), limit = 9)
        if (parts.size < 9 || !safe(parts[8])) return null
        return Remote(parts[8], parts[0].startsWith("d"), parts[4].toLongOrNull() ?: 0, 0)
    }

    fun download(path: String, target: File, checkActive: () -> Unit = {}) {
        var complete = false
        try {
            data("RETR $path") { socket ->
                target.outputStream().use { copy(socket.getInputStream(), it, checkActive) }
            }
            complete = true
        } finally {
            if (!complete) target.delete()
        }
    }

    fun upload(source: File, path: String, checkActive: () -> Unit = {}) {
        data("STOR $path") { socket ->
            source.inputStream().use { copy(it, socket.getOutputStream(), checkActive) }
        }
    }

    private fun copy(from: java.io.InputStream, to: java.io.OutputStream, checkActive: () -> Unit) {
        val buffer = ByteArray(1 shl 16)
        while (true) {
            checkActive()
            val read = from.read(buffer)
            if (read < 0) break
            to.write(buffer, 0, read)
        }
    }

    fun makeFolder(path: String) = expect(command("MKD $path"), 257, 250)

    fun delete(path: String, folder: Boolean) = expect(command(if (folder) "RMD $path" else "DELE $path"), 250, 200)

    override fun close() {
        runCatching { command("QUIT") }
        control.close()
    }
}
