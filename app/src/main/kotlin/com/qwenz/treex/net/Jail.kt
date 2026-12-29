package com.qwenz.treex.net

import java.io.File
import java.io.IOException

/** Keeps a network client inside [root]: "/a/b" means root/a/b and nothing above the root exists. */
class Jail(root: File) {
    val root: File = root.canonicalFile

    fun resolve(path: String): File {
        val file = File(root, path.trim('/')).canonicalFile
        if (file != root && !file.path.startsWith(root.path + File.separator)) throw IOException("Путь за пределами общей папки")
        return file
    }

    fun virtual(file: File): String = file.path.removePrefix(root.path).ifEmpty { "/" }
}
