package com.qwenz.treex.fs

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

data class Copies(val size: Long, val files: List<File>)

/** Files with identical contents. Cheap checks come first: size, then the beginning, then all bytes. */
object Duplicates {
    private const val HEAD = 64 * 1024

    fun find(root: File, checkActive: () -> Unit = {}, report: (String) -> Unit = {}): List<Copies> {
        val bySize = HashMap<Long, MutableList<File>>()
        fun walk(folder: File) {
            checkActive()
            report(folder.name)
            for (file in folder.listFiles().orEmpty()) {
                if (Files.isSymbolicLink(file.toPath())) continue
                // Hidden files and "Android" belong to apps: their copies are not the user's to remove.
                if (file.name.startsWith(".") || (folder == root && file.name == "Android")) continue
                if (file.isDirectory) walk(file)
                else if (file.length() > 0) bySize.getOrPut(file.length()) { ArrayList() }.add(file)
            }
        }
        walk(root)

        val result = ArrayList<Copies>()
        for ((size, sameSize) in bySize) {
            if (sameSize.size < 2) continue
            for (sameHead in group(sameSize) { hash(it, HEAD, checkActive) }) {
                val groups = if (size <= HEAD) listOf(sameHead) else group(sameHead) {
                    report(it.name)
                    hash(it, Int.MAX_VALUE, checkActive)
                }
                groups.forEach { files -> result += Copies(size, files.sortedBy { it.path.length }) }
            }
        }
        // The most space to win comes first.
        return result.sortedByDescending { it.size * (it.files.size - 1) }
    }

    private fun group(files: List<File>, key: (File) -> String?): List<List<File>> =
        files.groupBy(key).filter { it.key != null && it.value.size > 1 }.values.toList()

    private fun hash(file: File, limit: Int, checkActive: () -> Unit): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(HEAD)
            var left = limit
            while (left > 0) {
                checkActive()
                val read = input.read(buffer, 0, minOf(buffer.size, left))
                if (read < 0) break
                digest.update(buffer, 0, read)
                left -= read
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (_: java.io.IOException) {
        null
    }
}
