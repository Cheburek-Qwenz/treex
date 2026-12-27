package com.qwenz.treex.root

import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.FileSource
import com.qwenz.treex.root.Wire.entries
import com.qwenz.treex.root.Wire.text
import com.qwenz.treex.root.Wire.texts
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The app side. Calls block, so run them off the main thread; several may run at once. */
class RootClient(input: InputStream, output: OutputStream, private val onClose: () -> Unit = {}) : FileSource {
    private val incoming = DataInputStream(input)
    private val outgoing = DataOutputStream(output.buffered(1 shl 16))
    private val ids = AtomicInteger()
    private val waiting = ConcurrentHashMap<Int, LinkedBlockingQueue<Wire.Frame>>()

    @Volatile
    var closed = false
        private set

    init {
        val reader = Thread {
            try {
                while (true) {
                    val frame = Wire.receive(incoming)
                    waiting[frame.id]?.put(frame)
                }
            } catch (_: Exception) {
                closed = true
                val lost = Wire.payload { text("Root-сервер отключился") }
                waiting.forEach { (id, queue) -> queue.put(Wire.Frame(id, Wire.ERROR, lost)) }
                onClose()
            }
        }
        reader.isDaemon = true
        reader.start()
    }

    private fun call(
        type: Int,
        checkActive: () -> Unit = {},
        onFrame: (Wire.Frame) -> Unit = {},
        write: DataOutputStream.() -> Unit,
    ): Wire.Frame {
        if (closed) throw IOException("Root-сервер отключился")
        val id = ids.incrementAndGet()
        val queue = LinkedBlockingQueue<Wire.Frame>(64)
        waiting[id] = queue
        var finished = false
        try {
            Wire.send(outgoing, id, type, Wire.payload(write))
            while (true) {
                checkActive()
                val frame = queue.poll(50, TimeUnit.MILLISECONDS)
                if (frame == null) {
                    if (closed) throw IOException("Root-сервер отключился")
                    continue
                }
                when (frame.type) {
                    Wire.DONE -> {
                        finished = true
                        return frame
                    }
                    Wire.ERROR -> {
                        finished = true
                        throw IOException(frame.reader().text())
                    }
                    else -> onFrame(frame)
                }
            }
        } finally {
            waiting.remove(id)
            // Unblocks the reader thread if it was waiting for room in this queue.
            queue.clear()
            if (!finished && !closed) runCatching { Wire.send(outgoing, id, Wire.CANCEL) }
        }
    }

    private fun progress(report: (String, Float?) -> Unit): (Wire.Frame) -> Unit = { frame ->
        val input = frame.reader()
        val item = input.text()
        report(item, input.readFloat().takeIf { it >= 0 })
    }

    override fun list(path: String, checkActive: () -> Unit): List<Entry> {
        val result = ArrayList<Entry>()
        call(Wire.LIST, checkActive, { result += it.reader().entries() }) { text(path) }
        return result
    }

    override fun create(directory: String, name: String, folder: Boolean) {
        call(Wire.CREATE) { text(directory); text(name); writeBoolean(folder) }
    }

    override fun rename(path: String, name: String) {
        call(Wire.RENAME) { text(path); text(name) }
    }

    override fun delete(paths: List<String>, checkActive: () -> Unit, report: (String, Float?) -> Unit) {
        call(Wire.DELETE, checkActive, progress(report)) { texts(paths) }
    }

    override fun transfer(
        sources: List<String>,
        directory: String,
        move: Boolean,
        checkActive: () -> Unit,
        report: (String, Float?) -> Unit,
    ) {
        call(Wire.TRANSFER, checkActive, progress(report)) { texts(sources); text(directory); writeBoolean(move) }
    }

    override fun size(paths: List<String>, checkActive: () -> Unit): Long =
        call(Wire.SIZE, checkActive) { texts(paths) }.reader().readLong()

    override fun search(
        root: String,
        query: String,
        showHidden: Boolean,
        checkActive: () -> Unit,
        onBatch: (List<Entry>) -> Unit,
    ) {
        call(Wire.SEARCH, checkActive, { onBatch(it.reader().entries()) }) {
            text(root); text(query); writeBoolean(showHidden)
        }
    }

    /** Replaces the contents of an existing file, keeping its owner and permissions. */
    fun write(path: String, content: ByteArray) {
        call(Wire.WRITE) { text(path); writeInt(content.size); write(content) }
    }

    /** Streams a file only root can read into [output]. */
    fun read(path: String, output: OutputStream, checkActive: () -> Unit) {
        call(Wire.READ, checkActive, { output.write(it.payload) }) { text(path) }
    }

    /** Returns the exit code and the folder the command ended in. */
    fun exec(directory: String, command: String, checkActive: () -> Unit, onOutput: (String) -> Unit): Pair<Int, String> {
        val done = call(Wire.EXEC, checkActive, { onOutput(String(it.payload)) }) { text(directory); text(command) }
        if (done.payload.isEmpty()) return -1 to directory
        val input = done.reader()
        return input.readInt() to input.text()
    }
}
