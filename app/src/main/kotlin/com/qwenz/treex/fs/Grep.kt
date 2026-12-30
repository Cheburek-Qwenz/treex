package com.qwenz.treex.fs

import java.io.File

/** Text found inside [file], with the first line that has it. */
class Found(val file: File, val line: Int, val text: String)

/**
 * Looks for [query] inside the text files under [root], ignoring case. Files with zero bytes
 * are taken for binary ones and files above [maxBytes] are skipped.
 */
fun searchContent(
    root: File,
    query: String,
    showHidden: Boolean,
    checkActive: () -> Unit,
    maxBytes: Long = 4L * 1024 * 1024,
    limit: Int = 300,
    onFound: (Found) -> Unit,
) {
    var count = 0
    val folders = ArrayDeque(listOf(root))
    while (folders.isNotEmpty() && count < limit) {
        checkActive()
        for (file in folders.removeFirst().listFiles().orEmpty()) {
            checkActive()
            if (!showHidden && file.name.startsWith('.')) continue
            if (file.isDirectory) {
                // A link could lead round in a circle.
                if (!java.nio.file.Files.isSymbolicLink(file.toPath())) folders.add(file)
            } else if (file.length() in 1..maxBytes) {
                val found = runCatching { firstLine(file, query) }.getOrNull() ?: continue
                onFound(found)
                if (++count >= limit) return
            }
        }
    }
}

private fun firstLine(file: File, query: String): Found? {
    val bytes = file.readBytes()
    for (index in 0 until minOf(bytes.size, 4096)) if (bytes[index] == 0.toByte()) return null
    var number = 0
    for (line in String(bytes, Charsets.UTF_8).lineSequence()) {
        number++
        val at = line.indexOf(query, ignoreCase = true)
        if (at >= 0) return Found(file, number, line.substring(maxOf(0, at - 24), minOf(line.length, at + query.length + 60)).trim())
    }
    return null
}
