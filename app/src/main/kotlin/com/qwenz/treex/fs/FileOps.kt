package com.qwenz.treex.fs

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import kotlin.coroutines.cancellation.CancellationException

/** Nothing here overwrites an existing file: a taken name gets a numbered suffix or an error. */
object FileOps {

    fun uniqueTarget(directory: File, name: String, isDirectory: Boolean): File {
        var target = File(directory, name)
        if (!exists(target)) return target
        val dot = if (isDirectory) -1 else name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var number = 2
        while (exists(target)) target = File(directory, "$stem ($number)$extension").also { number++ }
        return target
    }

    fun validName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\u0000' !in name

    fun rename(source: File, newName: String): File {
        require(validName(newName)) { "Имя не может быть пустым и содержать «/»" }
        val target = File(source.parentFile, newName)
        if (exists(target) && !Files.isSameFile(source.toPath(), target.toPath())) {
            throw IOException("«$newName» уже есть в этой папке")
        }
        if (!source.renameTo(target)) throw IOException("Не удалось переименовать «${source.name}»")
        return target
    }

    fun create(directory: File, name: String, folder: Boolean): File {
        require(validName(name)) { "Имя не может быть пустым и содержать «/»" }
        val target = File(directory, name)
        if (exists(target)) throw IOException("«$name» уже есть в этой папке")
        val created = if (folder) target.mkdir() else target.createNewFile()
        if (!created) throw IOException("Не удалось создать «$name»")
        return target
    }

    fun delete(file: File, checkActive: () -> Unit = {}, onItem: (String) -> Unit = {}) {
        checkActive()
        // A link is removed itself; its destination stays untouched.
        if (file.isDirectory && !Files.isSymbolicLink(file.toPath())) {
            val names = file.list() ?: throw IOException("Нет доступа к «${file.name}»")
            for (name in names) delete(File(file, name), checkActive, onItem)
        }
        onItem(file.name)
        if (!file.delete()) throw IOException("Не удалось удалить «${file.name}»")
    }

    fun totalBytes(file: File, checkActive: () -> Unit = {}): Long {
        checkActive()
        if (Files.isSymbolicLink(file.toPath())) return 0
        if (!file.isDirectory) return file.length()
        return file.list()?.sumOf { totalBytes(File(file, it), checkActive) } ?: 0
    }

    fun copy(
        source: File,
        directory: File,
        checkActive: () -> Unit = {},
        onBytes: (Long) -> Unit = {},
    ): File {
        requireOutside(source, directory)
        val target = uniqueTarget(directory, source.name, source.isDirectory)
        try {
            copyTree(source, target, checkActive, onBytes)
        } catch (error: Throwable) {
            // Cancelled or failed: remove only what this call created.
            if (exists(target)) runCatching { delete(target) }
            throw error
        }
        return target
    }

    fun move(
        source: File,
        directory: File,
        checkActive: () -> Unit = {},
        onBytes: (Long) -> Unit = {},
    ): File {
        requireOutside(source, directory)
        if (source.parentFile?.canonicalFile == directory.canonicalFile) return source
        val target = uniqueTarget(directory, source.name, source.isDirectory)
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return target
        } catch (_: IOException) {
            // Another volume: copy completely, then remove the original.
        }
        val copied = copy(source, directory, checkActive, onBytes)
        delete(source, checkActive)
        return copied
    }

    private fun requireOutside(source: File, directory: File) {
        if (!source.isDirectory) return
        val from = source.canonicalPath
        val to = directory.canonicalPath
        if (to == from || to.startsWith("$from/")) throw IOException("Нельзя поместить папку внутрь самой себя")
    }

    private fun copyTree(source: File, target: File, checkActive: () -> Unit, onBytes: (Long) -> Unit) {
        checkActive()
        if (Files.isSymbolicLink(source.toPath())) {
            Files.createSymbolicLink(target.toPath(), Files.readSymbolicLink(source.toPath()))
            return
        }
        if (source.isDirectory) {
            val names = source.list() ?: throw IOException("Нет доступа к «${source.name}»")
            if (!target.mkdir()) throw IOException("Не удалось создать «${target.name}»")
            for (name in names) copyTree(File(source, name), File(target, name), checkActive, onBytes)
        } else {
            FileInputStream(source).use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        checkActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        onBytes(read.toLong())
                    }
                }
            }
        }
        // Keeps the executable bits; shared storage has no permissions and ignores this.
        runCatching { Files.setPosixFilePermissions(target.toPath(), Files.getPosixFilePermissions(source.toPath())) }
        target.setLastModified(source.lastModified())
    }

    private fun exists(file: File) = Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)
}
