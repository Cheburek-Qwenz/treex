package com.qwenz.treex.fs

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Packs files and folders into a new ZIP next to nothing it could overwrite. */
object Archive {
    fun pack(
        sources: List<File>,
        directory: File,
        name: String,
        checkActive: () -> Unit = {},
        report: (String, Float?) -> Unit = { _, _ -> },
    ): File {
        val fileName = if (name.endsWith(".zip", ignoreCase = true)) name else "$name.zip"
        require(FileOps.validName(fileName)) { "Такое имя архиву дать нельзя" }
        val total = sources.sumOf { FileOps.totalBytes(it, checkActive) }.coerceAtLeast(1)
        val draft = File.createTempFile(".treex", ".zip", directory)
        var done = 0L
        try {
            ZipOutputStream(draft.outputStream().buffered(256 * 1024)).use { zip ->
                val used = HashSet<String>()
                fun add(file: File, path: String) {
                    checkActive()
                    // The archive being written and links are never packed.
                    if (file.path == draft.path || Files.isSymbolicLink(file.toPath())) return
                    if (file.isDirectory) {
                        val names = file.list() ?: throw IOException("Нет доступа к «${file.name}»")
                        zip.putNextEntry(ZipEntry("$path/").apply { time = file.lastModified() })
                        zip.closeEntry()
                        for (child in names) add(File(file, child), "$path/$child")
                        return
                    }
                    zip.putNextEntry(ZipEntry(path).apply { time = file.lastModified() })
                    file.inputStream().use { input ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            checkActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            zip.write(buffer, 0, read)
                            done += read
                            report(file.name, done.toFloat() / total)
                        }
                    }
                    zip.closeEntry()
                }
                for (source in sources) {
                    // Sources from different folders may share a name.
                    var entry = source.name
                    var number = 2
                    while (!used.add(entry)) entry = "${source.nameWithoutExtension} (${number++})" +
                        source.extension.let { if (it.isEmpty()) "" else ".$it" }
                    add(source, entry)
                }
            }
            val target = FileOps.uniqueTarget(directory, fileName, false)
            if (!draft.renameTo(target)) throw IOException("Не удалось сохранить архив")
            return target
        } finally {
            draft.delete()
        }
    }
}
