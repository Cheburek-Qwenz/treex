package com.qwenz.treex.fs

import java.io.File
import java.io.IOException

/** A deleted file waiting in the bin. */
data class Trashed(val id: String, val original: String, val item: File, val deleted: Long)

/**
 * The bin of one storage volume: "<volume>/.TreexTrash/<id>/<name>" plus "<id>.path".
 * Moving there is a rename on the same volume, so it is instant whatever the size.
 */
object Trash {
    const val FOLDER = ".TreexTrash"

    fun move(volume: File, file: File, now: Long = System.currentTimeMillis()) {
        val bin = File(volume, FOLDER)
        if (file.path == volume.path || file.path == bin.path || file.path.startsWith(bin.path + "/")) {
            throw IOException("«${file.name}» нельзя переместить в корзину")
        }
        var id = now.toString()
        var number = 2
        while (File(bin, id).exists()) id = "$now-${number++}"
        val box = File(bin, id)
        if (!box.mkdirs()) throw IOException("Не удалось создать корзину")
        // Keeps galleries and players from indexing deleted files.
        runCatching { File(bin, ".nomedia").createNewFile() }
        val note = File(bin, "$id.path")
        note.writeText(file.path)
        if (!file.renameTo(File(box, file.name))) {
            note.delete()
            box.delete()
            throw IOException("Не удалось переместить «${file.name}» в корзину")
        }
    }

    /** Newest first. */
    fun list(volume: File): List<Trashed> {
        val bin = File(volume, FOLDER)
        return bin.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { box ->
            val item = box.listFiles()?.singleOrNull() ?: return@mapNotNull null
            val note = File(bin, "${box.name}.path")
            val original = if (note.isFile) note.readText() else File(volume, item.name).path
            Trashed(box.name, original, item, box.name.substringBefore('-').toLongOrNull() ?: 0)
        }.sortedByDescending { it.deleted }
    }

    /** Puts the file back; a taken name gets a number. */
    fun restore(entry: Trashed): File {
        val original = File(entry.original)
        val folder = original.parentFile ?: throw IOException("Некуда восстанавливать")
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Не удалось создать папку «${folder.name}»")
        val target = FileOps.uniqueTarget(folder, original.name, entry.item.isDirectory)
        if (!entry.item.renameTo(target)) throw IOException("Не удалось восстановить «${original.name}»")
        forget(entry)
        return target
    }

    fun purge(entry: Trashed, checkActive: () -> Unit = {}, onItem: (String) -> Unit = {}) {
        FileOps.delete(entry.item, checkActive, onItem)
        forget(entry)
    }

    private fun forget(entry: Trashed) {
        val box = entry.item.parentFile ?: return
        File(box.parentFile, "${box.name}.path").delete()
        box.delete()
    }
}
