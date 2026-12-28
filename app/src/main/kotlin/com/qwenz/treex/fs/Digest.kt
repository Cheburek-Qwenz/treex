package com.qwenz.treex.fs

import java.io.File
import java.security.MessageDigest

/** Checksums of one file, computed in a single pass. */
fun digests(file: File, algorithms: List<String>, checkActive: () -> Unit = {}): List<String> {
    val digests = algorithms.map(MessageDigest::getInstance)
    file.inputStream().use { input ->
        val buffer = ByteArray(256 * 1024)
        while (true) {
            checkActive()
            val read = input.read(buffer)
            if (read < 0) break
            digests.forEach { it.update(buffer, 0, read) }
        }
    }
    return digests.map { digest -> digest.digest().joinToString("") { "%02x".format(it) } }
}
