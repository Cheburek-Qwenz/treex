package com.qwenz.treex.fs

import java.io.File

/** Result of a transfer: what was created and whether it is a copy or the original moved. */
data class Transferred(val target: File, val copied: Boolean)

/** Everything the screens do with files, so a local folder and the root server look the same. */
interface FileSource {
    /** Null when the folder cannot be read. */
    fun list(path: String, checkActive: () -> Unit = {}): List<Entry>?
    fun create(directory: String, name: String, folder: Boolean)
    fun rename(path: String, name: String)
    fun delete(paths: List<String>, checkActive: () -> Unit, report: (String, Float?) -> Unit)
    fun transfer(
        sources: List<String>,
        directory: String,
        move: Boolean,
        checkActive: () -> Unit,
        report: (String, Float?) -> Unit,
    )
    fun size(paths: List<String>, checkActive: () -> Unit): Long
    fun search(root: String, query: String, showHidden: Boolean, checkActive: () -> Unit, onBatch: (List<Entry>) -> Unit)
}

open class LocalSource : FileSource {
    override fun list(path: String, checkActive: () -> Unit): List<Entry>? = listEntries(File(path))

    override fun create(directory: String, name: String, folder: Boolean) {
        created(FileOps.create(File(directory), name, folder))
    }

    override fun rename(path: String, name: String) {
        FileOps.rename(File(path), name)
    }

    override fun delete(paths: List<String>, checkActive: () -> Unit, report: (String, Float?) -> Unit) {
        val throttle = Throttle()
        for (path in paths) {
            FileOps.delete(File(path), checkActive) { if (throttle.ready()) report(it, null) }
        }
    }

    override fun transfer(
        sources: List<String>,
        directory: String,
        move: Boolean,
        checkActive: () -> Unit,
        report: (String, Float?) -> Unit,
    ) {
        val files = sources.map(::File)
        val target = File(directory)
        val total = files.sumOf { FileOps.totalBytes(it, checkActive) }.coerceAtLeast(1)
        var done = 0L
        val throttle = Throttle()
        for (source in files) {
            if (!source.exists()) continue
            report(source.name, done.toFloat() / total)
            val onBytes: (Long) -> Unit = { bytes ->
                done += bytes
                if (throttle.ready()) report(source.name, done.toFloat() / total)
            }
            if (move) {
                FileOps.move(source, target, checkActive, onBytes)
            } else {
                created(FileOps.copy(source, target, checkActive, onBytes))
            }
        }
    }

    override fun size(paths: List<String>, checkActive: () -> Unit): Long =
        paths.sumOf { FileOps.totalBytes(File(it), checkActive) }

    override fun search(
        root: String,
        query: String,
        showHidden: Boolean,
        checkActive: () -> Unit,
        onBatch: (List<Entry>) -> Unit,
    ) = searchTree(File(root), query, showHidden, 500, checkActive, onBatch)

    /** Called with every file or folder this source has just made. */
    protected open fun created(file: File) {}

    private class Throttle {
        private var last = 0L
        fun ready(): Boolean {
            val now = System.nanoTime()
            if (now - last < 100_000_000) return false
            last = now
            return true
        }
    }
}
