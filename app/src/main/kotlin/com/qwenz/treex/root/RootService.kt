package com.qwenz.treex.root

import com.qwenz.treex.fs.LocalSource
import com.qwenz.treex.root.Wire.entries
import com.qwenz.treex.root.Wire.text
import com.qwenz.treex.root.Wire.texts
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

/** These can never be deleted, renamed or moved, whatever the screen asks for. */
private val protectedPaths = setOf(
    "/", "/acct", "/apex", "/bin", "/cache", "/config", "/data", "/data/adb", "/data/app",
    "/data/data", "/data/media", "/data/media/0", "/data/system", "/data/user", "/data/user/0",
    "/dev", "/etc", "/metadata", "/mnt", "/odm", "/oem", "/proc", "/product", "/sdcard",
    "/storage", "/storage/emulated", "/storage/emulated/0", "/sys", "/system", "/system_ext", "/vendor",
)

/** The server side: the same file code as the app, run by a process that has root. */
class RootService(
    private val shell: String,
    /** Gives a file made by root the owner of its folder, so the owning app can still use it. */
    private val adopt: (File) -> Unit = {},
) {
    private val files = object : LocalSource() {
        override fun created(file: File) {
            adopt(file)
            if (file.isDirectory && !java.nio.file.Files.isSymbolicLink(file.toPath())) {
                file.listFiles()?.forEach(::created)
            }
        }
    }
    private val running = ConcurrentHashMap<Int, AtomicBoolean>()

    private fun guard(path: String) {
        val file = File(path)
        // Resolve links in the parents but not the last name: a link itself may be removed.
        val real = file.parentFile?.let { File(it.canonicalFile, file.name).path } ?: "/"
        val normal = file.toPath().normalize().toString()
        if (normal in protectedPaths || real in protectedPaths) throw IOException("Защищённый путь: $path")
    }

    /** Writes into the same file, so owner, mode and SELinux label stay; a failure puts the old bytes back. */
    private fun overwrite(file: File, content: ByteArray) {
        if (!file.isFile) throw IOException("Это не обычный файл")
        if (file.length() > 8L shl 20) throw IOException("Файл слишком большой для редактора")
        val old = file.readBytes()
        try {
            file.writeBytes(content)
        } catch (error: IOException) {
            runCatching { file.writeBytes(old) }
            throw error
        }
    }

    /** Serves requests until the pipe from the app closes. */
    fun serve(input: InputStream, output: OutputStream) {
        val incoming = DataInputStream(input.buffered(1 shl 16))
        val outgoing = DataOutputStream(output.buffered(1 shl 16))
        val pool = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        try {
            while (true) {
                val request = Wire.receive(incoming)
                if (request.type == Wire.CANCEL) {
                    running[request.id]?.set(true)
                    continue
                }
                val cancelled = AtomicBoolean()
                running[request.id] = cancelled
                pool.execute {
                    try {
                        handle(request, outgoing) { if (cancelled.get()) throw CancellationException() }
                    } finally {
                        running.remove(request.id)
                    }
                }
            }
        } catch (_: IOException) {
            // The app is gone.
        } finally {
            running.values.forEach { it.set(true) }
            pool.shutdown()
        }
    }

    private fun handle(request: Wire.Frame, output: DataOutputStream, active: () -> Unit) {
        val id = request.id
        fun send(type: Int, write: DataOutputStream.() -> Unit = {}) =
            Wire.send(output, id, type, Wire.payload(write))
        val report: (String, Float?) -> Unit = { item, progress ->
            send(Wire.PROGRESS) { text(item); writeFloat(progress ?: -1f) }
        }
        try {
            val input = request.reader()
            var done = Wire.payload {}
            when (request.type) {
                Wire.LIST -> {
                    val path = input.text()
                    val list = files.list(path, active) ?: throw IOException("Нет доступа к «$path»")
                    list.chunked(500).forEach { part -> send(Wire.ENTRIES) { entries(part) } }
                }
                Wire.CREATE -> files.create(input.text(), input.text(), input.readBoolean())
                Wire.RENAME -> {
                    val path = input.text()
                    guard(path)
                    files.rename(path, input.text())
                }
                Wire.DELETE -> {
                    val paths = input.texts()
                    paths.forEach(::guard)
                    files.delete(paths, active, report)
                }
                Wire.TRANSFER -> {
                    val sources = input.texts()
                    val directory = input.text()
                    val move = input.readBoolean()
                    if (move) sources.forEach(::guard)
                    files.transfer(sources, directory, move, active, report)
                }
                Wire.SIZE -> {
                    val bytes = files.size(input.texts(), active)
                    done = Wire.payload { writeLong(bytes) }
                }
                Wire.SEARCH -> files.search(input.text(), input.text(), input.readBoolean(), active) { batch ->
                    send(Wire.ENTRIES) { entries(batch) }
                }
                Wire.READ -> {
                    val file = File(input.text())
                    if (!file.isFile) throw IOException("Это не обычный файл")
                    file.inputStream().use { stream ->
                        val buffer = ByteArray(256 * 1024)
                        var total = 0L
                        while (true) {
                            active()
                            val read = stream.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > 2L shl 30) throw IOException("Файл слишком большой")
                            Wire.send(output, id, Wire.DATA, buffer.copyOf(read))
                        }
                    }
                }
                Wire.WRITE -> {
                    val file = File(input.text())
                    val content = ByteArray(input.readInt()).also(input::readFully)
                    overwrite(file, content)
                }
                Wire.EXEC -> {
                    val (code, cwd) = Shell.run(shell, input.text(), input.text(), active) { chunk ->
                        Wire.send(output, id, Wire.DATA, chunk.toByteArray())
                    }
                    done = Wire.payload { writeInt(code); text(cwd) }
                }
                else -> throw IOException("Неизвестный запрос")
            }
            Wire.send(output, id, Wire.DONE, done)
        } catch (_: CancellationException) {
            runCatching { send(Wire.DONE) }
        } catch (error: Exception) {
            runCatching { send(Wire.ERROR) { text(error.message ?: error.javaClass.simpleName) } }
        }
    }
}
