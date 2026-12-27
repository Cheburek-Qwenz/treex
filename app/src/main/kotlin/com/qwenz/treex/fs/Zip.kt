package com.qwenz.treex.fs

import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** A place inside an archive is written as "/path/file.zip!/folder/inside". */
object Zip {
    private const val MARK = "!/"
    private val openable = setOf("zip", "jar", "apk", "apks", "xapk", "apkm", "aar")

    fun canOpen(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in openable

    fun isInside(path: String): Boolean = MARK in path

    fun root(archive: String): String = archive + MARK

    fun archiveOf(path: String): String = path.substringBefore(MARK)

    fun innerOf(path: String): String = path.substringAfter(MARK).trim('/')

    fun child(path: String, name: String): String = if (path.endsWith("/")) path + name else "$path/$name"

    /** Entries directly inside [path]; folders that exist only as a prefix are included. */
    fun list(path: String): List<Entry> {
        val inner = innerOf(path)
        val prefix = if (inner.isEmpty()) "" else "$inner/"
        val found = LinkedHashMap<String, Entry>()
        ZipFile(archiveOf(path)).use { zip ->
            for (item in zip.entries()) {
                if (!item.name.startsWith(prefix)) continue
                val rest = item.name.substring(prefix.length)
                val name = rest.substringBefore('/')
                if (name.isEmpty() || name == "." || name == "..") continue
                val directory = '/' in rest
                if (directory && found[name]?.isDirectory == true) continue
                found[name] = Entry(
                    path = child(path, name),
                    name = name,
                    isDirectory = directory,
                    size = if (directory) 0 else item.size.coerceAtLeast(0),
                    modified = item.time.coerceAtLeast(0),
                )
            }
        }
        return found.values.toList()
    }

    /**
     * Unpacks [paths] (places inside one or more archives) into [directory].
     * A taken top-level name gets a number; nothing is overwritten.
     */
    fun extract(paths: List<String>, directory: File, checkActive: () -> Unit, report: (String) -> Unit) {
        for ((archive, selected) in paths.groupBy(::archiveOf)) {
            ZipFile(archive).use { zip ->
                for (path in selected) {
                    val inner = innerOf(path)
                    if (inner.isEmpty()) {
                        val folder = FileOps.uniqueTarget(directory, File(archive).nameWithoutExtension, true)
                        unpack(zip, "", folder, checkActive, report)
                    } else {
                        val single = zip.getEntry(inner)?.takeUnless { it.isDirectory }
                        val name = inner.substringAfterLast('/')
                        if (name == "." || name == "..") throw IOException("Небезопасное имя в архиве: $name")
                        val target = FileOps.uniqueTarget(directory, name, single == null)
                        if (single != null) write(zip, single, target, checkActive, report)
                        else unpack(zip, "$inner/", target, checkActive, report)
                    }
                }
            }
        }
    }

    private fun unpack(zip: ZipFile, prefix: String, target: File, checkActive: () -> Unit, report: (String) -> Unit) {
        if (!target.mkdirs()) throw IOException("Не удалось создать «${target.name}»")
        val base = target.canonicalPath + File.separator
        for (item in zip.entries()) {
            if (!item.name.startsWith(prefix)) continue
            val rest = item.name.substring(prefix.length)
            if (rest.isEmpty()) continue
            val out = File(target, rest)
            // "../" inside an archive must not escape the folder being filled.
            if (!(out.canonicalPath + File.separator).startsWith(base)) {
                throw IOException("Небезопасный путь в архиве: ${item.name}")
            }
            if (item.isDirectory) out.mkdirs() else write(zip, item, out, checkActive, report)
        }
    }

    private fun write(zip: ZipFile, item: ZipEntry, out: File, checkActive: () -> Unit, report: (String) -> Unit) {
        checkActive()
        report(out.name)
        out.parentFile?.mkdirs()
        var complete = false
        try {
            zip.getInputStream(item).use { input ->
                out.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        checkActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                }
            }
            complete = true
        } finally {
            if (!complete) out.delete()
        }
        if (item.time > 0) out.setLastModified(item.time)
    }
}
