package com.qwenz.treex.fs

import java.io.File
import java.nio.file.Files

/**
 * Breadth-first name search, so matches near the current folder arrive first.
 * Attributes are read only for matches.
 */
fun searchTree(
    root: File,
    query: String,
    showHidden: Boolean,
    limit: Int,
    checkActive: () -> Unit,
    onBatch: (List<Entry>) -> Unit,
) {
    val queue = ArrayDeque<File>().apply { add(root) }
    val batch = ArrayList<Entry>()
    var found = 0
    var visited = 0
    while (queue.isNotEmpty() && found < limit) {
        checkActive()
        val directory = queue.removeFirst()
        val names = directory.list() ?: continue
        for (name in names) {
            if (!showHidden && name.startsWith('.')) continue
            val file = File(directory, name)
            if (name.contains(query, ignoreCase = true) && found < limit) {
                batch += entryOf(file)
                found++
            }
            if (file.isDirectory && !Files.isSymbolicLink(file.toPath())) queue.add(file)
        }
        if (batch.isNotEmpty() && (batch.size >= 20 || ++visited % 40 == 0)) {
            onBatch(batch.toList())
            batch.clear()
        }
    }
    if (batch.isNotEmpty()) onBatch(batch.toList())
}
