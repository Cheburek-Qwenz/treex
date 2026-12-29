package com.qwenz.treex.net

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Stamp = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
private val ListTime = DateTimeFormatter.ofPattern("MMM dd  yyyy", Locale.US).withZone(ZoneOffset.UTC)

/** A small passive-mode FTP server over one folder. Every client must log in. */
class FtpServer(
    port: Int,
    private val jail: Jail,
    private val user: String,
    private val password: String,
    private val readOnly: Boolean,
    private val remove: (File) -> Unit = { if (!it.delete()) throw IOException("Не удалось удалить") },
) : Server(port) {
    override fun serve(client: Socket) {
        client.soTimeout = 10 * 60_000
        Session(client).run()
    }

    private inner class Session(private val control: Socket) {
        private val input = control.getInputStream()
        private val output = control.getOutputStream()
        private var named = false
        private var logged = false
        private var failures = 0
        private var folder = "/"
        private var passive: ServerSocket? = null
        private var renaming: File? = null
        private var restart = 0L

        fun reply(code: Int, text: String) = send("$code $text")

        private fun send(line: String) {
            output.write("$line\r\n".toByteArray())
            output.flush()
        }

        private fun readLine(input: InputStream): String? {
            val bytes = java.io.ByteArrayOutputStream()
            while (true) {
                val next = input.read()
                if (next < 0) return null
                if (next == '\n'.code) return bytes.toString("UTF-8").trimEnd('\r')
                // Nobody sends a kilobyte-long command in good faith.
                if (bytes.size() > 4096) return null
                bytes.write(next)
            }
        }

        fun run() {
            try {
                reply(220, "Treex")
                while (true) {
                    val line = readLine(input) ?: break
                    val command = line.substringBefore(' ').uppercase()
                    val argument = line.substringAfter(' ', "")
                    if (command == "QUIT") {
                        reply(221, "Bye")
                        break
                    }
                    try {
                        if (!handle(command, argument)) break
                    } catch (error: IOException) {
                        reply(550, error.message ?: "Failed")
                    }
                }
            } finally {
                passive?.close()
            }
        }

        private fun path(argument: String): String =
            if (argument.startsWith("/")) argument else folder.trimEnd('/') + "/" + argument

        private fun file(argument: String): File = jail.resolve(path(argument))

        private fun writable(): Boolean {
            if (readOnly) reply(550, "Read-only")
            return !readOnly
        }

        /** Returns false to drop the connection. */
        private fun handle(command: String, argument: String): Boolean {
            when (command) {
                "USER" -> {
                    named = argument == user
                    logged = false
                    reply(331, "Password required")
                }
                "PASS" -> {
                    logged = named && MessageDigest.isEqual(argument.toByteArray(), password.toByteArray())
                    if (logged) {
                        reply(230, "Logged in")
                    } else {
                        // Slows down guessing.
                        Thread.sleep(1000)
                        reply(530, "Wrong login or password")
                        return ++failures < 3
                    }
                }
                "FEAT" -> {
                    send("211-Features:")
                    listOf("UTF8", "MLSD", "SIZE", "MDTM", "REST STREAM", "EPSV").forEach { send(" $it") }
                    reply(211, "End")
                }
                "SYST" -> reply(215, "UNIX Type: L8")
                "OPTS", "TYPE", "NOOP", "MODE", "STRU" -> reply(200, "OK")
                else -> if (logged) files(command, argument) else reply(530, "Log in first")
            }
            return true
        }

        private fun files(command: String, argument: String) {
            when (command) {
                "PWD", "XPWD" -> reply(257, "\"${folder.replace("\"", "\"\"")}\"")
                "CWD", "CDUP" -> {
                    val target = file(if (command == "CDUP") ".." else argument)
                    if (!target.isDirectory) throw IOException("No such folder")
                    folder = jail.virtual(target)
                    reply(250, "OK")
                }
                "PASV", "EPSV" -> {
                    passive?.close()
                    val server = ServerSocket()
                    server.bind(InetSocketAddress(control.localAddress, 0))
                    server.soTimeout = 15_000
                    passive = server
                    val port = server.localPort
                    if (command == "EPSV") {
                        reply(229, "Entering Extended Passive Mode (|||$port|)")
                    } else {
                        val address = control.localAddress.address.joinToString(",") { (it.toInt() and 255).toString() }
                        reply(227, "Entering Passive Mode ($address,${port / 256},${port % 256})")
                    }
                }
                "LIST", "NLST", "MLSD" -> {
                    // Some clients pass ls flags, like "LIST -la".
                    val name = argument.takeUnless { it.startsWith("-") }.orEmpty()
                    val target = if (name.isEmpty()) jail.resolve(folder) else file(name)
                    val items = if (target.isDirectory) target.listFiles()?.sortedBy { it.name } ?: throw IOException("Cannot read")
                    else listOf(target.takeIf { it.exists() } ?: throw IOException("No such file"))
                    transfer { data ->
                        val out = data.getOutputStream().buffered()
                        for (item in items) {
                            val line = when (command) {
                                "NLST" -> item.name
                                "MLSD" -> "type=${if (item.isDirectory) "dir" else "file"};size=${item.length()};" +
                                    "modify=${Stamp.format(Instant.ofEpochMilli(item.lastModified()))}; ${item.name}"
                                else -> "${if (item.isDirectory) "d" else "-"}rw-r--r-- 1 treex treex ${item.length()} " +
                                    "${ListTime.format(Instant.ofEpochMilli(item.lastModified()))} ${item.name}"
                            }
                            out.write("$line\r\n".toByteArray())
                        }
                        out.flush()
                    }
                }
                "SIZE" -> file(argument).let { if (it.isFile) reply(213, it.length().toString()) else throw IOException("No such file") }
                "MDTM" -> file(argument).let {
                    if (it.exists()) reply(213, Stamp.format(Instant.ofEpochMilli(it.lastModified()))) else throw IOException("No such file")
                }
                "REST" -> {
                    restart = argument.toLongOrNull()?.takeIf { it >= 0 } ?: 0
                    reply(350, "OK")
                }
                "RETR" -> {
                    val source = file(argument)
                    if (!source.isFile) throw IOException("No such file")
                    val from = restart.also { restart = 0 }
                    transfer { data ->
                        source.inputStream().use {
                            it.channel.position(from)
                            it.copyTo(data.getOutputStream(), 1 shl 16)
                        }
                    }
                }
                "STOR", "APPE" -> if (writable()) {
                    val target = file(argument)
                    val from = restart.also { restart = 0 }
                    transfer { data ->
                        RandomAccessFile(target, "rw").use { out ->
                            if (command == "APPE") out.seek(out.length()) else {
                                out.setLength(from)
                                out.seek(from)
                            }
                            val buffer = ByteArray(1 shl 16)
                            val source = data.getInputStream()
                            while (true) {
                                val read = source.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                            }
                        }
                    }
                }
                "DELE", "RMD", "XRMD" -> if (writable()) {
                    val target = file(argument)
                    if (target == jail.root || !target.exists()) throw IOException("Cannot delete")
                    if (command != "DELE" && !target.list().isNullOrEmpty()) throw IOException("Folder is not empty")
                    remove(target)
                    reply(250, "Deleted")
                }
                "MKD", "XMKD" -> if (writable()) {
                    val target = file(argument)
                    if (!target.mkdir()) throw IOException("Cannot create")
                    reply(257, "\"${jail.virtual(target)}\"")
                }
                "RNFR" -> if (writable()) {
                    renaming = file(argument).takeIf { it.exists() && it != jail.root } ?: throw IOException("No such file")
                    reply(350, "Ready")
                }
                "RNTO" -> if (writable()) {
                    val from = renaming ?: throw IOException("RNFR first")
                    renaming = null
                    val to = file(argument)
                    if (to.exists() || !from.renameTo(to)) throw IOException("Cannot rename")
                    reply(250, "Renamed")
                }
                else -> reply(502, "Not supported")
            }
        }

        private fun transfer(block: (Socket) -> Unit) {
            val server = passive ?: return reply(425, "Use PASV first")
            passive = null
            server.use {
                reply(150, "Opening data connection")
                val data = try {
                    server.accept()
                } catch (_: IOException) {
                    return reply(425, "No data connection")
                }
                data.use {
                    // Only the client itself may pick up its data.
                    if (data.inetAddress != control.inetAddress) return reply(425, "Foreign data connection")
                    data.soTimeout = 60_000
                    try {
                        block(data)
                    } catch (error: IOException) {
                        return reply(426, error.message ?: "Transfer aborted")
                    }
                }
                reply(226, "Done")
            }
        }
    }
}
