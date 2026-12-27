package com.qwenz.treex.root

import com.qwenz.treex.fs.Entry
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Messages between the app and the root process, sent over the pipes of `su`.
 * There is no socket, so no other app can reach the server.
 * Frame: request id, type, payload length, payload.
 */
internal object Wire {
    const val READY = "TREEX_READY"

    const val LIST = 1
    const val CREATE = 2
    const val RENAME = 3
    const val DELETE = 4
    const val TRANSFER = 5
    const val SIZE = 6
    const val SEARCH = 7
    const val READ = 8
    const val EXEC = 9
    const val CANCEL = 10
    const val WRITE = 11

    const val DONE = 100
    const val ERROR = 101
    const val ENTRIES = 102
    const val PROGRESS = 103
    const val DATA = 104

    private const val LIMIT = 16 * 1024 * 1024

    class Frame(val id: Int, val type: Int, val payload: ByteArray) {
        fun reader() = DataInputStream(payload.inputStream())
    }

    fun payload(write: DataOutputStream.() -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use(write)
        return bytes.toByteArray()
    }

    fun send(output: DataOutputStream, id: Int, type: Int, payload: ByteArray = ByteArray(0)) {
        synchronized(output) {
            output.writeInt(id)
            output.writeByte(type)
            output.writeInt(payload.size)
            output.write(payload)
            output.flush()
        }
    }

    fun receive(input: DataInputStream): Frame {
        val id = input.readInt()
        val type = input.readUnsignedByte()
        val length = input.readInt()
        require(length in 0..LIMIT) { "Повреждённый ответ root-сервера" }
        val payload = ByteArray(length)
        input.readFully(payload)
        return Frame(id, type, payload)
    }

    fun DataOutputStream.text(value: String) {
        val bytes = value.toByteArray()
        writeInt(bytes.size)
        write(bytes)
    }

    fun DataInputStream.text(): String {
        val length = readInt()
        require(length in 0..LIMIT)
        return String(ByteArray(length).also(::readFully))
    }

    fun DataOutputStream.texts(values: List<String>) {
        writeInt(values.size)
        values.forEach { text(it) }
    }

    fun DataInputStream.texts(): List<String> = List(readInt()) { text() }

    fun DataOutputStream.entries(values: List<Entry>) {
        writeInt(values.size)
        for (entry in values) {
            text(entry.path)
            text(entry.name)
            writeBoolean(entry.isDirectory)
            writeLong(entry.size)
            writeLong(entry.modified)
        }
    }

    fun DataInputStream.entries(): List<Entry> = List(readInt()) {
        Entry(text(), text(), readBoolean(), readLong(), readLong())
    }
}
