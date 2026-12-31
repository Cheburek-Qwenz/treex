package com.qwenz.treex.fs

import java.io.File
import java.util.PriorityQueue

/**
 * The [limit] files under [root] changed last, newest first. Hidden ones and the apps' own
 * `Android` folder are left out: they change all the time and are nobody's work.
 */
fun recentFiles(root: File, limit: Int = 100, checkActive: () -> Unit = {}): List<File> {
    class Dated(val file: File, val time: Long)
    val kept = PriorityQueue<Dated>(limit + 1, compareBy { it.time })
    val folders = ArrayDeque(listOf(root))
    while (folders.isNotEmpty()) {
        checkActive()
        val folder = folders.removeFirst()
        for (file in folder.listFiles().orEmpty()) {
            if (file.name.startsWith('.') || (folder == root && file.name == "Android")) continue
            if (file.isDirectory) {
                // A link could lead round in a circle.
                if (!java.nio.file.Files.isSymbolicLink(file.toPath())) folders.add(file)
            } else {
                val time = file.lastModified()
                if (kept.size < limit || time > kept.peek()!!.time) {
                    kept.add(Dated(file, time))
                    if (kept.size > limit) kept.poll()
                }
            }
        }
    }
    return kept.sortedByDescending { it.time }.map { it.file }
}
