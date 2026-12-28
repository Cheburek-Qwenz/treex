package com.qwenz.treex.fs

import java.io.File
import java.io.IOException

/**
 * New names from a template: {name} is the old name without extension, {n} a running number.
 * The extension is kept. [find] is replaced by [replace] in the old name first.
 */
object BatchRename {
    fun names(files: List<File>, template: String, find: String = "", replace: String = "", start: Int = 1): List<String> {
        val width = (start + files.size - 1).toString().length
        return files.mapIndexed { index, file ->
            val dot = if (file.isDirectory) -1 else file.name.lastIndexOf('.')
            var stem = if (dot > 0) file.name.substring(0, dot) else file.name
            val extension = if (dot > 0) file.name.substring(dot) else ""
            if (find.isNotEmpty()) stem = stem.replace(find, replace)
            template.replace("{n}", (start + index).toString().padStart(width, '0'))
                .replace("{name}", stem)
                .trim() + extension
        }
    }

    /** All or nothing: every name is checked before the first file is touched. */
    fun apply(files: List<File>, names: List<String>) {
        require(files.size == names.size)
        val targets = files.mapIndexed { index, file ->
            val name = names[index]
            if (!FileOps.validName(name)) throw IOException("Нельзя дать имя «$name»")
            File(file.parentFile, name)
        }
        if (targets.map { it.path.lowercase() }.toSet().size != targets.size) {
            throw IOException("Получаются одинаковые имена: добавьте {n}")
        }
        val sources = files.map { it.path }.toSet()
        targets.firstOrNull { it.exists() && it.path !in sources }?.let {
            throw IOException("«${it.name}» уже есть в этой папке")
        }
        // Two steps, so that names can be swapped or shifted among the selected files.
        val moved = ArrayList<Pair<File, File>>()
        try {
            val parked = files.mapIndexed { index, file ->
                File(file.parentFile, ".treex-rename-$index-${System.nanoTime()}").also {
                    if (!file.renameTo(it)) throw IOException("Не удалось переименовать «${file.name}»")
                    moved += file to it
                }
            }
            parked.forEachIndexed { index, file ->
                if (!file.renameTo(targets[index])) throw IOException("Не удалось дать имя «${targets[index].name}»")
                moved += file to targets[index]
            }
        } catch (error: IOException) {
            for ((from, to) in moved.asReversed()) to.renameTo(from)
            throw error
        }
    }
}
